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

    @Test
    void walksStagesInOrderAndCompletes() {
        for (var stage : AnalysisStage.values()) {
            analysis.enterStage(stage);
            assertThat(analysis.status()).isEqualTo(AnalysisStatus.RUNNING);
        }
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

    @Test
    void validatesCommitSha() {
        analysis.pinCommit("0123456789abcdef0123456789abcdef01234567");
        assertThat(analysis.commitSha()).isPresent();

        assertThatThrownBy(() -> analysis.pinCommit("main")).isInstanceOf(DomainException.class);
    }
}
