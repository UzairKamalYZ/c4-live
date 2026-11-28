package io.archlens.testsupport;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.archlens.domain.source.TreeEntry;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Minimal stand-in for api.github.com serving one repository from a local directory.
 * Supports repo metadata, commits, recursive/non-recursive trees (optionally truncated)
 * and raw contents — exactly the endpoints the GitHub adapter uses.
 */
public final class FakeGitHubServer implements AutoCloseable {

    private final HttpServer server;
    private final ObjectMapper json = new ObjectMapper();
    private final String owner;
    private final String repo;
    private final Path root;
    private final List<TreeEntry> tree;
    private final ConcurrentLinkedQueue<String> requests = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<String> authHeaders = new ConcurrentLinkedQueue<>();

    private volatile boolean truncateRecursiveTree;
    private volatile int forcedStatus;
    private volatile String requiredToken;

    public FakeGitHubServer(String owner, String repo, String sampleRepo) throws IOException {
        this.owner = owner;
        this.repo = repo;
        this.root = SampleRepos.dir(sampleRepo);
        this.tree = SampleRepos.tree(sampleRepo);
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    public URI baseUri() {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort());
    }

    public FakeGitHubServer truncateRecursiveTree() {
        this.truncateRecursiveTree = true;
        return this;
    }

    /** Every request answers with this status (0 = normal behaviour). */
    public FakeGitHubServer failWith(int status) {
        this.forcedStatus = status;
        return this;
    }

    /** Requests without "Bearer {token}" get 404, like GitHub does for private repos. */
    public FakeGitHubServer requireToken(String token) {
        this.requiredToken = token;
        return this;
    }

    public List<String> requests() {
        return List.copyOf(requests);
    }

    public List<String> authorizationHeaders() {
        return List.copyOf(authHeaders);
    }

    private void handle(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getRawPath();
        String query = ex.getRequestURI().getRawQuery();
        requests.add(path + (query == null ? "" : "?" + query));
        String auth = ex.getRequestHeaders().getFirst("Authorization");
        authHeaders.add(auth == null ? "" : auth);

        if (forcedStatus == 403 || forcedStatus == 429) {
            ex.getResponseHeaders().add("x-ratelimit-remaining", "0");
            ex.getResponseHeaders().add("x-ratelimit-reset", "1767225600");
        }
        if (forcedStatus != 0) {
            send(ex, forcedStatus, "{\"message\":\"forced\"}");
            return;
        }
        if (requiredToken != null && !("Bearer " + requiredToken).equals(auth)) {
            send(ex, 404, "{\"message\":\"Not Found\"}");
            return;
        }

        String base = "/repos/" + owner + "/" + repo;
        if (path.equals(base)) {
            send(ex, 200, "{\"default_branch\":\"main\",\"private\":false}");
        } else if (path.equals(base + "/commits/main")) {
            send(ex, 200, "{\"sha\":\"" + SampleRepos.SHA + "\"}");
        } else if (path.startsWith(base + "/git/trees/")) {
            String sha = path.substring((base + "/git/trees/").length());
            boolean recursive = query != null && query.contains("recursive=1");
            send(ex, 200, json.writeValueAsString(treeResponse(sha, recursive)));
        } else if (path.startsWith(base + "/contents/")) {
            String file = URLDecoder.decode(path.substring((base + "/contents/").length()), StandardCharsets.UTF_8);
            Path target = root.resolve(file).normalize();
            if (!target.startsWith(root) || !Files.isRegularFile(target)) {
                send(ex, 404, "{\"message\":\"Not Found\"}");
            } else {
                sendBytes(ex, 200, Files.readAllBytes(target));
            }
        } else {
            send(ex, 404, "{\"message\":\"Not Found\"}");
        }
    }

    private Map<String, Object> treeResponse(String sha, boolean recursive) {
        if (recursive) {
            var entries = new ArrayList<Map<String, Object>>();
            var limit = truncateRecursiveTree ? Math.min(3, tree.size()) : tree.size();
            for (int i = 0; i < limit; i++) entries.add(blob(tree.get(i).path(), tree.get(i)));
            return Map.of("sha", sha, "tree", entries, "truncated", truncateRecursiveTree);
        }
        // Non-recursive: sha is either the commit (root) or "dir:<base64 path>"
        String dir = sha.startsWith("dir-")
                ? new String(Base64.getUrlDecoder().decode(sha.substring(4)), StandardCharsets.UTF_8) : "";
        String prefix = dir.isEmpty() ? "" : dir + "/";
        var entries = new ArrayList<Map<String, Object>>();
        Set<String> subdirs = new LinkedHashSet<>();
        for (TreeEntry e : tree) {
            if (!e.path().startsWith(prefix)) continue;
            String rest = e.path().substring(prefix.length());
            int slash = rest.indexOf('/');
            if (slash < 0) entries.add(blob(rest, e));
            else subdirs.add(rest.substring(0, slash));
        }
        for (String sub : subdirs) {
            String full = prefix + sub;
            entries.add(Map.of("path", sub, "type", "tree",
                    "sha", "dir-" + Base64.getUrlEncoder().withoutPadding().encodeToString(full.getBytes(StandardCharsets.UTF_8))));
        }
        return Map.of("sha", sha, "tree", entries, "truncated", false);
    }

    private static Map<String, Object> blob(String path, TreeEntry e) {
        var m = new LinkedHashMap<String, Object>();
        m.put("path", path);
        m.put("type", "blob");
        m.put("size", e.size());
        m.put("sha", "blob");
        return m;
    }

    private static void send(HttpExchange ex, int status, String body) throws IOException {
        ex.getResponseHeaders().add("Content-Type", "application/json");
        sendBytes(ex, status, body.getBytes(StandardCharsets.UTF_8));
    }

    private static void sendBytes(HttpExchange ex, int status, byte[] body) throws IOException {
        ex.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        try (var out = ex.getResponseBody()) {
            out.write(body);
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
