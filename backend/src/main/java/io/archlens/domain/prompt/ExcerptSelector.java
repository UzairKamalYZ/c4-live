package io.archlens.domain.prompt;

import io.archlens.domain.facts.FactSheet;
import io.archlens.domain.facts.FactSheet.CodeComponent;
import io.archlens.domain.facts.FactSheet.Stereotype;
import io.archlens.domain.source.SourceSnapshot;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Picks representative source excerpts within a token budget: entry points, controllers,
 * listeners, clients, deployment and config files first. Every excerpt is redacted and
 * capped in lines. Deterministic for a given snapshot + fact sheet + budget.
 */
public final class ExcerptSelector {

    static final int MAX_LINES = 120;
    static final int MIN_USEFUL_TOKENS = 80;
    private static final Pattern README = Pattern.compile("(?i)readme(\\.(md|rst|txt|adoc))?");
    private static final Pattern COMPOSE = Pattern.compile("(?i)(^|.*/)(docker-)?compose([.-][^/]+)?\\.ya?ml");
    private static final Pattern APP_CONFIG = Pattern.compile("(^|.*/)(application|bootstrap)([-.][\\w-]+)?\\.(ya?ml|properties)");

    private ExcerptSelector() {
    }

    public static List<Excerpt> select(SourceSnapshot snapshot, FactSheet facts, int tokenBudget) {
        var candidates = candidates(snapshot, facts);
        var out = new ArrayList<Excerpt>();
        int remaining = tokenBudget;
        for (var entry : candidates.entrySet()) {
            if (remaining < MIN_USEFUL_TOKENS) break;
            String content = snapshot.content(entry.getKey()).orElse(null);
            if (content == null || content.isBlank()) continue;
            Excerpt excerpt = bound(entry.getKey(), entry.getValue(), content, remaining);
            if (excerpt == null) continue;
            out.add(excerpt);
            remaining -= excerpt.estimatedTokens();
        }
        return out;
    }

    /** Ordered path → reason; first occurrence wins. */
    private static Map<String, String> candidates(SourceSnapshot snapshot, FactSheet facts) {
        var ordered = new LinkedHashMap<String, String>();
        snapshot.files().keySet().stream().filter(p -> README.matcher(p).matches()).sorted()
                .forEach(p -> ordered.putIfAbsent(p, "readme"));
        addComponents(ordered, facts, Stereotype.APPLICATION, "entry point");
        snapshot.files().keySet().stream().filter(p -> COMPOSE.matcher(p).matches()).sorted()
                .forEach(p -> ordered.putIfAbsent(p, "deployment"));
        addComponents(ordered, facts, Stereotype.CONTROLLER, "controller");
        addComponents(ordered, facts, Stereotype.LISTENER, "message listener");
        addComponents(ordered, facts, Stereotype.CLIENT, "outbound client");
        facts.messaging().forEach(m -> m.evidence().stream().filter(p -> p.endsWith(".java"))
                .forEach(p -> ordered.putIfAbsent(p, "messaging")));
        facts.outboundCalls().forEach(c -> c.evidence().stream().filter(p -> p.endsWith(".java"))
                .forEach(p -> ordered.putIfAbsent(p, "outbound call")));
        snapshot.files().keySet().stream().filter(p -> APP_CONFIG.matcher(p).matches()).sorted()
                .forEach(p -> ordered.putIfAbsent(p, "configuration"));
        addComponents(ordered, facts, Stereotype.SERVICE, "service");
        addComponents(ordered, facts, Stereotype.REPOSITORY, "repository");
        addComponents(ordered, facts, Stereotype.CONFIGURATION, "configuration class");
        return ordered;
    }

    private static void addComponents(Map<String, String> ordered, FactSheet facts, Stereotype stereotype, String reason) {
        facts.components().stream().filter(c -> c.stereotype() == stereotype)
                .map(CodeComponent::evidence).flatMap(List::stream).sorted()
                .forEach(p -> ordered.putIfAbsent(p, reason));
    }

    private static Excerpt bound(String path, String reason, String raw, int remainingTokens) {
        String redacted = SecretRedactor.redact(raw);
        String[] lines = redacted.split("\n", -1);
        boolean truncated = lines.length > MAX_LINES;
        String text = truncated ? String.join("\n", List.of(lines).subList(0, MAX_LINES)) : redacted;
        int overhead = TokenEstimator.estimate(path) + 12;
        int maxChars = TokenEstimator.charsFor(remainingTokens - overhead);
        if (maxChars < TokenEstimator.charsFor(MIN_USEFUL_TOKENS / 2)) return null;
        if (text.length() > maxChars) {
            int cut = text.lastIndexOf('\n', maxChars);
            text = text.substring(0, cut > 0 ? cut : maxChars);
            truncated = true;
        }
        return new Excerpt(path, reason, text, truncated);
    }
}
