package io.archlens.domain.drift;

import io.archlens.domain.model.C4.Severity;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Drift rules for one repository: defaults, optionally overridden by {@code archlens.yml} at the
 * analysed commit. {@code problems} holds config errors; they are reported as findings instead of
 * failing the analysis.
 *
 * @param layers     package segment names that mark a layer (deepest matching segment wins)
 * @param frameworks package prefixes the domain must not import
 * @param rules      built-in rule id → settings (absent = default)
 * @param source     path of the config file, or null for defaults
 */
public record DriftConfig(Map<Layer, List<String>> layers, List<String> frameworks, Map<String, RuleSettings> rules,
                          CycleScope cycleScope, List<ForbiddenDependency> forbidden, List<Ignore> ignores,
                          List<String> problems, String source) {

    public enum Layer { DOMAIN, APPLICATION, PORT, ADAPTER }

    public enum CycleScope { MODULES, PACKAGES, BOTH }

    public static final String DOMAIN_INDEPENDENCE = "domain-independence";
    public static final String NO_CYCLES = "no-cycles";
    public static final String NO_SHARED_DATABASE = "no-shared-database";
    public static final String ADAPTERS_DEPEND_ON_PORTS = "adapters-depend-on-ports";
    public static final String FORBIDDEN_DEPENDENCY = "forbidden-dependency";
    public static final String CONFIG_PROBLEM = "archlens-config";

    public static final Map<String, Severity> BUILT_IN = defaultsBySeverity();

    public record RuleSettings(boolean enabled, Severity severity) {
    }

    /** A user rule: packages matching {@code from} must not import packages matching {@code to}. */
    public record ForbiddenDependency(String id, PackagePattern from, PackagePattern to, Severity severity, String reason) {
    }

    /** Suppresses findings of {@code rule} ("*" = any) whose from/to match the patterns. */
    public record Ignore(String rule, PackagePattern from, PackagePattern to) {
    }

    public DriftConfig {
        layers = Map.copyOf(new EnumMap<>(layers));
        frameworks = List.copyOf(frameworks);
        rules = Map.copyOf(rules);
        Objects.requireNonNull(cycleScope, "cycleScope");
        forbidden = List.copyOf(forbidden);
        ignores = List.copyOf(ignores);
        problems = List.copyOf(problems);
    }

    public static DriftConfig defaults() {
        var layers = new EnumMap<Layer, List<String>>(Layer.class);
        layers.put(Layer.DOMAIN, List.of("domain", "model", "core"));
        layers.put(Layer.APPLICATION, List.of("application", "usecase", "usecases"));
        layers.put(Layer.PORT, List.of("port", "ports", "spi"));
        layers.put(Layer.ADAPTER, List.of("adapter", "adapters", "infrastructure", "infra", "persistence", "web", "rest",
                "api", "controller", "controllers", "messaging", "client", "clients", "gateway"));
        return new DriftConfig(layers, List.of("org.springframework", "jakarta.persistence", "javax.persistence",
                "org.hibernate", "com.fasterxml.jackson", "io.micronaut", "io.quarkus", "jakarta.ws.rs", "javax.ws.rs"),
                Map.of(), CycleScope.BOTH, List.of(), List.of(), List.of(), null);
    }

    public boolean enabled(String rule) {
        var s = rules.get(rule);
        return s == null || s.enabled();
    }

    public Severity severity(String rule) {
        var s = rules.get(rule);
        return s != null && s.severity() != null ? s.severity() : BUILT_IN.getOrDefault(rule, Severity.MEDIUM);
    }

    private static Map<String, Severity> defaultsBySeverity() {
        var m = new LinkedHashMap<String, Severity>();
        m.put(DOMAIN_INDEPENDENCE, Severity.HIGH);
        m.put(NO_CYCLES, Severity.MEDIUM);
        m.put(NO_SHARED_DATABASE, Severity.HIGH);
        m.put(ADAPTERS_DEPEND_ON_PORTS, Severity.MEDIUM);
        return Map.copyOf(m);
    }
}
