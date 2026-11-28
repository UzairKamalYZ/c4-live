package io.archlens.application.service;

import io.archlens.application.port.out.C4JsonCodecPort;
import io.archlens.application.port.out.LlmPort;
import io.archlens.application.port.out.LlmPort.LlmCompletion;
import io.archlens.application.port.out.LlmPort.LlmException;
import io.archlens.application.port.out.LlmPort.LlmRequest;
import io.archlens.domain.facts.FactSheet;
import io.archlens.domain.model.C4Draft;
import io.archlens.domain.model.C4Graph;
import io.archlens.domain.model.C4GraphValidator;
import io.archlens.domain.model.GenerationStats;
import io.archlens.domain.model.ValidationIssue;
import io.archlens.domain.prompt.Excerpt;
import io.archlens.domain.prompt.ExcerptSelector;
import io.archlens.domain.prompt.LlmBudget;
import io.archlens.domain.prompt.Prompt;
import io.archlens.domain.prompt.PromptBuilder;
import io.archlens.domain.prompt.TokenEstimator;
import io.archlens.domain.source.SourceSnapshot;

import java.time.Clock;
import java.util.List;
import java.util.Objects;

/**
 * Pipeline stage "llm" + "validate": FactSheet + excerpts → LLM → JSON schema check →
 * semantic validation → (on failure) focused repair prompt, at most {@code maxRepairAttempts}
 * times. Enforces token budgets before every call.
 */
public class ModelGenerationService {

    private static final System.Logger LOG = System.getLogger(ModelGenerationService.class.getName());
    private static final int MAX_ERRORS_IN_REPAIR = 25;

    private final LlmPort llm;
    private final C4JsonCodecPort codec;
    private final LlmBudget budget;
    private final Clock clock;

    public ModelGenerationService(LlmPort llm, C4JsonCodecPort codec, LlmBudget budget, Clock clock) {
        this.llm = Objects.requireNonNull(llm);
        this.codec = Objects.requireNonNull(codec);
        this.budget = Objects.requireNonNull(budget);
        this.clock = Objects.requireNonNull(clock);
    }

    public record Result(C4Graph graph, GenerationStats stats) {
    }

    public Result generate(FactSheet facts, SourceSnapshot snapshot) {
        return generate(facts, snapshot, message -> { }, null);
    }

    /**
     * @param progress receives short human-readable updates (shown live in the UI)
     * @param baseline model of an earlier commit (nullable); asked to keep ids/names stable
     */
    public Result generate(FactSheet facts, SourceSnapshot snapshot, java.util.function.Consumer<String> progress,
                           C4Graph baseline) {
        String factsJson = codec.toJson(facts);
        String schema = codec.draftSchema();
        var excerpts = ExcerptSelector.select(snapshot, facts, budget.excerptTokenBudget());
        Prompt prompt = fitToBudget(facts, factsJson, excerpts, schema, baseline);
        if (baseline != null) {
            progress.accept("Using the model of commit " + baseline.commitSha().substring(0, 12) + " as baseline for stable ids");
        }
        var validator = new C4GraphValidator(snapshot.paths());
        progress.accept("Prompt ready: ~" + prompt.estimatedTokens() + " tokens, " + excerpts.size()
                + " source excerpts, provider " + llm.provider());

        int maxAttempts = 1 + budget.maxRepairAttempts();
        int estimatedIn = 0, tokensIn = 0, tokensOut = 0;
        String model = "unknown";
        Prompt current = prompt;
        List<String> errors = List.of();

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            int estimate = current.estimatedTokens();
            if (estimate > budget.maxInputTokens()) {
                throw new ModelGenerationException("Prompt for attempt " + attempt + " needs ~" + estimate
                        + " input tokens, above the limit of " + budget.maxInputTokens(), errors, attempt - 1);
            }
            if (tokensIn + tokensOut + estimate + budget.maxOutputTokens() > budget.maxTotalTokens()) {
                throw new ModelGenerationException("Token budget of " + budget.maxTotalTokens()
                        + " would be exceeded by attempt " + attempt, errors, attempt - 1);
            }

            LOG.log(System.Logger.Level.INFO, "LLM attempt {0}/{1} via {2} for {3}: ~{4} input tokens, {5} excerpts",
                    attempt, maxAttempts, llm.provider(), facts.repo(), estimate, excerpts.size());
            progress.accept(attempt == 1 ? "Attempt 1/" + maxAttempts + ": asking " + llm.provider() + " for the C4 model"
                    : "Attempt " + attempt + "/" + maxAttempts + ": asking " + llm.provider() + " to repair " + errors.size() + " error(s)");
            LlmCompletion completion = call(current, schema);
            model = completion.model();
            estimatedIn += estimate;
            tokensIn += completion.inputTokens() >= 0 ? completion.inputTokens() : estimate;
            tokensOut += completion.outputTokens() >= 0 ? completion.outputTokens() : TokenEstimator.estimate(completion.text());

            errors = check(completion.text(), validator);
            if (errors.isEmpty()) {
                C4Draft draft = codec.parseDraft(completion.text()).draft().orElseThrow().normalized();
                progress.accept("Valid model: " + draft.nodes().size() + " elements, " + draft.edges().size() + " relationships");
                var stats = new GenerationStats(llm.provider(), model, attempt, estimatedIn, tokensIn, tokensOut, excerpts.size());
                return new Result(draft.toGraph(facts.repo(), facts.commitSha(), clock.instant()), stats);
            }
            LOG.log(System.Logger.Level.WARNING, "LLM attempt {0} invalid ({1} errors), first: {2}",
                    attempt, errors.size(), errors.getFirst());
            progress.accept("Attempt " + attempt + " invalid: " + errors.size() + " error(s), e.g. " + errors.getFirst());
            current = PromptBuilder.repair(prompt, completion.text(),
                    errors.subList(0, Math.min(errors.size(), MAX_ERRORS_IN_REPAIR)));
        }
        throw new ModelGenerationException("LLM output still invalid after " + maxAttempts + " attempts", errors, maxAttempts);
    }

    /** Schema errors first; semantic validation only runs on schema-valid output. */
    private List<String> check(String text, C4GraphValidator validator) {
        var parsed = codec.parseDraft(text);
        if (parsed.draft().isEmpty()) return parsed.errors();
        return validator.validate(parsed.draft().get().normalized()).stream().map(ValidationIssue::toString).toList();
    }

    /** One transparent retry for transient provider errors; it does not consume a repair attempt. */
    private LlmCompletion call(Prompt prompt, String schema) {
        var request = new LlmRequest(prompt.system(), prompt.user(), schema, budget.maxOutputTokens());
        try {
            return llm.complete(request);
        } catch (LlmException e) {
            if (!e.retryable()) throw e;
            LOG.log(System.Logger.Level.WARNING, "Transient LLM failure, retrying once: {0}", e.getMessage());
            return llm.complete(request);
        }
    }

    /** Drops excerpts from the end until the prompt fits; fails if the facts alone do not fit. */
    private Prompt fitToBudget(FactSheet facts, String factsJson, List<Excerpt> excerpts, String schema, C4Graph baseline) {
        var kept = new java.util.ArrayList<>(excerpts);
        Prompt prompt = PromptBuilder.build(facts, factsJson, kept, schema, baseline);
        while (prompt.estimatedTokens() > budget.maxInputTokens() && !kept.isEmpty()) {
            kept.removeLast();
            prompt = PromptBuilder.build(facts, factsJson, kept, schema, baseline);
        }
        if (prompt.estimatedTokens() > budget.maxInputTokens()) {
            throw new ModelGenerationException("Fact sheet alone needs ~" + prompt.estimatedTokens()
                    + " tokens, above ARCHLENS_LLM_MAX_INPUT_TOKENS=" + budget.maxInputTokens(), List.of(), 0);
        }
        excerpts.retainAll(kept);
        return prompt;
    }
}
