package io.archlens.application.service;

import io.archlens.application.port.out.AnalysisRepositoryPort;
import io.archlens.application.port.out.LlmPort.LlmException;
import io.archlens.application.port.out.SourceRepositoryPort.SourceAccessException;
import io.archlens.domain.DomainException;
import io.archlens.domain.analysis.Analysis;
import io.archlens.domain.analysis.AnalysisId;
import io.archlens.domain.analysis.AnalysisStage;
import io.archlens.domain.repo.AccessToken;

import java.time.Clock;
import java.util.Objects;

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
    private final Clock clock;

    public AnalysisPipeline(AnalysisRepositoryPort analyses, FactSheetService facts, ModelGenerationService modeling,
                            ModelCompilationService compilation, Clock clock) {
        this.analyses = Objects.requireNonNull(analyses);
        this.facts = Objects.requireNonNull(facts);
        this.modeling = Objects.requireNonNull(modeling);
        this.compilation = Objects.requireNonNull(compilation);
        this.clock = Objects.requireNonNull(clock);
    }

    public void run(AnalysisId id, AccessToken token) {
        Analysis analysis = analyses.findById(id).orElseThrow(() -> new IllegalStateException("Unknown analysis " + id));
        try {
            enter(analysis, AnalysisStage.INGEST);
            var snapshot = facts.ingest(analysis.repo(), token);
            analysis.pinCommit(snapshot.commitSha());

            enter(analysis, AnalysisStage.ANALYZE);
            var sheet = facts.analyze(snapshot);
            analysis.attachFacts(sheet);

            enter(analysis, AnalysisStage.LLM);
            var result = modeling.generate(sheet, snapshot);

            enter(analysis, AnalysisStage.VALIDATE);
            analysis.attachModel(result.graph(), result.stats());

            enter(analysis, AnalysisStage.COMPILE);
            analysis.attachArtifacts(compilation.compile(result.graph(), sheet, result.stats()));
            analysis.complete(clock.instant());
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
        } finally {
            analyses.save(analysis);
        }
    }

    private void enter(Analysis analysis, AnalysisStage stage) {
        analysis.enterStage(stage);
        analyses.save(analysis);
    }

    private void fail(Analysis analysis, String reason) {
        LOG.log(System.Logger.Level.WARNING, "Analysis {0} of {1} failed at {2}: {3}",
                analysis.id(), analysis.repo(), analysis.currentStage().orElse(null), reason);
        analysis.fail(reason, clock.instant());
    }
}
