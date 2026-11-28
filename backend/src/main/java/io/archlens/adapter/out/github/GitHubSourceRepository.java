package io.archlens.adapter.out.github;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.archlens.application.port.out.SourceRepositoryPort;
import io.archlens.domain.repo.AccessToken;
import io.archlens.domain.repo.RepoCoordinates;
import io.archlens.domain.source.FileSelector;
import io.archlens.domain.source.HeadCommit;
import io.archlens.domain.source.IngestLimits;
import io.archlens.domain.source.SourceSnapshot;
import io.archlens.domain.source.TreeEntry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.stream.Collectors;

/**
 * Ingest via the GitHub REST API: repo metadata → head commit of the default branch →
 * recursive tree (with non-recursive fallback when GitHub truncates it) → contents of the
 * files chosen by {@link FileSelector}.
 */
public class GitHubSourceRepository implements SourceRepositoryPort {

    private static final Logger log = LoggerFactory.getLogger(GitHubSourceRepository.class);

    private final HttpClient http;
    private final ObjectMapper json;
    private final String apiBase;
    private final AccessToken fallbackToken;
    private final int concurrency;
    private final Duration requestTimeout;

    public GitHubSourceRepository(HttpClient http, ObjectMapper json, URI apiBase, AccessToken fallbackToken,
                                  int concurrency, Duration requestTimeout) {
        this.http = http;
        this.json = json;
        this.apiBase = apiBase.toString().replaceAll("/+$", "");
        this.fallbackToken = fallbackToken == null ? AccessToken.none() : fallbackToken;
        this.concurrency = Math.max(1, concurrency);
        this.requestTimeout = requestTimeout;
    }

    @Override
    public HeadCommit resolveHead(RepoCoordinates repo, AccessToken userToken) {
        var token = effective(userToken);
        String base = base(repo);
        String branch = text(getJson(base, token), "default_branch");
        String sha = text(getJson(base + "/commits/" + enc(branch), token), "sha");
        try {
            return new HeadCommit(branch, sha);
        } catch (IllegalArgumentException e) {
            throw new SourceAccessException(Failure.UNAVAILABLE, "GitHub returned an invalid commit SHA");
        }
    }

    @Override
    public SourceSnapshot fetch(RepoCoordinates repo, AccessToken userToken, IngestLimits limits, HeadCommit head) {
        var token = effective(userToken);
        String base = base(repo);
        String branch = head.defaultBranch();
        String sha = head.commitSha();
        var tree = loadTree(base, sha, token, limits);

        var selection = FileSelector.select(tree.entries(), limits);
        var skipped = new ArrayList<>(selection.skipped());
        var files = fetchContents(base, sha, selection.selected(), token, skipped);

        log.info("Ingested {} at {}: {} tree entries, {} files fetched, {} skipped, truncated={}",
                repo, sha, tree.entries().size(), files.size(), skipped.size(), tree.truncated());
        return new SourceSnapshot(repo, branch, sha, tree.entries(), tree.truncated(), files, skipped);
    }

    private AccessToken effective(AccessToken userToken) {
        return userToken != null && userToken.isPresent() ? userToken : fallbackToken;
    }

    private static String base(RepoCoordinates repo) {
        return "/repos/" + enc(repo.owner()) + "/" + enc(repo.name());
    }

    private record Tree(List<TreeEntry> entries, boolean truncated) {
    }

    private Tree loadTree(String base, String sha, AccessToken token, IngestLimits limits) {
        JsonNode recursive = getJson(base + "/git/trees/" + sha + "?recursive=1", token);
        if (!recursive.path("truncated").asBoolean(false)) {
            var entries = new ArrayList<TreeEntry>();
            for (JsonNode node : recursive.path("tree")) {
                if ("blob".equals(node.path("type").asText())) {
                    entries.add(new TreeEntry(node.path("path").asText(), node.path("size").asLong(0)));
                }
            }
            return new Tree(entries, false);
        }
        log.info("Recursive tree for {} truncated; walking directories (max {} requests)", base, limits.maxTreeRequests());
        return walkTree(base, sha, token, limits.maxTreeRequests());
    }

    /** Breadth-first walk with one request per directory; shallow paths are loaded first. */
    private Tree walkTree(String base, String rootSha, AccessToken token, int budget) {
        record Pending(String sha, String prefix) {
        }
        var entries = new ArrayList<TreeEntry>();
        var queue = new ArrayDeque<Pending>();
        queue.add(new Pending(rootSha, ""));
        int requests = 0;
        while (!queue.isEmpty()) {
            if (requests > budget) {
                return new Tree(entries, true);
            }
            var next = queue.poll();
            requests++;
            for (JsonNode node : getJson(base + "/git/trees/" + next.sha(), token).path("tree")) {
                String path = next.prefix() + node.path("path").asText();
                switch (node.path("type").asText()) {
                    case "blob" -> entries.add(new TreeEntry(path, node.path("size").asLong(0)));
                    case "tree" -> {
                        if (!FileSelector.isExcluded(path)) queue.add(new Pending(node.path("sha").asText(), path + "/"));
                    }
                    default -> { /* submodules ("commit") are ignored */ }
                }
            }
        }
        return new Tree(entries, false);
    }

    private Map<String, String> fetchContents(String base, String sha, List<String> paths, AccessToken token,
                                              List<String> skipped) {
        var permits = new Semaphore(concurrency);
        var futures = new LinkedHashMap<String, Future<Optional<String>>>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (String path : paths) {
                futures.put(path, executor.submit(() -> {
                    permits.acquire();
                    try {
                        return fetchFile(base, sha, path, token);
                    } finally {
                        permits.release();
                    }
                }));
            }
            var files = new LinkedHashMap<String, String>();
            for (var entry : futures.entrySet()) {
                Optional<String> content = await(entry.getValue());
                if (content.isPresent()) {
                    files.put(entry.getKey(), content.get());
                } else {
                    skipped.add(entry.getKey());
                }
            }
            return files;
        }
    }

    private Optional<String> fetchFile(String base, String sha, String path, AccessToken token) {
        String encodedPath = List.of(path.split("/")).stream().map(GitHubSourceRepository::enc)
                .collect(Collectors.joining("/"));
        var response = send(base + "/contents/" + encodedPath + "?ref=" + sha, "application/vnd.github.raw+json", token);
        if (response.statusCode() != 200) {
            log.debug("Skipping {}: HTTP {}", path, response.statusCode());
            return Optional.empty();
        }
        byte[] body = response.body();
        for (byte b : body) {
            if (b == 0) return Optional.empty(); // binary
        }
        return Optional.of(new String(body, StandardCharsets.UTF_8));
    }

    private JsonNode getJson(String path, AccessToken token) {
        var response = send(path, "application/vnd.github+json", token);
        if (response.statusCode() != 200) {
            throw failure(response);
        }
        try {
            return json.readTree(response.body());
        } catch (IOException e) {
            throw new SourceAccessException(Failure.UNAVAILABLE, "GitHub returned an unreadable response");
        }
    }

    private HttpResponse<byte[]> send(String path, String accept, AccessToken token) {
        var request = HttpRequest.newBuilder(URI.create(apiBase + path))
                .timeout(requestTimeout)
                .header("Accept", accept)
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "ArchLens");
        token.reveal().ifPresent(t -> request.header("Authorization", "Bearer " + t));
        try {
            return http.send(request.GET().build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (IOException e) {
            throw new SourceAccessException(Failure.UNAVAILABLE, "GitHub is unreachable: " + e.getClass().getSimpleName());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SourceAccessException(Failure.UNAVAILABLE, "Interrupted while calling GitHub");
        }
    }

    private SourceAccessException failure(HttpResponse<?> response) {
        int status = response.statusCode();
        var headers = response.headers();
        boolean exhausted = headers.firstValue("x-ratelimit-remaining").map("0"::equals).orElse(false);
        if (status == 429 || (status == 403 && exhausted)) {
            String reset = headers.firstValue("x-ratelimit-reset")
                    .map(s -> Instant.ofEpochSecond(Long.parseLong(s)).toString()).orElse("later");
            return new SourceAccessException(Failure.RATE_LIMITED,
                    "GitHub API rate limit exceeded; retry after " + reset + " or provide a token");
        }
        return switch (status) {
            case 404 -> new SourceAccessException(Failure.NOT_FOUND,
                    "Repository not found, or it is private and no valid token was provided");
            case 401 -> new SourceAccessException(Failure.UNAUTHORIZED, "GitHub rejected the provided token");
            case 403 -> new SourceAccessException(Failure.UNAUTHORIZED, "GitHub denied access to this repository");
            // GitHub answers 409 "Git Repository is empty" for repos without any commit
            case 409 -> new SourceAccessException(Failure.NOT_FOUND,
                    "Repository is empty: it has no commits yet. Push code to the default branch and analyse again");
            case 451 -> new SourceAccessException(Failure.UNAUTHORIZED, "GitHub blocks access to this repository (HTTP 451)");
            default -> new SourceAccessException(Failure.UNAVAILABLE, "GitHub returned HTTP " + status);
        };
    }

    private static <T> T await(Future<T> future) {
        try {
            return future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SourceAccessException(Failure.UNAVAILABLE, "Interrupted while fetching files");
        } catch (ExecutionException e) {
            if (e.getCause() instanceof SourceAccessException sae) throw sae;
            throw new SourceAccessException(Failure.UNAVAILABLE, "Failed to fetch file contents");
        }
    }

    private static String text(JsonNode node, String field) {
        var value = node.path(field);
        if (value.isMissingNode() || value.asText().isBlank()) {
            throw new SourceAccessException(Failure.UNAVAILABLE, "GitHub response missing '" + field + "'");
        }
        return value.asText();
    }

    private static String enc(String segment) {
        return URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
