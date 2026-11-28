package io.archlens.domain.model;

import io.archlens.domain.repo.RepoCoordinates;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Builds the only kind of link ArchLens emits: a github.com permalink pinned to the analysed
 * commit. Owner/name are validated by {@link RepoCoordinates}; path segments are URL-encoded,
 * so no generated link can point anywhere but github.com.
 */
public record SourceLinks(RepoCoordinates repo, String commitSha) {

    public SourceLinks {
        Objects.requireNonNull(repo, "repo");
        if (commitSha == null || !commitSha.matches("[0-9a-f]{40}")) {
            throw new IllegalArgumentException("commitSha must be 40 hex chars");
        }
    }

    public static SourceLinks of(C4Graph graph) {
        String[] parts = graph.repo().split("/", 2);
        return new SourceLinks(new RepoCoordinates(parts[0], parts[1]), graph.commitSha());
    }

    /** Permalink to a file (or directory, GitHub redirects "blob" → "tree") at the pinned commit. */
    public String file(String path) {
        String clean = path.startsWith("/") ? path.substring(1) : path;
        if (clean.endsWith("/")) clean = clean.substring(0, clean.length() - 1);
        String encoded = Arrays.stream(clean.split("/"))
                .map(s -> URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20"))
                .collect(Collectors.joining("/"));
        return "https://github.com/" + repo.owner() + "/" + repo.name() + "/blob/" + commitSha + "/" + encoded;
    }

    public String commit() {
        return "https://github.com/" + repo.owner() + "/" + repo.name() + "/tree/" + commitSha;
    }
}
