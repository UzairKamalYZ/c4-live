package io.archlens.application.service;

import io.archlens.adapter.out.persistence.InMemoryAnalysisRepository;
import io.archlens.application.port.in.StartAnalysisUseCase.StartAnalysisCommand;
import io.archlens.domain.DomainException;
import io.archlens.domain.analysis.AnalysisId;
import io.archlens.domain.analysis.AnalysisStatus;
import io.archlens.domain.repo.AccessToken;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class AnalysisServiceTest {

    private static final Instant NOW = Instant.parse("2026-03-04T05:06:07Z");
    private final List<Runnable> submitted = new ArrayList<>();
    private final AnalysisService service = new AnalysisService(
            new InMemoryAnalysisRepository(), Clock.fixed(NOW, ZoneOffset.UTC), submitted::add, mock(AnalysisPipeline.class));

    @Test
    void queuesAnalysisAndSubmitsPipeline() {
        var id = service.start(new StartAnalysisCommand("https://github.com/acme/shop", AccessToken.of("t")));

        var analysis = service.find(id).orElseThrow();
        assertThat(analysis.repo().toString()).isEqualTo("acme/shop");
        assertThat(analysis.status()).isEqualTo(AnalysisStatus.QUEUED);
        assertThat(analysis.createdAt()).isEqualTo(NOW);
        assertThat(submitted).hasSize(1);
    }

    @Test
    void rejectsInvalidRepoUrlWithoutSubmitting() {
        assertThatThrownBy(() -> service.start(new StartAnalysisCommand("https://example.com/x/y", null)))
                .isInstanceOf(DomainException.class);
        assertThat(submitted).isEmpty();
    }

    @Test
    void unknownIdIsEmpty() {
        assertThat(service.find(AnalysisId.newId())).isEmpty();
    }
}
