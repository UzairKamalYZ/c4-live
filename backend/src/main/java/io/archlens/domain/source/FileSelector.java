package io.archlens.domain.source;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Decides which files ingest downloads. Deterministic: same tree + limits ⇒ same selection.
 * Higher-signal categories (build files, infra) are taken before source code, and shallower
 * paths before deeper ones, so the budget is spent where architecture is declared.
 */
public final class FileSelector {

    private static final Set<String> ALWAYS_EXCLUDED = Set.of(
            "node_modules", "vendor", ".git", ".idea", ".vscode", ".gradle", ".mvn", "__pycache__", ".next",
            ".terraform", "bower_components");
    private static final Set<String> BUILD_OUTPUT_DIRS = Set.of("target", "build", "dist", "out", "coverage");

    /** Root-level drift configuration, highest fetch priority. */
    public static final List<String> ARCHLENS_CONFIG_FILES = List.of("archlens.yml", "archlens.yaml", ".archlens.yml", ".archlens.yaml");

    private static final Set<String> BUILD_FILES = Set.of(
            "pom.xml", "build.gradle", "build.gradle.kts", "settings.gradle", "settings.gradle.kts",
            "package.json", "go.mod");

    private static final Pattern README = Pattern.compile("readme(\\.(md|rst|txt|adoc))?", Pattern.CASE_INSENSITIVE);
    private static final Pattern DOCKERFILE = Pattern.compile("(.+\\.)?dockerfile(\\..+)?|containerfile", Pattern.CASE_INSENSITIVE);
    private static final Pattern COMPOSE = Pattern.compile("(docker-)?compose([.-].+)?\\.ya?ml", Pattern.CASE_INSENSITIVE);
    private static final Pattern APP_CONFIG = Pattern.compile("(application|bootstrap)([-.][\\w-]+)?\\.(ya?ml|properties)", Pattern.CASE_INSENSITIVE);
    private static final Pattern API_SPEC = Pattern.compile(".*(openapi|swagger|api-?spec).*\\.(ya?ml|json)", Pattern.CASE_INSENSITIVE);
    private static final Pattern K8S_DIR = Pattern.compile("(^|.*/)(k8s|kubernetes|kube|manifests|deploy|deployment|deployments|helm|charts?)(/.*)?", Pattern.CASE_INSENSITIVE);
    private static final Pattern YAML = Pattern.compile(".*\\.ya?ml", Pattern.CASE_INSENSITIVE);
    private static final Pattern CDK_SOURCE = Pattern.compile("(^|.*/)(cdk|infra|infrastructure|lib|bin)/.*\\.(ts|java)$");

    private FileSelector() {
    }

    public record Selection(List<String> selected, List<String> skipped) {
    }

    public static Optional<FileCategory> categorize(TreeEntry entry, boolean hasCdkJson) {
        String path = entry.path();
        if (isExcluded(path)) {
            return Optional.empty();
        }
        String name = entry.fileName();
        String lower = name.toLowerCase(Locale.ROOT);
        if (ARCHLENS_CONFIG_FILES.contains(path)) return Optional.of(FileCategory.ARCHLENS_CONFIG);
        if (BUILD_FILES.contains(name)) return Optional.of(FileCategory.BUILD);
        if (README.matcher(name).matches() && entry.directory().isEmpty()) return Optional.of(FileCategory.README);
        if (DOCKERFILE.matcher(name).matches()) return Optional.of(FileCategory.CONTAINER);
        if (COMPOSE.matcher(name).matches()) return Optional.of(FileCategory.ORCHESTRATION);
        if (lower.equals("chart.yaml") || lower.equals("values.yaml") && path.contains("/")) {
            return Optional.of(FileCategory.ORCHESTRATION);
        }
        if (APP_CONFIG.matcher(name).matches() && !isTestPath(path)) return Optional.of(FileCategory.APP_CONFIG);
        if (API_SPEC.matcher(path).matches()) return Optional.of(FileCategory.API_SPEC); // name or directory
        if (YAML.matcher(name).matches() && K8S_DIR.matcher(entry.directory()).matches()) {
            return Optional.of(FileCategory.ORCHESTRATION);
        }
        if (lower.endsWith(".tf") || lower.equals("cdk.json")) return Optional.of(FileCategory.IAC);
        if (hasCdkJson && CDK_SOURCE.matcher(path).matches() && !isTestPath(path) && !lower.endsWith(".d.ts")) {
            return Optional.of(FileCategory.IAC);
        }
        if (lower.endsWith(".java") && !isTestPath(path)) return Optional.of(FileCategory.SOURCE);
        return Optional.empty();
    }

    public static Selection select(List<TreeEntry> tree, IngestLimits limits) {
        boolean hasCdkJson = tree.stream().anyMatch(e -> e.fileName().equals("cdk.json"));
        record Candidate(TreeEntry entry, FileCategory category) {
        }
        var candidates = new ArrayList<Candidate>();
        for (var entry : tree) {
            categorize(entry, hasCdkJson).ifPresent(c -> candidates.add(new Candidate(entry, c)));
        }
        candidates.sort(Comparator
                .comparing((Candidate c) -> c.category().ordinal())
                .thenComparingLong(c -> depth(c.entry().path()))
                .thenComparing(c -> c.entry().path()));

        var selected = new ArrayList<String>();
        var skipped = new ArrayList<String>();
        long total = 0;
        for (var c : candidates) {
            long size = c.entry().size();
            if (size > limits.maxFileBytes()
                    || selected.size() >= limits.maxFiles()
                    || total + size > limits.maxTotalBytes()) {
                skipped.add(c.entry().path());
                continue;
            }
            selected.add(c.entry().path());
            total += size;
        }
        return new Selection(List.copyOf(selected), List.copyOf(skipped));
    }

    /**
     * Vendored/generated directories are skipped. Build-output names ({@code out}, {@code build}, …)
     * are only skipped outside a {@code src/} tree, because inside it they are ordinary packages
     * (e.g. hexagonal {@code adapter/out}).
     */
    public static boolean isExcluded(String path) {
        boolean inSources = false;
        for (String segment : path.split("/")) {
            if (ALWAYS_EXCLUDED.contains(segment)) return true;
            if (!inSources && BUILD_OUTPUT_DIRS.contains(segment)) return true;
            if (segment.equals("src")) inSources = true;
        }
        return false;
    }

    static boolean isTestPath(String path) {
        return path.contains("src/test/") || path.contains("/test/") || path.startsWith("test/")
                || path.contains("/__tests__/") || path.endsWith("Test.java") || path.endsWith("IT.java");
    }

    private static long depth(String path) {
        return path.chars().filter(ch -> ch == '/').count();
    }
}
