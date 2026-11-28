package io.archlens.adapter.out.analysis;

import io.archlens.application.port.out.DriftConfigPort;
import io.archlens.domain.drift.DriftConfig;
import io.archlens.domain.drift.DriftConfig.CycleScope;
import io.archlens.domain.drift.DriftConfig.ForbiddenDependency;
import io.archlens.domain.drift.DriftConfig.Ignore;
import io.archlens.domain.drift.DriftConfig.Layer;
import io.archlens.domain.drift.DriftConfig.RuleSettings;
import io.archlens.domain.drift.PackagePattern;
import io.archlens.domain.model.C4.Severity;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Parses {@code archlens.yml} (see docs/archlens-yml.md) on top of the defaults. Unknown keys and
 * bad values become config problems, reported as low-severity findings.
 */
public class ArchlensYmlParser implements DriftConfigPort {

    private static final Set<String> TOP_LEVEL = Set.of("version", "layers", "frameworks", "rules", "forbidden", "ignore");
    private static final Map<String, Layer> LAYER_KEYS = Map.of("domain", Layer.DOMAIN, "application", Layer.APPLICATION,
            "ports", Layer.PORT, "adapters", Layer.ADAPTER);

    @Override
    public DriftConfig parse(String content, String path) {
        var d = DriftConfig.defaults();
        var problems = new ArrayList<String>();
        Map<String, Object> root;
        try {
            var docs = Yamls.loadMaps(content == null ? "" : content);
            root = docs.isEmpty() ? Map.of() : docs.getFirst();
        } catch (RuntimeException e) {
            problems.add(path + " is not valid YAML: " + firstLine(e.getMessage()) + ". Using default rules.");
            return withProblems(d, problems, path);
        }
        root.keySet().stream().filter(k -> !TOP_LEVEL.contains(k)).sorted()
                .forEach(k -> problems.add("Unknown key '" + k + "' in " + path + " (allowed: " + String.join(", ", TOP_LEVEL.stream().sorted().toList()) + ")"));
        Object version = root.get("version");
        if (version != null && !"1".equals(String.valueOf(version))) problems.add("Unsupported version '" + version + "'; expected 1");

        var layers = new EnumMap<>(d.layers());
        Yamls.asMap(root.get("layers")).forEach((key, value) -> {
            Layer layer = LAYER_KEYS.get(key);
            if (layer == null) {
                problems.add("Unknown layer '" + key + "' (allowed: domain, application, ports, adapters)");
            } else {
                layers.put(layer, strings(value));
            }
        });

        var frameworks = root.containsKey("frameworks") ? strings(root.get("frameworks")) : d.frameworks();

        var rules = new LinkedHashMap<String, RuleSettings>();
        CycleScope scope = d.cycleScope();
        for (var entry : Yamls.asMap(root.get("rules")).entrySet()) {
            String id = entry.getKey();
            if (!DriftConfig.BUILT_IN.containsKey(id)) {
                problems.add("Unknown rule '" + id + "' (built-in: " + String.join(", ", DriftConfig.BUILT_IN.keySet().stream().sorted().toList()) + ")");
                continue;
            }
            Object v = entry.getValue();
            if (v instanceof Boolean b) {
                rules.put(id, new RuleSettings(b, null));
                continue;
            }
            var settings = Yamls.asMap(v);
            boolean enabled = !Boolean.FALSE.equals(settings.get("enabled"));
            rules.put(id, new RuleSettings(enabled, severity(settings.get("severity"), id, problems)));
            if (id.equals(DriftConfig.NO_CYCLES) && settings.containsKey("scope")) {
                try {
                    scope = CycleScope.valueOf(String.valueOf(settings.get("scope")).toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException e) {
                    problems.add("no-cycles.scope must be modules, packages or both");
                }
            }
        }

        var forbidden = new ArrayList<ForbiddenDependency>();
        int i = 0;
        for (Object item : Yamls.asList(root.get("forbidden"))) {
            i++;
            var m = Yamls.asMap(item);
            var from = pattern(m.get("from"), "forbidden[" + i + "].from", problems);
            var to = pattern(m.get("to"), "forbidden[" + i + "].to", problems);
            if (from == null || to == null) continue;
            Severity sev = severity(m.get("severity"), "forbidden[" + i + "]", problems);
            forbidden.add(new ForbiddenDependency(Yamls.str(m.get("id")), from, to, sev == null ? Severity.HIGH : sev,
                    Yamls.str(m.get("reason"))));
        }

        var ignores = new ArrayList<Ignore>();
        i = 0;
        for (Object item : Yamls.asList(root.get("ignore"))) {
            i++;
            var m = Yamls.asMap(item);
            String rule = m.containsKey("rule") ? Yamls.str(m.get("rule")) : "*";
            var from = m.containsKey("from") ? pattern(m.get("from"), "ignore[" + i + "].from", problems) : new PackagePattern("*");
            var to = m.containsKey("to") ? pattern(m.get("to"), "ignore[" + i + "].to", problems) : new PackagePattern("*");
            if (from != null && to != null) ignores.add(new Ignore(rule, from, to));
        }

        return new DriftConfig(layers, frameworks, rules, scope, forbidden, ignores, problems, path);
    }

    private static DriftConfig withProblems(DriftConfig d, List<String> problems, String path) {
        return new DriftConfig(d.layers(), d.frameworks(), d.rules(), d.cycleScope(), d.forbidden(), d.ignores(), problems, path);
    }

    private static Severity severity(Object value, String where, List<String> problems) {
        if (value == null) return null;
        try {
            return Severity.valueOf(String.valueOf(value).toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            problems.add(where + ": severity must be high, medium or low (got '" + value + "')");
            return null;
        }
    }

    private static PackagePattern pattern(Object value, String where, List<String> problems) {
        if (value == null) {
            problems.add(where + " is required");
            return null;
        }
        try {
            return new PackagePattern(String.valueOf(value).strip());
        } catch (IllegalArgumentException e) {
            problems.add(where + ": " + e.getMessage());
            return null;
        }
    }

    private static List<String> strings(Object value) {
        if (value instanceof String s) return List.of(s);
        return Yamls.asList(value).stream().map(String::valueOf).toList();
    }

    private static String firstLine(String s) {
        return s == null ? "parse error" : s.lines().findFirst().orElse(s);
    }
}
