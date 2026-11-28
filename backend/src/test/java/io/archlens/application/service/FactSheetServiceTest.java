package io.archlens.application.service;

import io.archlens.application.port.out.SourceRepositoryPort;
import io.archlens.domain.repo.AccessToken;
import io.archlens.domain.repo.RepoCoordinates;
import io.archlens.domain.source.IngestLimits;
import io.archlens.domain.source.SourceSnapshot;
import io.archlens.testsupport.SampleRepos;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FactSheetServiceTest {

    private final IngestLimits limits = new IngestLimits(10, 1_000, 10_000, 1);

    @Test
    void passesTokenAndLimitsToIngestThenAnalyzes() {
        var seen = new AtomicReference<IngestLimits>();
        var seenToken = new AtomicReference<AccessToken>();
        SourceRepositoryPort source = (repo, token, l) -> {
            seen.set(l);
            seenToken.set(token);
            return SampleRepos.snapshot("shop");
        };
        var service = new FactSheetService(source, new StaticAnalysisService(List.of()), limits);

        var sheet = service.extract(new RepoCoordinates("acme", "shop"), AccessToken.of("t"));

        assertThat(seen.get()).isSameAs(limits);
        assertThat(seenToken.get().isPresent()).isTrue();
        assertThat(sheet.repo()).isEqualTo("acme/shop");
        assertThat(sheet.commitSha()).isEqualTo(SampleRepos.SHA);
    }

    @Test
    void propagatesSourceAccessFailures() {
        SourceRepositoryPort source = (repo, token, l) -> {
            throw new SourceRepositoryPort.SourceAccessException(SourceRepositoryPort.Failure.NOT_FOUND, "nope");
        };
        var service = new FactSheetService(source, new StaticAnalysisService(List.of()), limits);

        assertThatThrownBy(() -> service.extract(new RepoCoordinates("acme", "x"), AccessToken.none()))
                .isInstanceOf(SourceRepositoryPort.SourceAccessException.class)
                .hasMessage("nope");
    }

    @Test
    void ingestAloneReturnsSnapshot() {
        SourceSnapshot expected = SampleRepos.snapshot("shop");
        var service = new FactSheetService((r, t, l) -> expected, new StaticAnalysisService(List.of()), limits);

        assertThat(service.ingest(new RepoCoordinates("acme", "shop"), AccessToken.none())).isSameAs(expected);
    }
}
