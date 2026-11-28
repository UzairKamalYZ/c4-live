package io.archlens.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.archlens.adapter.out.analysis.DefaultExtractors;
import io.archlens.adapter.out.json.JacksonC4JsonCodec;
import io.archlens.adapter.out.persistence.InMemoryAnalysisRepository;
import io.archlens.application.port.in.StartAnalysisUseCase.StartAnalysisCommand;
import io.archlens.application.port.out.LlmPort.LlmException;
import io.archlens.application.port.out.SourceRepositoryPort;
import io.archlens.application.port.out.SourceRepositoryPort.Failure;
import io.archlens.application.port.out.SourceRepositoryPort.SourceAccessException;
import io.archlens.domain.analysis.AnalysisStage;
import io.archlens.domain.analysis.AnalysisStatus;
import io.archlens.domain.prompt.LlmBudget;
import io.archlens.domain.repo.AccessToken;
import io.archlens.domain.source.IngestLimits;
import io.archlens.testsupport.FakeLlm;
import io.archlens.testsupport.SampleRepos;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** Whole pipeline with a fake GitHub (fixture snapshot) and a fake LLM, run synchronously. */
class AnalysisPipelineTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-28T10:00:00Z"), ZoneOffset.UTC);

    private final InMemoryAnalysisRepository repository = new InMemoryAnalysisRepository();
    private final AtomicReference<AccessToken> tokenSeen = new AtomicReference<>();
    private final java.util.List<io.archlens.domain.analysis.AnalysisEvent> events = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final io.archlens.adapter.out.persistence.InMemorySnapshotRepository snapshots =
            new io.archlens.adapter.out.persistence.InMemorySnapshotRepository();

    private AnalysisService service(SourceRepositoryPort source, FakeLlm llm) {
        var facts = new FactSheetService(source, new StaticAnalysisService(DefaultExtractors.all(new ObjectMapper())),
                IngestLimits.defaults());
        var modeling = new ModelGenerationService(llm, new JacksonC4JsonCodec(new ObjectMapper()), LlmBudget.defaults(), CLOCK);
        var compilation = new ModelCompilationService(io.archlens.adapter.out.compiler.DefaultCompilers.all());
        var pipeline = new AnalysisPipeline(repository, facts, modeling, compilation, events::add, snapshots,
                new DriftService(new io.archlens.adapter.out.analysis.ArchlensYmlParser()), CLOCK);
        return new AnalysisService(repository, CLOCK, Runnable::run, pipeline); // synchronous executor
    }

    private io.archlens.testsupport.FixtureSource source = io.archlens.testsupport.FixtureSource.shop();

    private SourceRepositoryPort fixtureSource() {
        return source;
    }

    @Test
    void completesWithModelFactsAndStats() {
        var service = service(fixtureSource(), new FakeLlm().thenAnswer(FakeLlm.shopDraft()));

        var id = service.start(new StartAnalysisCommand("https://github.com/acme/shop", AccessToken.of("ghp_user")));

        var analysis = service.find(id).orElseThrow();
        assertThat(analysis.status()).isEqualTo(AnalysisStatus.COMPLETED);
        assertThat(analysis.currentStage()).contains(AnalysisStage.COMPILE);
        assertThat(analysis.commitSha()).contains(SampleRepos.SHA);
        assertThat(analysis.facts()).isPresent();
        assertThat(analysis.graph().orElseThrow().nodes()).hasSize(18);
        assertThat(analysis.generationStats().orElseThrow().attempts()).isEqualTo(1);
        assertThat(analysis.finishedAt()).contains(CLOCK.instant());
        var artifacts = analysis.artifacts().orElseThrow();
        assertThat(artifacts.views()).extracting(v -> v.key()).startsWith("context", "containers:acme-shop");
        assertThat(artifacts.documents()).containsOnlyKeys(io.archlens.domain.model.ExportFormat.values());
        assertThat(artifacts.mermaidView("context")).hasValueSatisfying(m -> assertThat(m).startsWith("C4Context"));
        assertThat(source.lastToken.get().reveal()).contains("ghp_user");

        assertThat(events).extracting(e -> e.type().wire() + ":" + (e.stage() == null ? "" : e.stage().name()))
                .filteredOn(s -> !s.startsWith("progress"))
                .containsExactly("stage-started:INGEST", "stage-completed:INGEST", "stage-started:ANALYZE",
                        "stage-completed:ANALYZE", "stage-started:LLM", "stage-completed:LLM", "stage-started:VALIDATE",
                        "stage-completed:VALIDATE", "stage-started:COMPILE", "stage-completed:COMPILE", "completed:COMPILE");
        assertThat(events).filteredOn(e -> e.type() == io.archlens.domain.analysis.AnalysisEvent.Type.STAGE_COMPLETED)
                .allSatisfy(e -> assertThat(e.durationMs()).isNotNull().isNotNegative());
        assertThat(events).filteredOn(e -> e.type() == io.archlens.domain.analysis.AnalysisEvent.Type.PROGRESS)
                .extracting(io.archlens.domain.analysis.AnalysisEvent::message)
                .anyMatch(m -> m.startsWith("Attempt 1/3")).anyMatch(m -> m.startsWith("Valid model"));
        assertThat(events.get(1).message()).contains("files at 0123456789ab");
    }

    @Test
    void ingestFailureFailsAnalysisWithUserFacingReason() {
        var failing = new io.archlens.testsupport.FixtureSource(() -> {
            throw new SourceAccessException(Failure.NOT_FOUND, "Repository not found");
        });
        var service = service(failing, new FakeLlm().thenAnswer(FakeLlm.shopDraft()));

        var analysis = service.find(service.start(new StartAnalysisCommand("https://github.com/acme/nope", null))).orElseThrow();

        assertThat(analysis.status()).isEqualTo(AnalysisStatus.FAILED);
        assertThat(analysis.currentStage()).contains(AnalysisStage.INGEST);
        assertThat(analysis.failureReason()).contains("Repository not found");
        assertThat(events.getLast().type()).isEqualTo(io.archlens.domain.analysis.AnalysisEvent.Type.FAILED);
        assertThat(events.getLast().stage()).isEqualTo(AnalysisStage.INGEST);
        assertThat(events.getLast().message()).isEqualTo("Repository not found");
    }

    @Test
    void invalidModelFailsAtLlmStageWithFirstError() {
        var service = service(fixtureSource(), new FakeLlm().thenAnswer("{\"nodes\":[],\"edges\":[],\"unknowns\":[]}"));

        var analysis = service.find(service.start(new StartAnalysisCommand("https://github.com/acme/shop", null))).orElseThrow();

        assertThat(analysis.status()).isEqualTo(AnalysisStatus.FAILED);
        assertThat(analysis.currentStage()).contains(AnalysisStage.LLM);
        assertThat(analysis.failureReason().orElseThrow()).contains("after 3 attempts").contains("schema:");
        assertThat(analysis.facts()).isPresent(); // facts survive for diagnosis
    }

    @Test
    void providerErrorIsReported() {
        var service = service(fixtureSource(), new FakeLlm().thenFail(new LlmException("claude-cli exited with code 1: not logged in", false)));

        var analysis = service.find(service.start(new StartAnalysisCommand("https://github.com/acme/shop", null))).orElseThrow();

        assertThat(analysis.failureReason()).contains("LLM provider error: claude-cli exited with code 1: not logged in");
    }

    @Test
    void secondAnalysisOfSameCommitReusesStoredModelWithoutLlmOrDownload() {
        var llm = new FakeLlm().thenAnswer(FakeLlm.shopDraft());
        var service = service(fixtureSource(), llm);
        service.start(new StartAnalysisCommand("https://github.com/acme/shop", null));
        assertThat(snapshots.history(new io.archlens.domain.repo.RepoCoordinates("acme", "shop"))).hasSize(1);
        events.clear();

        var second = service.find(service.start(new StartAnalysisCommand("https://github.com/acme/shop", null))).orElseThrow();

        assertThat(second.status()).isEqualTo(AnalysisStatus.COMPLETED);
        assertThat(second.fromCache()).isTrue();
        assertThat(second.graph().orElseThrow().nodes()).hasSize(18);
        assertThat(second.artifacts()).isPresent();
        assertThat(llm.requests()).hasSize(1);                 // no second LLM call
        assertThat(source.fetches.get()).isEqualTo(1);           // no second download
        assertThat(source.heads.get()).isEqualTo(2);             // only the cheap head lookup
        assertThat(events).extracting(io.archlens.domain.analysis.AnalysisEvent::message)
                .anyMatch(m -> m.contains("already modelled"))
                .anyMatch(m -> m.startsWith("Skipped: cached model"))
                .contains("Analysis completed (cached model)");
        assertThat(snapshots.history(new io.archlens.domain.repo.RepoCoordinates("acme", "shop"))).hasSize(1);
    }

    @Test
    void newCommitIsModelledWithPreviousModelAsBaseline() {
        var llm = new FakeLlm().thenAnswer(FakeLlm.shopDraft());
        var service = service(fixtureSource(), llm);
        service.start(new StartAnalysisCommand("https://github.com/acme/shop", null));

        // same files, different commit
        String nextSha = "1111111111111111111111111111111111111111";
        source = new io.archlens.testsupport.FixtureSource(() -> {
            var s = SampleRepos.snapshot("shop");
            return new io.archlens.domain.source.SourceSnapshot(s.repo(), s.defaultBranch(), nextSha, s.tree(),
                    s.treeTruncated(), s.files(), s.skippedFiles());
        });
        var service2 = service(source, llm);
        var second = service2.find(service2.start(new StartAnalysisCommand("https://github.com/acme/shop", null))).orElseThrow();

        assertThat(second.status()).isEqualTo(AnalysisStatus.COMPLETED);
        assertThat(second.fromCache()).isFalse();
        assertThat(llm.requests()).hasSize(2);
        assertThat(llm.requests().get(1).prompt()).contains("<previous-model commit=\"" + SampleRepos.SHA + "\">")
                .contains("order-service | container | acme-shop | Order service");
        assertThat(llm.requests().get(0).prompt()).doesNotContain("<previous-model");
        assertThat(snapshots.history(new io.archlens.domain.repo.RepoCoordinates("acme", "shop")))
                .extracting(io.archlens.domain.history.SnapshotSummary::commitSha).contains(nextSha, SampleRepos.SHA);
    }

    @Test
    void driftViolationsAreAttachedStoredAndKeptOnCacheHits() {
        var llm = new FakeLlm().thenAnswer(FakeLlm.shopDraft());
        var service = service(fixtureSource(), llm);

        var first = service.find(service.start(new StartAnalysisCommand("https://github.com/acme/shop", null))).orElseThrow();

        var violations = first.graph().orElseThrow().violations();
        assertThat(violations).extracting(io.archlens.domain.model.C4.Violation::ruleId)
                .contains("domain-independence", "no-cycles", "no-shared-database");
        assertThat(events).extracting(io.archlens.domain.analysis.AnalysisEvent::message)
                .anyMatch(m -> m.endsWith(violations.size() + " drift violation(s)"));
        assertThat(first.artifacts().orElseThrow().document(io.archlens.domain.model.ExportFormat.MARKDOWN).orElseThrow())
                .contains("no-shared-database");

        var cached = service.find(service.start(new StartAnalysisCommand("https://github.com/acme/shop", null))).orElseThrow();
        assertThat(cached.fromCache()).isTrue();
        assertThat(cached.graph().orElseThrow().violations()).isEqualTo(violations);
    }

    @Test
    void forceRemodelsTheCommitAndReplacesTheSnapshot() {
        var llm = new FakeLlm().thenAnswer(FakeLlm.shopDraft());
        var service = service(fixtureSource(), llm);
        service.start(new StartAnalysisCommand("https://github.com/acme/shop", null));

        var forced = service.find(service.start(new StartAnalysisCommand("https://github.com/acme/shop", null, true))).orElseThrow();

        assertThat(forced.fromCache()).isFalse();
        assertThat(llm.requests()).hasSize(2);
        assertThat(source.fetches.get()).isEqualTo(2);
        var stored = snapshots.find(new io.archlens.domain.repo.RepoCoordinates("acme", "shop"), SampleRepos.SHA).orElseThrow();
        assertThat(stored.analysisId()).isEqualTo(forced.id());
    }

    @Test
    void repositoryArchlensYmlIsHonoured() {
        source = new io.archlens.testsupport.FixtureSource(() -> {
            var s = SampleRepos.snapshot("shop");
            var tree = new java.util.ArrayList<>(s.tree());
            String yml = "rules:\n  no-shared-database: false\n  no-cycles: false\n";
            tree.add(new io.archlens.domain.source.TreeEntry("archlens.yml", yml.length()));
            var files = new java.util.LinkedHashMap<>(s.files());
            files.put("archlens.yml", yml);
            return new io.archlens.domain.source.SourceSnapshot(s.repo(), s.defaultBranch(), s.commitSha(), tree,
                    s.treeTruncated(), files, s.skippedFiles());
        });
        var service = service(source, new FakeLlm().thenAnswer(FakeLlm.shopDraft()));

        var analysis = service.find(service.start(new StartAnalysisCommand("https://github.com/acme/shop", null))).orElseThrow();

        assertThat(analysis.graph().orElseThrow().violations()).extracting(io.archlens.domain.model.C4.Violation::ruleId)
                .contains("domain-independence").doesNotContain("no-shared-database", "no-cycles");
    }
}
