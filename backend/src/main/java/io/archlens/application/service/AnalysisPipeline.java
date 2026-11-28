package io.archlens.application.service;

import io.archlens.application.port.out.AnalysisEventPublisherPort;
import io.archlens.application.port.out.AnalysisRepositoryPort;
import io.archlens.application.port.out.LlmPort.LlmException;
import io.archlens.application.port.out.SnapshotRepositoryPort;
import io.archlens.application.port.out.SourceRepositoryPort.SourceAccessException;
import io.archlens.domain.DomainException;
import io.archlens.domain.analysis.Analysis;
import io.archlens.domain.analysis.AnalysisEvent;
import io.archlens.domain.analysis.AnalysisId;
import io.archlens.domain.analysis.AnalysisStage;
import io.archlens.domain.facts.FactSheet;
import io.archlens.domain.history.ModelSnapshot;
import io.archlens.domain.model.C4Graph;
import io.archlens.domain.model.GenerationStats;
import io.archlens.domain.repo.AccessToken;
import io.archlens.domain.source.HeadCommit;
import io.archlens.domain.source.SourceSnapshot;

import java.time.Clock;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Runs one analysis through ingest → analyze → llm → validate → compile and records the
 * outcome on the aggregate. Failures become a user-facing reason; tokens never appear in it.
 */
public class AnalysisPipeline {

    private static final System.Logger LOG = System.getLogger(AnalysisPipeline.class.getName());

    private final AnalysisRepositoryPort analyses;
    private final FactSheetService facts;
    private final ModelGenerationService modeling;
    private final ModelCompilationService compilation;
    private final AnalysisEventPublisherPort events;
    private final SnapshotRepositoryPort snapshots;
    private final DriftService drift;
    private final Clock clock;

    public AnalysisPipeline(AnalysisRepositoryPort analyses, FactSheetService facts, ModelGenerationService modeling,
                            ModelCompilationService compilation, AnalysisEventPublisherPort events,
                            SnapshotRepositoryPort snapshots, DriftService drift, Clock clock) {
        this.snapshots = Objects.requireNonNull(snapshots);
        this.drift = Objects.requireNonNull(drift);
        this.analyses = Objects.requireNonNull(analyses);
        this.facts = Objects.requireNonNull(facts);
        this.modeling = Objects.requireNonNull(modeling);
        this.compilation = Objects.requireNonNull(compilation);
        this.events = Objects.requireNonNull(events);
        this.clock = Objects.requireNonNull(clock);
    }

    private record Ingested(HeadCommit head, Optional<ModelSnapshot> cached, SourceSnapshot source) {
    }

    private record Model(FactSheet facts, C4Graph graph, GenerationStats stats) {
    }

    public void run(AnalysisId id, AccessToken token) {
        run(id, token, false);
    }

    /** @param force ignore a stored model for this commit: re-run static analysis, LLM and drift, replace the snapshot */
    public void run(AnalysisId id, AccessToken token, boolean force) {
        Analysis analysis = analyses.findById(id).orElseThrow(() -> new IllegalStateException("Unknown analysis " + id));
        try {
            var ingested = stage(analysis, AnalysisStage.INGEST, () -> {
                var head = facts.resolveHead(analysis.repo(), token);
                analysis.pinCommit(head.commitSha());
                var cached = force ? Optional.<ModelSnapshot>empty() : snapshots.find(analysis.repo(), head.commitSha());
                if (cached.isPresent()) {
                    analysis.markFromCache();
                    return new Ingested(head, cached, null);
                }
                return new Ingested(head, Optional.empty(), facts.ingest(analysis.repo(), token, head));
            }, i -> i.cached().isPresent()
                    ? "Commit " + i.head().commitSha().substring(0, 12) + " was already modelled: reusing it (no download, no LLM call)"
                    : i.source().tree().size() + " files at " + i.head().commitSha().substring(0, 12)
                    + (i.source().treeTruncated() ? " (tree truncated)" : "") + ", " + i.source().files().size() + " fetched");

            Model model = ingested.cached().isPresent() ? reuse(analysis, ingested.cached().get()) : generate(analysis, ingested);

            // drift rules run on fresh models; a cached model already carries the violations of its commit
            C4Graph graph = stage(analysis, AnalysisStage.VALIDATE, () -> {
                C4Graph g = ingested.cached().isPresent() ? model.graph()
                        : model.graph().withViolations(drift.evaluate(model.graph(), model.facts(), ingested.source()));
                analysis.attachModel(g, model.stats());
                return g;
            }, g -> "Schema and evidence checks passed: " + g.nodes().size() + " elements, " + g.edges().size()
                    + " relationships · " + g.violations().size() + " drift violation(s)");

            stage(analysis, AnalysisStage.COMPILE, () -> {
                var artifacts = compilation.compile(graph, model.facts(), model.stats());
                analysis.attachArtifacts(artifacts);
                return artifacts;
            }, a -> a.views().size() + " views; Mermaid, Structurizr, PlantUML, Markdown");

            if (ingested.cached().isEmpty()) {
                var snapshot = new ModelSnapshot(analysis.repo(), ingested.head().commitSha(), ingested.head().defaultBranch(),
                        clock.instant(), analysis.id(), model.facts(), graph, model.stats());
                if (force) snapshots.replace(snapshot);
                else snapshots.save(snapshot);
            }
            analysis.complete(clock.instant());
            analyses.save(analysis);
            publish(analysis, AnalysisEvent.Type.COMPLETED, AnalysisStage.COMPILE,
                    analysis.fromCache() ? "Analysis completed (cached model)" : "Analysis completed", null);
            LOG.log(System.Logger.Level.INFO, "Analysis {0} of {1} completed: {2} nodes, {3} edges, cached={4}",
                    id, analysis.repo(), graph.nodes().size(), graph.edges().size(), analysis.fromCache());
        } catch (SourceAccessException e) {
            fail(analysis, e.getMessage());
        } catch (ModelGenerationException e) {
            String first = e.errors().isEmpty() ? "" : " First error: " + e.errors().getFirst();
            fail(analysis, e.getMessage() + "." + first);
        } catch (LlmException e) {
            fail(analysis, "LLM provider error: " + e.getMessage());
        } catch (DomainException e) {
            fail(analysis, e.getMessage());
        } catch (RuntimeException e) {
            LOG.log(System.Logger.Level.ERROR, "Analysis " + id + " crashed", e);
            fail(analysis, "Internal error (" + e.getClass().getSimpleName() + ")");
        }
    }

    /** Cache hit: same repo + commit was modelled before — no download, no static analysis, no LLM call. */
    private Model reuse(Analysis analysis, ModelSnapshot snapshot) {
        var sheet = stage(analysis, AnalysisStage.ANALYZE, () -> {
            if (snapshot.facts() != null) analysis.attachFacts(snapshot.facts());
            return snapshot.facts();
        }, f -> "Reused facts stored for this commit");
        return stage(analysis, AnalysisStage.LLM, () -> new Model(sheet, snapshot.graph(), snapshot.stats()),
                m -> "Skipped: cached model from " + snapshot.createdAt()
                        + (m.stats() == null ? "" : " (" + m.stats().provider() + ", " + m.stats().model() + ")"));
    }

    private Model generate(Analysis analysis, Ingested ingested) {
        var source = ingested.source();
        var sheet = stage(analysis, AnalysisStage.ANALYZE, () -> {
            var f = facts.analyze(source);
            analysis.attachFacts(f);
            return f;
        }, f -> f.modules().size() + " modules, " + f.components().size() + " components, " + f.endpoints().size()
                + " endpoints" + (f.warnings().isEmpty() ? "" : ", " + f.warnings().size() + " warning(s)"));

        C4Graph baseline = snapshots.latestOtherThan(analysis.repo(), ingested.head().commitSha())
                .map(ModelSnapshot::graph).orElse(null);
        var result = stage(analysis, AnalysisStage.LLM,
                () -> modeling.generate(sheet, source, msg -> progress(analysis, AnalysisStage.LLM, msg), baseline),
                r -> r.stats().attempts() + " attempt(s), ~" + r.stats().inputTokens() + " input / "
                        + r.stats().outputTokens() + " output tokens");
        return new Model(sheet, result.graph(), result.stats());
    }

    /** Runs one stage: persists the stage change, publishes started/completed events with timing. */
    private <T> T stage(Analysis analysis, AnalysisStage stage, Supplier<T> work, Function<T, String> summary) {
        analysis.enterStage(stage);
        analyses.save(analysis);
        publish(analysis, AnalysisEvent.Type.STAGE_STARTED, stage, "", null);
        long start = System.nanoTime();
        T result = work.get();
        long ms = (System.nanoTime() - start) / 1_000_000;
        analyses.save(analysis);
        publish(analysis, AnalysisEvent.Type.STAGE_COMPLETED, stage, summary.apply(result), ms);
        return result;
    }

    private void progress(Analysis analysis, AnalysisStage stage, String message) {
        publish(analysis, AnalysisEvent.Type.PROGRESS, stage, message, null);
    }

    private void publish(Analysis analysis, AnalysisEvent.Type type, AnalysisStage stage, String message, Long durationMs) {
        try {
            events.publish(new AnalysisEvent(analysis.id(), type, stage, message, clock.instant(), durationMs));
        } catch (RuntimeException e) {
            LOG.log(System.Logger.Level.WARNING, "Could not publish event: {0}", e.toString());
        }
    }

    private void fail(Analysis analysis, String reason) {
        LOG.log(System.Logger.Level.WARNING, "Analysis {0} of {1} failed at {2}: {3}",
                analysis.id(), analysis.repo(), analysis.currentStage().orElse(null), reason);
        analysis.fail(reason, clock.instant());
        analyses.save(analysis);
        publish(analysis, AnalysisEvent.Type.FAILED, analysis.currentStage().orElse(null), reason, null);
    }
}
