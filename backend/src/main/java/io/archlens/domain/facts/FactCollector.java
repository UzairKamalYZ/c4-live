package io.archlens.domain.facts;

import io.archlens.domain.facts.FactSheet.ApiSpec;
import io.archlens.domain.facts.FactSheet.BuildModule;
import io.archlens.domain.facts.FactSheet.CodeComponent;
import io.archlens.domain.facts.FactSheet.DataStore;
import io.archlens.domain.facts.FactSheet.Deployable;
import io.archlens.domain.facts.FactSheet.Endpoint;
import io.archlens.domain.facts.FactSheet.Evidenced;
import io.archlens.domain.facts.FactSheet.Framework;
import io.archlens.domain.facts.FactSheet.ImportEdge;
import io.archlens.domain.facts.FactSheet.ImportGraph;
import io.archlens.domain.facts.FactSheet.InfraResource;
import io.archlens.domain.facts.FactSheet.MessagingChannel;
import io.archlens.domain.facts.FactSheet.OutboundCall;
import io.archlens.domain.facts.FactSheet.PackageNode;
import io.archlens.domain.facts.FactSheet.TreeStats;
import io.archlens.domain.source.SourceSnapshot;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * Mutable accumulator that extractors write into. Enforces the evidence invariant at the
 * door: a fact whose evidence paths are missing from the tree is rejected with a warning.
 * {@link #build()} produces a deterministic (sorted, de-duplicated) {@link FactSheet}.
 */
public final class FactCollector {

    private static final int MAX_EDGE_EVIDENCE = 5;

    private final SourceSnapshot snapshot;
    private final Set<String> treePaths;
    private final ModuleResolver modules;

    private final List<BuildModule> buildModules = new ArrayList<>();
    private final List<Framework> explicitFrameworks = new ArrayList<>();
    private final Set<CodeComponent> components = new LinkedHashSet<>();
    private final Set<Endpoint> endpoints = new LinkedHashSet<>();
    private final Set<OutboundCall> outboundCalls = new LinkedHashSet<>();
    private final Set<MessagingChannel> messaging = new LinkedHashSet<>();
    private final List<DataStore> dataStores = new ArrayList<>();
    private final Set<Deployable> deployables = new LinkedHashSet<>();
    private final Set<ApiSpec> apiSpecs = new LinkedHashSet<>();
    private final Set<InfraResource> infrastructure = new LinkedHashSet<>();
    private final Map<String, Set<String>> packageFiles = new TreeMap<>();
    private final Map<String, Map<String, Set<String>>> packageImports = new TreeMap<>();
    private final List<String> warnings = new ArrayList<>();

    public FactCollector(SourceSnapshot snapshot) {
        this.snapshot = Objects.requireNonNull(snapshot);
        this.treePaths = snapshot.paths();
        this.modules = new ModuleResolver(snapshot.tree());
        if (snapshot.treeTruncated()) {
            warn("Repository tree is truncated; facts may be incomplete");
        }
        if (!snapshot.skippedFiles().isEmpty()) {
            warn(snapshot.skippedFiles().size() + " candidate files skipped due to size limits");
        }
    }

    public String moduleOf(String path) {
        return modules.moduleOf(path);
    }

    public void warn(String message) {
        warnings.add(message);
    }

    public void addModule(BuildModule module) {
        if (accept(module)) buildModules.add(module);
    }

    public void addFramework(Framework framework) {
        if (accept(framework)) explicitFrameworks.add(framework);
    }

    public void addComponent(CodeComponent c) {
        if (accept(c)) components.add(c);
    }

    public void addEndpoint(Endpoint e) {
        if (accept(e)) endpoints.add(e);
    }

    public void addOutboundCall(OutboundCall c) {
        if (accept(c)) outboundCalls.add(c);
    }

    public void addMessaging(MessagingChannel m) {
        if (accept(m)) messaging.add(m);
    }

    public void addDataStore(DataStore d) {
        if (accept(d)) dataStores.add(d);
    }

    public void addDeployable(Deployable d) {
        if (accept(d)) deployables.add(d);
    }

    public void addApiSpec(ApiSpec s) {
        if (accept(s)) apiSpecs.add(s);
    }

    public void addInfra(InfraResource r) {
        if (accept(r)) infrastructure.add(r);
    }

    /** Records that {@code path} declares {@code pkg}. */
    public void declarePackage(String pkg, String path) {
        if (exists(path)) packageFiles.computeIfAbsent(pkg, k -> new TreeSet<>()).add(path);
    }

    /** Records that a file in {@code fromPkg} imports something from {@code toPkg}. */
    public void addImport(String fromPkg, String toPkg, String path) {
        if (!exists(path) || fromPkg.equals(toPkg)) return;
        packageImports.computeIfAbsent(fromPkg, k -> new TreeMap<>())
                .computeIfAbsent(toPkg, k -> new TreeSet<>())
                .add(path);
    }

    public FactSheet build() {
        var modulesSorted = buildModules.stream().sorted(Comparator.comparing(BuildModule::id)).toList();
        var frameworks = mergeFrameworks(FrameworkCatalog.detect(modulesSorted), explicitFrameworks);
        return new FactSheet(
                snapshot.repo().toString(),
                snapshot.commitSha(),
                snapshot.defaultBranch(),
                new TreeStats(snapshot.tree().size(), snapshot.files().size(), snapshot.skippedFiles().size(),
                        snapshot.treeTruncated()),
                LanguageDetector.detect(snapshot.tree()),
                frameworks,
                modulesSorted,
                sorted(components, Comparator.comparing(CodeComponent::fqcn).thenComparing(c -> c.stereotype().name())),
                sorted(endpoints, Comparator.comparing(Endpoint::path).thenComparing(Endpoint::method)
                        .thenComparing(Endpoint::handler)),
                sorted(outboundCalls, Comparator.comparing(OutboundCall::module).thenComparing(OutboundCall::target)
                        .thenComparing(c -> c.kind().name())),
                sorted(messaging, Comparator.comparing((MessagingChannel m) -> m.technology().name())
                        .thenComparing(MessagingChannel::destination).thenComparing(m -> m.direction().name())
                        .thenComparing(MessagingChannel::module)),
                mergeDataStores(),
                sorted(deployables, Comparator.comparing((Deployable d) -> d.kind().name()).thenComparing(Deployable::name)),
                sorted(apiSpecs, Comparator.comparing(s -> s.evidence().getFirst())),
                sorted(infrastructure, Comparator.comparing((InfraResource r) -> r.tool().name())
                        .thenComparing(InfraResource::type).thenComparing(InfraResource::name)),
                buildImportGraph(),
                List.copyOf(warnings));
    }

    private boolean accept(Evidenced fact) {
        if (fact.evidence() == null || fact.evidence().isEmpty()) {
            warn("Dropped fact without evidence: " + fact);
            return false;
        }
        for (String path : fact.evidence()) {
            if (!exists(path)) {
                warn("Dropped fact citing unknown path '" + path + "'");
                return false;
            }
        }
        return true;
    }

    private boolean exists(String path) {
        return treePaths.contains(path);
    }

    private static <T> List<T> sorted(Set<T> items, Comparator<T> order) {
        return items.stream().sorted(order).toList();
    }

    private static List<Framework> mergeFrameworks(List<Framework> detected, List<Framework> explicit) {
        var byName = new TreeMap<String, Framework>();
        for (var f : detected) byName.put(f.name(), f);
        for (var f : explicit) {
            byName.merge(f.name(), f, (a, b) -> new Framework(a.name(),
                    a.version() != null ? a.version() : b.version(),
                    union(a.modules(), b.modules()), union(a.evidence(), b.evidence())));
        }
        return List.copyOf(byName.values());
    }

    private List<DataStore> mergeDataStores() {
        Function<DataStore, String> key = d -> d.technology() + "|" + d.host() + "|" + d.database();
        var merged = new TreeMap<String, DataStore>();
        for (var d : dataStores) {
            merged.merge(key.apply(d), d, (a, b) -> new DataStore(a.technology(), a.host(), a.database(),
                    union(a.modules(), b.modules()), union(a.evidence(), b.evidence())));
        }
        return merged.values().stream()
                .map(d -> new DataStore(d.technology(), d.host(), d.database(),
                        d.modules().stream().sorted().distinct().toList(),
                        d.evidence().stream().sorted().distinct().toList()))
                .toList();
    }

    private ImportGraph buildImportGraph() {
        var packages = new ArrayList<PackageNode>();
        var packageModule = new HashMap<String, String>();
        packageFiles.forEach((pkg, files) -> {
            String module = modules.moduleOf(files.iterator().next());
            packageModule.put(pkg, module);
            packages.add(new PackageNode(pkg, module, files.size()));
        });

        var packageEdges = new ArrayList<ImportEdge>();
        var externalEdges = new ArrayList<ImportEdge>();
        var moduleEdgeFiles = new TreeMap<String, Map<String, Set<String>>>();
        packageImports.forEach((from, targets) -> targets.forEach((to, files) -> {
            if (!packageFiles.containsKey(from)) return;
            if (!packageFiles.containsKey(to)) { // third-party (JDK is never architecture-relevant)
                if (!to.startsWith("java.")) externalEdges.add(new ImportEdge(from, to, files.size(), limit(files)));
                return;
            }
            packageEdges.add(new ImportEdge(from, to, files.size(), limit(files)));
            String fromModule = packageModule.get(from);
            String toModule = packageModule.get(to);
            if (!fromModule.equals(toModule)) {
                moduleEdgeFiles.computeIfAbsent(fromModule, k -> new TreeMap<>())
                        .computeIfAbsent(toModule, k -> new TreeSet<>()).addAll(files);
            }
        }));

        var moduleEdges = new ArrayList<ImportEdge>();
        moduleEdgeFiles.forEach((from, targets) -> targets.forEach((to, files) ->
                moduleEdges.add(new ImportEdge(from, to, files.size(), limit(files)))));
        return new ImportGraph(packages, packageEdges, moduleEdges, externalEdges);
    }

    private static List<String> limit(Set<String> files) {
        return files.stream().limit(MAX_EDGE_EVIDENCE).toList();
    }

    private static List<String> union(List<String> a, List<String> b) {
        var set = new LinkedHashMap<String, Boolean>();
        a.forEach(x -> set.put(x, true));
        b.forEach(x -> set.put(x, true));
        return List.copyOf(set.keySet());
    }
}
