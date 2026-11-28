package io.archlens.domain.facts;

import java.util.List;
import java.util.Objects;

/**
 * Deterministic output of static analysis — the only description of the code the LLM sees
 * (besides bounded excerpts). Every fact carries {@code evidence}: repo-relative paths that
 * exist in the tree at {@link #commitSha()}. Lists are sorted for stable diffs and caching.
 */
public record FactSheet(
        String repo,
        String commitSha,
        String defaultBranch,
        TreeStats tree,
        List<LanguageStat> languages,
        List<Framework> frameworks,
        List<BuildModule> modules,
        List<CodeComponent> components,
        List<Endpoint> endpoints,
        List<OutboundCall> outboundCalls,
        List<MessagingChannel> messaging,
        List<DataStore> dataStores,
        List<Deployable> deployables,
        List<ApiSpec> apiSpecs,
        List<InfraResource> infrastructure,
        ImportGraph importGraph,
        List<String> warnings) {

    public FactSheet {
        Objects.requireNonNull(repo);
        Objects.requireNonNull(commitSha);
        languages = List.copyOf(languages);
        frameworks = List.copyOf(frameworks);
        modules = List.copyOf(modules);
        components = List.copyOf(components);
        endpoints = List.copyOf(endpoints);
        outboundCalls = List.copyOf(outboundCalls);
        messaging = List.copyOf(messaging);
        dataStores = List.copyOf(dataStores);
        deployables = List.copyOf(deployables);
        apiSpecs = List.copyOf(apiSpecs);
        infrastructure = List.copyOf(infrastructure);
        warnings = List.copyOf(warnings);
    }

    /** Common shape of all facts. */
    public interface Evidenced {
        List<String> evidence();
    }

    public record TreeStats(int totalFiles, int fetchedFiles, int skippedFiles, boolean truncated) {
    }

    public record LanguageStat(String language, int files, long bytes) {
    }

    public record Framework(String name, String version, List<String> modules, List<String> evidence) implements Evidenced {
    }

    public record Dependency(String coordinate, String version) {
    }

    public enum BuildTool { MAVEN, GRADLE, NPM, GO }

    /**
     * @param id   directory of the build file ("." for the repository root); used as module key everywhere
     * @param name declared name (artifactId, package name, Go module path)
     */
    public record BuildModule(String id, String name, BuildTool buildTool, String packaging,
                              List<String> submodules, List<Dependency> dependencies,
                              List<String> evidence) implements Evidenced {
    }

    public enum Stereotype {
        APPLICATION, CONTROLLER, SERVICE, REPOSITORY, COMPONENT, CONFIGURATION, LISTENER, CLIENT, ENTITY
    }

    public record CodeComponent(String name, String fqcn, Stereotype stereotype, String module,
                                List<String> evidence) implements Evidenced {
    }

    public record Endpoint(String method, String path, String handler, String module,
                           List<String> evidence) implements Evidenced {
    }

    public enum OutboundKind { FEIGN, REST_TEMPLATE, WEB_CLIENT, REST_CLIENT, HTTP_INTERFACE, CONFIGURED_URL }

    public record OutboundCall(OutboundKind kind, String target, String module,
                               List<String> evidence) implements Evidenced {
    }

    public enum MessagingTechnology { KAFKA, RABBITMQ, JMS, SQS, SNS, NATS, PULSAR }

    public enum Direction { CONSUME, PRODUCE, BROKER }

    public record MessagingChannel(MessagingTechnology technology, String destination, Direction direction,
                                   String module, List<String> evidence) implements Evidenced {
    }

    /**
     * A database or cache. Entries with the same technology/host/database are merged, so
     * {@code modules} lists every module that is configured to use it.
     */
    public record DataStore(String technology, String host, String database, List<String> modules,
                            List<String> evidence) implements Evidenced {
    }

    public enum DeployableKind { DOCKERFILE, COMPOSE_SERVICE, K8S_WORKLOAD, K8S_SERVICE, HELM_CHART }

    public record Deployable(String name, DeployableKind kind, String image, String module, List<String> ports,
                             List<String> dependsOn, List<String> evidence) implements Evidenced {
    }

    public record ApiSpec(String title, String version, String specVersion, List<String> operations,
                          String module, List<String> evidence) implements Evidenced {
    }

    public enum InfraTool { TERRAFORM, CDK, CLOUDFORMATION }

    public record InfraResource(InfraTool tool, String type, String name, List<String> evidence) implements Evidenced {
    }

    public record PackageNode(String name, String module, int files) {
    }

    public record ImportEdge(String from, String to, int weight, List<String> evidence) implements Evidenced {
    }

    /**
     * Package and module dependencies. {@code packageEdges}/{@code moduleEdges} are internal (packages
     * declared in this repo); {@code externalImports} are imports of third-party packages (JDK excluded),
     * used by drift rules such as "domain must not depend on frameworks".
     */
    public record ImportGraph(List<PackageNode> packages, List<ImportEdge> packageEdges, List<ImportEdge> moduleEdges,
                              List<ImportEdge> externalImports) {
        public ImportGraph {
            packages = packages == null ? List.of() : List.copyOf(packages);
            packageEdges = packageEdges == null ? List.of() : List.copyOf(packageEdges);
            moduleEdges = moduleEdges == null ? List.of() : List.copyOf(moduleEdges);
            externalImports = externalImports == null ? List.of() : List.copyOf(externalImports); // absent in old snapshots
        }

        public ImportGraph(List<PackageNode> packages, List<ImportEdge> packageEdges, List<ImportEdge> moduleEdges) {
            this(packages, packageEdges, moduleEdges, List.of());
        }
    }
}
