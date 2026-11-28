package io.archlens.domain.source;

import io.archlens.domain.repo.RepoCoordinates;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Immutable result of ingest: the repository tree at one commit plus the contents of the
 * files that were selected for analysis.
 */
public record SourceSnapshot(
        RepoCoordinates repo,
        String defaultBranch,
        String commitSha,
        List<TreeEntry> tree,
        boolean treeTruncated,
        Map<String, String> files,
        List<String> skippedFiles) {

    public SourceSnapshot {
        Objects.requireNonNull(repo, "repo");
        Objects.requireNonNull(defaultBranch, "defaultBranch");
        Objects.requireNonNull(commitSha, "commitSha");
        tree = List.copyOf(tree);
        files = Collections.unmodifiableMap(new LinkedHashMap<>(files));
        skippedFiles = List.copyOf(skippedFiles);
        Set<String> treePaths = tree.stream().map(TreeEntry::path).collect(Collectors.toSet());
        for (String path : files.keySet()) {
            if (!treePaths.contains(path)) {
                throw new IllegalArgumentException("Fetched file not in tree: " + path);
            }
        }
    }

    public Optional<String> content(String path) {
        return Optional.ofNullable(files.get(path));
    }

    public boolean exists(String path) {
        return paths().contains(path);
    }

    /** All paths in the tree (sorted), whether or not their content was fetched. */
    public Set<String> paths() {
        return tree.stream().map(TreeEntry::path).collect(Collectors.toCollection(TreeSet::new));
    }

    /** Fetched files whose name matches exactly, in path order. */
    public List<Map.Entry<String, String>> filesNamed(String fileName) {
        return files.entrySet().stream()
                .filter(e -> e.getKey().equals(fileName) || e.getKey().endsWith("/" + fileName))
                .sorted(Map.Entry.comparingByKey())
                .toList();
    }
}
