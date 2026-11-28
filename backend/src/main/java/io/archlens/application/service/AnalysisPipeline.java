package io.archlens.application.service;

import io.archlens.application.port.out.AnalysisEventPublisherPort;
import io.archlens.application.port.out.AnalysisRepositoryPort;
import io.archlens.application.port.out.LlmPort.LlmException;
import io.archlens.application.port.out.SourceRepositoryPort.SourceAccessException;
import io.archlens.domain.DomainException;
import io.archlens.domain.analysis.Analysis;
import io.archlens.domain.analysis.AnalysisEvent;
import io.archlens.domain.analysis.AnalysisId;
import io.archlens.domain.analysis.AnalysisStage;
import io.archlens.domain.repo.AccessToken;

import java.time.Clock;
import java.util.Objects;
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
    private final Clock clock;

    public AnalysisPipeline(AnalysisRepositoryPort analyses, FactSheetService facts, ModelGenerationService modeling,
                            ModelCompilationService compilation, AnalysisEventPublisherPort events, Clock clock) {
        this.analyses = Objects.requireNonNull(analyses);
        this.facts = Objects.requireNonNull(facts);
        this.modeling = Objects.requireNonNull(modeling);
        this.compilation = Objects.requireNonNull(compilation);
        this.events = Objects.requireNonNull(events);
        this.clock = Objects.requireNonNull(clock);
    }

    public void run(AnalysisId id, AccessToken token) {
        Analysis analysis = analyses.findById(id).orElseThrow(() -> new IllegalStateException("Unknown analysis " + id));
        try {
            var snapshot = stage(analysis, AnalysisStage.INGEST, () -> {
                var s = facts.ingest(analysis.repo(), token);
                analysis.pinCommit(s.commitSha());
                return s;
            }, s -> s.tree().size() + " files at " + s.commitSha().substring(0, 12) + (s.treeTruncated() ? " (tree truncated)" : "")
                    + ", " + s.files().size() + " fetched");

            var sheet = stage(analysis, AnalysisStage.ANALYZE, () -> {
                var f = facts.analyze(snapshot);
                analysis.attachFacts(f);
                return f;
            }, f -> f.modules().size() + " modules, " + f.components().size() + " components, " + f.endpoints().size()
                    + " endpoints" + (f.warnings().isEmpty() ? "" : ", " + f.warnings().size() + " warning(s)"));

            var result = stage(analysis, AnalysisStage.LLM,
                    () -> modeling.generate(sheet, snapshot, msg -> progress(analysis, AnalysisStage.LLM, msg)),
                    r -> r.stats().attempts() + " attempt(s), ~" + r.stats().inputTokens() + " input / "
                            + r.stats().outputTokens() + " output tokens");

            stage(analysis, AnalysisStage.VALIDATE, () -> {
                analysis.attachModel(result.graph(), result.stats());
                return result.graph();
            }, g -> "Schema and evidence checks passed: " + g.nodes().size() + " elements, " + g.edges().size() + " relationships");

            stage(analysis, AnalysisStage.COMPILE, () -> {
                var artifacts = compilation.compile(result.graph(), sheet, result.stats());
                analysis.attachArtifacts(artifacts);
                return artifacts;
            }, a -> a.views().size() + " views; Mermaid, Structurizr, PlantUML, Markdown");

            analysis.complete(clock.instant());
            analyses.save(analysis);
            publish(analysis, AnalysisEvent.Type.COMPLETED, AnalysisStage.COMPILE, "Analysis completed", null);
            LOG.log(System.Logger.Level.INFO, "Analysis {0} of {1} completed: {2} nodes, {3} edges, {4} LLM attempt(s)",
                    id, analysis.repo(), result.graph().nodes().size(), result.graph().edges().size(), result.stats().attempts());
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
