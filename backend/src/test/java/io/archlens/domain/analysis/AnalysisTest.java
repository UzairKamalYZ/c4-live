package io.archlens.domain.analysis;

import io.archlens.domain.DomainException;
import io.archlens.domain.repo.RepoCoordinates;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AnalysisTest {

    private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");
    private final Analysis analysis = Analysis.queue(new RepoCoordinates("acme", "shop"), T0);

    @Test
    void startsQueued() {
        assertThat(analysis.status()).isEqualTo(AnalysisStatus.QUEUED);
        assertThat(analysis.currentStage()).isEmpty();
    }

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    @Test
    void walksStagesInOrderAndCompletes() {
        analysis.pinCommit(SHA);
        for (var stage : AnalysisStage.values()) {
            analysis.enterStage(stage);
            assertThat(analysis.status()).isEqualTo(AnalysisStatus.RUNNING);
        }
        assertThatThrownBy(() -> analysis.complete(T0)).hasMessageContaining("without a model");
        assertThatThrownBy(() -> analysis.attachArtifacts(artifacts())).hasMessageContaining("before the model");
        analysis.attachModel(new io.archlens.domain.model.C4Graph("acme/shop", SHA, T0, java.util.List.of(),
                java.util.List.of(), java.util.List.of(), java.util.List.of()), null);
        assertThatThrownBy(() -> analysis.complete(T0)).hasMessageContaining("compiled output");
        analysis.attachArtifacts(artifacts());
        analysis.complete(T0.plusSeconds(5));

        assertThat(analysis.status()).isEqualTo(AnalysisStatus.COMPLETED);
        assertThat(analysis.finishedAt()).contains(T0.plusSeconds(5));
    }

    @Test
    void rejectsGoingBackwards() {
        analysis.enterStage(AnalysisStage.LLM);

        assertThatThrownBy(() -> analysis.enterStage(AnalysisStage.INGEST)).isInstanceOf(DomainException.class);
    }

    @Test
    void cannotCompleteBeforeCompileStage() {
        analysis.enterStage(AnalysisStage.INGEST);

        assertThatThrownBy(() -> analysis.complete(T0)).isInstanceOf(DomainException.class);
    }

    @Test
    void terminalStateIsFinal() {
        analysis.fail("GitHub returned 404", T0);

        assertThat(analysis.failureReason()).contains("GitHub returned 404");
        assertThatThrownBy(() -> analysis.enterStage(AnalysisStage.INGEST)).isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> analysis.fail("again", T0)).isInstanceOf(DomainException.class);
    }

    private static io.archlens.domain.model.ModelArtifacts artifacts() {
        return new io.archlens.domain.model.ModelArtifacts(java.util.List.of(), java.util.Map.of(), java.util.Map.of());
    }

    @Test
    void modelMustMatchPinnedCommit() {
        analysis.pinCommit(SHA);
        var other = new io.archlens.domain.model.C4Graph("acme/shop", "f".repeat(40), T0, java.util.List.of(),
                java.util.List.of(), java.util.List.of(), java.util.List.of());

        assertThatThrownBy(() -> analysis.attachModel(other, null)).isInstanceOf(DomainException.class);
    }

    @Test
    void validatesCommitSha() {
        analysis.pinCommit("0123456789abcdef0123456789abcdef01234567");
        assertThat(analysis.commitSha()).isPresent();

        assertThatThrownBy(() -> analysis.pinCommit("main")).isInstanceOf(DomainException.class);
    }
}
