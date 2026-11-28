package io.archlens.domain.drift;

import io.archlens.domain.drift.DriftConfig.CycleScope;
import io.archlens.domain.drift.DriftConfig.Layer;
import io.archlens.domain.facts.FactSheet;
import io.archlens.domain.facts.FactSheet.ImportEdge;
import io.archlens.domain.model.C4;
import io.archlens.domain.model.C4.Edge;
import io.archlens.domain.model.C4.Node;
import io.archlens.domain.model.C4.Severity;
import io.archlens.domain.model.C4.Violation;
import io.archlens.domain.model.C4Graph;
import io.archlens.domain.facts.ModuleResolver;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Deterministic architecture rules over the C4 graph and the import graph (never the LLM).
 * Built-in rules: domain independence, no cycles, no shared database, adapters depend on ports;
 * plus user-defined forbidden dependencies and ignores from {@code archlens.yml}.
 */
public final class DriftEngine {

    private static final int MAX_EVIDENCE = 5;

    private DriftEngine() {
    }

    public static List<Violation> evaluate(C4Graph graph, FactSheet facts, DriftConfig config) {
        var out = new ArrayList<Violation>();
        var imports = facts == null ? null : facts.importGraph();
        if (imports != null) {
            if (config.enabled(DriftConfig.DOMAIN_INDEPENDENCE)) domainIndependence(imports, config, out);
            if (config.enabled(DriftConfig.ADAPTERS_DEPEND_ON_PORTS)) adaptersDependOnPorts(imports, config, out);
            if (config.enabled(DriftConfig.NO_CYCLES)) cycles(imports, config, out);
            forbidden(imports, config, out);
        }
        if (config.enabled(DriftConfig.NO_SHARED_DATABASE)) sharedDatabases(graph, facts, config, out);
        for (String problem : config.problems()) {
            out.add(new Violation(DriftConfig.CONFIG_PROBLEM, Severity.LOW, null, null,
                    config.source() == null ? List.of() : List.of(config.source()), problem));
        }
        return out.stream()
                .filter(v -> config.ignores().stream().noneMatch(i -> ignored(i, v)))
                .distinct()
                .sorted(Comparator.comparing((Violation v) -> v.severity().ordinal())
                        .thenComparing(Violation::ruleId)
                        .thenComparing(v -> String.valueOf(v.from()))
                        .thenComparing(v -> String.valueOf(v.to())))
                .toList();
    }

    // --- domain must not depend on adapters/infrastructure or frameworks --------------------------

    private static void domainIndependence(FactSheet.ImportGraph imports, DriftConfig config, List<Violation> out) {
        Severity severity = config.severity(DriftConfig.DOMAIN_INDEPENDENCE);
        for (ImportEdge e : imports.packageEdges()) {
            if (layer(e.from(), config) == Layer.DOMAIN && layer(e.to(), config) == Layer.ADAPTER) {
                out.add(new Violation(DriftConfig.DOMAIN_INDEPENDENCE, severity, e.from(), e.to(), limit(e.evidence()),
                        "Define a port (interface) owned by the domain and implement it in " + e.to()
                                + ", so the dependency points from the adapter to the domain."));
            }
        }
        // framework imports, aggregated per (domain package, framework)
        Map<String, Set<String>> byPair = new TreeMap<>();
        for (ImportEdge e : imports.externalImports()) {
            if (layer(e.from(), config) != Layer.DOMAIN) continue;
            config.frameworks().stream().filter(f -> e.to().equals(f) || e.to().startsWith(f + ".")).findFirst()
                    .ifPresent(f -> byPair.computeIfAbsent(e.from() + "|" + f, k -> new TreeSet<>()).addAll(e.evidence()));
        }
        byPair.forEach((key, files) -> {
            String[] parts = key.split("\\|", 2);
            out.add(new Violation(DriftConfig.DOMAIN_INDEPENDENCE, severity, parts[0], parts[1], limit(List.copyOf(files)),
                    "Keep " + parts[1] + " types and annotations out of the domain model; map to framework types in an adapter."));
        });
    }

    // --- ports/application must not depend on adapters ------------------------------------------

    private static void adaptersDependOnPorts(FactSheet.ImportGraph imports, DriftConfig config, List<Violation> out) {
        for (ImportEdge e : imports.packageEdges()) {
            Layer from = layer(e.from(), config);
            if ((from == Layer.PORT || from == Layer.APPLICATION) && layer(e.to(), config) == Layer.ADAPTER) {
                out.add(new Violation(DriftConfig.ADAPTERS_DEPEND_ON_PORTS, config.severity(DriftConfig.ADAPTERS_DEPEND_ON_PORTS),
                        e.from(), e.to(), limit(e.evidence()),
                        "Ports and use cases must not know adapters: depend on an interface in " + e.from()
                                + " and let " + e.to() + " implement it."));
            }
        }
    }

    // --- cycles between modules / packages --------------------------------------------------------

    private static void cycles(FactSheet.ImportGraph imports, DriftConfig config, List<Violation> out) {
        Severity severity = config.severity(DriftConfig.NO_CYCLES);
        if (config.cycleScope() != CycleScope.PACKAGES) {
            for (var scc : stronglyConnected(imports.moduleEdges())) {
                out.add(cycleViolation("modules", scc, imports.moduleEdges(), severity));
            }
        }
        if (config.cycleScope() != CycleScope.MODULES) {
            for (var scc : stronglyConnected(imports.packageEdges())) {
                out.add(cycleViolation("packages", scc, imports.packageEdges(), severity));
            }
        }
    }

    private static Violation cycleViolation(String kind, List<String> members, List<ImportEdge> edges, Severity severity) {
        var set = new LinkedHashSet<>(members);
        var evidence = new TreeSet<String>();
        edges.stream().filter(e -> set.contains(e.from()) && set.contains(e.to())).forEach(e -> evidence.addAll(e.evidence()));
        String first = members.getFirst();
        String last = members.size() == 2 ? members.get(1) : String.join(" → ", members.subList(1, members.size()));
        return new Violation(DriftConfig.NO_CYCLES, severity, first, last, limit(List.copyOf(evidence)),
                "Dependency cycle between " + kind + " " + String.join(", ", members)
                        + ". Break it by moving the shared abstraction into one of them or by inverting one dependency.");
    }

    /** Tarjan's SCC; returns components with more than one member, members sorted, deterministic. */
    static List<List<String>> stronglyConnected(List<ImportEdge> edges) {
        Map<String, List<String>> adj = new TreeMap<>();
        for (ImportEdge e : edges) {
            adj.computeIfAbsent(e.from(), k -> new ArrayList<>()).add(e.to());
            adj.computeIfAbsent(e.to(), k -> new ArrayList<>());
        }
        adj.values().forEach(l -> l.sort(Comparator.naturalOrder()));
        var index = new HashMap<String, Integer>();
        var low = new HashMap<String, Integer>();
        var onStack = new LinkedHashSet<String>();
        Deque<String> stack = new ArrayDeque<>();
        var result = new ArrayList<List<String>>();
        int[] counter = {0};
        for (String v : adj.keySet()) {
            if (!index.containsKey(v)) strongConnect(v, adj, index, low, onStack, stack, result, counter);
        }
        result.sort(Comparator.comparing(List::getFirst));
        return result;
    }

    private static void strongConnect(String v, Map<String, List<String>> adj, Map<String, Integer> index,
                                      Map<String, Integer> low, Set<String> onStack, Deque<String> stack,
                                      List<List<String>> result, int[] counter) {
        index.put(v, counter[0]);
        low.put(v, counter[0]++);
        stack.push(v);
        onStack.add(v);
        for (String w : adj.get(v)) {
            if (!index.containsKey(w)) {
                strongConnect(w, adj, index, low, onStack, stack, result, counter);
                low.put(v, Math.min(low.get(v), low.get(w)));
            } else if (onStack.contains(w)) {
                low.put(v, Math.min(low.get(v), index.get(w)));
            }
        }
        if (low.get(v).equals(index.get(v))) {
            var component = new ArrayList<String>();
            String w;
            do {
                w = stack.pop();
                onStack.remove(w);
                component.add(w);
            } while (!w.equals(v));
            if (component.size() > 1) {
                component.sort(Comparator.naturalOrder());
                result.add(component);
            }
        }
    }

    // --- one database per service -------------------------------------------------------------------

    private static void sharedDatabases(C4Graph graph, FactSheet facts, DriftConfig config, List<Violation> out) {
        Severity severity = config.severity(DriftConfig.NO_SHARED_DATABASE);
        Map<String, Node> byId = new HashMap<>();
        graph.nodes().forEach(n -> byId.put(n.id(), n));
        Map<String, Set<String>> users = new TreeMap<>();
        Map<String, Set<String>> evidence = new TreeMap<>();
        for (Edge e : graph.edges()) {
            Node to = byId.get(e.to());
            Node from = byId.get(e.from());
            if (to == null || from == null || to.type() != C4.NodeType.DATABASE) continue;
            Node container = from.level() == C4.Level.L3 && from.parent() != null ? byId.get(from.parent()) : from;
            if (container == null || container.type() != C4.NodeType.CONTAINER) continue;
            users.computeIfAbsent(to.id(), k -> new TreeSet<>()).add(container.id());
            evidence.computeIfAbsent(to.id(), k -> new TreeSet<>()).addAll(e.evidence());
        }
        var reported = new ArrayList<String>();
        users.forEach((db, containers) -> {
            if (containers.size() < 2) return;
            reported.add(db);
            out.add(new Violation(DriftConfig.NO_SHARED_DATABASE, severity, String.join(", ", containers), db,
                    limit(List.copyOf(evidence.get(db))),
                    "Give each service its own schema/database; share data through an API or events owned by one service."));
        });
        // fallback: static facts (config files) when the model merged or missed the relationship
        if (reported.isEmpty() && facts != null) {
            for (var store : facts.dataStores()) {
                var services = store.modules().stream().filter(m -> !m.equals(ModuleResolver.ROOT)).sorted().toList();
                if (services.size() < 2 || "redis".equals(store.technology())) continue;
                String name = store.host() + (store.database() == null ? "" : "/" + store.database());
                out.add(new Violation(DriftConfig.NO_SHARED_DATABASE, severity, String.join(", ", services), name,
                        limit(store.evidence()),
                        "Give each service its own schema/database; share data through an API or events owned by one service."));
            }
        }
    }

    // --- user rules ------------------------------------------------------------------------------------

    private static void forbidden(FactSheet.ImportGraph imports, DriftConfig config, List<Violation> out) {
        if (config.forbidden().isEmpty()) return;
        var all = new ArrayList<>(imports.packageEdges());
        all.addAll(imports.externalImports());
        for (var rule : config.forbidden()) {
            Map<String, ImportEdge> hits = new LinkedHashMap<>();
            for (ImportEdge e : all) {
                if (rule.from().matches(e.from()) && rule.to().matches(e.to())) hits.putIfAbsent(e.from() + "->" + e.to(), e);
            }
            hits.values().forEach(e -> out.add(new Violation(
                    rule.id() == null ? DriftConfig.FORBIDDEN_DEPENDENCY : DriftConfig.FORBIDDEN_DEPENDENCY + ":" + rule.id(),
                    rule.severity(), e.from(), e.to(), limit(e.evidence()),
                    rule.reason() == null ? "Forbidden by archlens.yml: " + rule.from().pattern() + " must not depend on "
                            + rule.to().pattern() : rule.reason())));
        }
    }

    // --- helpers ---------------------------------------------------------------------------------------

    /** Layer of a package: the deepest segment that names a layer, else null. */
    static Layer layer(String pkg, DriftConfig config) {
        String[] segments = pkg.split("\\.");
        for (int i = segments.length - 1; i >= 0; i--) {
            for (var entry : config.layers().entrySet()) {
                if (entry.getValue().contains(segments[i])) return entry.getKey();
            }
        }
        return null;
    }

    private static boolean ignored(DriftConfig.Ignore ignore, Violation v) {
        boolean ruleMatches = ignore.rule().equals("*") || v.ruleId().equals(ignore.rule()) || v.ruleId().startsWith(ignore.rule() + ":");
        return ruleMatches && ignore.from().matches(nonNull(v.from())) && ignore.to().matches(nonNull(v.to()));
    }

    private static String nonNull(String s) {
        return s == null ? "" : s;
    }

    private static List<String> limit(List<String> evidence) {
        return evidence.stream().distinct().limit(MAX_EVIDENCE).toList();
    }
}
