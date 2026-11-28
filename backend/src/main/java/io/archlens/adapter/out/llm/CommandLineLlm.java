package io.archlens.adapter.out.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.archlens.application.port.out.LlmPort;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Runs any command-line LLM as a subprocess. The command is a template; placeholders:
 * <ul>
 *   <li>{@code {system}} – system prompt (if absent, it is prepended to the user prompt)</li>
 *   <li>{@code {model}} – configured model (arguments equal to "{model}" are dropped together
 *       with the preceding flag when no model is configured)</li>
 *   <li>{@code {prompt}} – user prompt as an argument; {@code {prompt_file}} – path to a temp file
 *       holding it. With neither, the prompt is written to stdin.</li>
 * </ul>
 * The process runs in an empty temporary working directory so no project files or local
 * agent configuration are picked up.
 */
public class CommandLineLlm implements LlmPort {

    public enum OutputFormat {
        /** stdout is the answer. */
        TEXT,
        /** Claude Code {@code --output-format json} envelope: result, is_error, usage, modelUsage. */
        CLAUDE_JSON
    }

    private static final int MAX_OUTPUT_BYTES = 8 * 1024 * 1024;
    private static final int STDERR_TAIL = 600;

    private final String provider;
    private final List<String> template;
    private final String model;
    private final OutputFormat format;
    private final Duration timeout;
    private final ObjectMapper json;

    public CommandLineLlm(String provider, List<String> template, String model, OutputFormat format, Duration timeout,
                          ObjectMapper json) {
        if (template == null || template.isEmpty() || template.getFirst().isBlank()) {
            throw new IllegalArgumentException("Command template for LLM provider '" + provider + "' is empty");
        }
        this.provider = provider;
        this.template = List.copyOf(template);
        this.model = model == null || model.isBlank() ? null : model;
        this.format = format;
        this.timeout = timeout;
        this.json = json;
    }

    @Override
    public String provider() {
        return provider;
    }

    @Override
    public LlmCompletion complete(LlmRequest request) {
        Path workDir = null;
        try {
            workDir = Files.createTempDirectory("archlens-llm-");
            boolean systemInTemplate = template.stream().anyMatch(a -> a.contains("{system}"));
            String userPrompt = systemInTemplate ? request.prompt() : request.system() + "\n\n" + request.prompt();
            Path promptFile = null;
            if (template.stream().anyMatch(a -> a.contains("{prompt_file}"))) {
                promptFile = workDir.resolve("prompt.txt");
                Files.writeString(promptFile, userPrompt);
            }
            boolean promptAsArg = template.stream().anyMatch(a -> a.contains("{prompt}") || a.contains("{prompt_file}"));
            var args = render(request, userPrompt, promptFile);
            String stdout = run(args, workDir, promptAsArg ? null : userPrompt);
            return format == OutputFormat.CLAUDE_JSON ? parseClaudeJson(stdout) : new LlmCompletion(stdout.strip(),
                    model != null ? model : provider, -1, -1);
        } catch (IOException e) {
            throw new LlmException("Could not run '" + template.getFirst() + "': " + e.getMessage()
                    + ". Is it installed and on PATH?", false, e);
        } finally {
            deleteQuietly(workDir);
        }
    }

    List<String> render(LlmRequest request, String userPrompt, Path promptFile) {
        var out = new ArrayList<String>();
        for (int i = 0; i < template.size(); i++) {
            String arg = template.get(i);
            if (arg.equals("{model}") && model == null) {
                if (!out.isEmpty() && out.getLast().startsWith("-")) out.removeLast();
                continue;
            }
            out.add(arg
                    .replace("{system}", request.system())
                    .replace("{model}", model == null ? "" : model)
                    .replace("{max_tokens}", String.valueOf(request.maxOutputTokens()))
                    .replace("{prompt_file}", promptFile == null ? "" : promptFile.toString())
                    .replace("{prompt}", userPrompt));
        }
        return out;
    }

    private String run(List<String> args, Path workDir, String stdin) throws IOException {
        var process = new ProcessBuilder(args).directory(workDir.toFile()).start();
        try (var io = Executors.newVirtualThreadPerTaskExecutor()) {
            CompletableFuture<byte[]> out = CompletableFuture.supplyAsync(() -> read(process.getInputStream()), io);
            CompletableFuture<byte[]> err = CompletableFuture.supplyAsync(() -> read(process.getErrorStream()), io);
            try (OutputStream in = process.getOutputStream()) {
                if (stdin != null) in.write(stdin.getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                // process exited before reading stdin; its exit code / stderr tells the story
            }
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                throw new LlmException(provider + " did not answer within " + timeout.toSeconds() + "s", true);
            }
            String stdout = new String(out.get(), StandardCharsets.UTF_8);
            if (process.exitValue() != 0) {
                String stderr = new String(err.get(), StandardCharsets.UTF_8).strip();
                String detail = !stderr.isEmpty() ? stderr : stdout.strip();
                if (format == OutputFormat.CLAUDE_JSON && stdout.strip().startsWith("{")) {
                    parseClaudeJson(stdout); // throws a precise LlmException if is_error
                }
                throw new LlmException(provider + " exited with code " + process.exitValue() + ": " + tail(detail), false);
            }
            return stdout;
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new LlmException("Interrupted while waiting for " + provider, false);
        } catch (ExecutionException e) {
            throw new LlmException("Failed reading output of " + provider, false, e);
        }
    }

    LlmCompletion parseClaudeJson(String stdout) {
        JsonNode root;
        try {
            root = json.readTree(stdout);
        } catch (IOException e) {
            throw new LlmException(provider + " returned non-JSON output: " + tail(stdout), false);
        }
        String result = root.path("result").asText("");
        if (root.path("is_error").asBoolean(false)) {
            boolean transient_ = result.toLowerCase().matches(".*(rate limit|overloaded|timeout|529|429).*");
            throw new LlmException(provider + " reported an error: " + tail(result.isEmpty() ? root.path("subtype").asText() : result),
                    transient_);
        }
        JsonNode usage = root.path("usage");
        int in = usage.isMissingNode() ? -1 : usage.path("input_tokens").asInt(0)
                + usage.path("cache_creation_input_tokens").asInt(0) + usage.path("cache_read_input_tokens").asInt(0);
        int outTokens = usage.isMissingNode() ? -1 : usage.path("output_tokens").asInt(0);
        String reportedModel = model;
        Iterator<String> models = root.path("modelUsage").fieldNames();
        if (models.hasNext()) reportedModel = models.next();
        return new LlmCompletion(result, reportedModel != null ? reportedModel : provider, in, outTokens);
    }

    private static byte[] read(InputStream in) {
        try (in) {
            byte[] data = in.readNBytes(MAX_OUTPUT_BYTES);
            in.transferTo(OutputStream.nullOutputStream()); // drain so the process can exit
            return data;
        } catch (IOException e) {
            return new byte[0];
        }
    }

    private static String tail(String s) {
        String t = s.strip();
        return t.length() <= STDERR_TAIL ? t : "…" + t.substring(t.length() - STDERR_TAIL);
    }

    private static void deleteQuietly(Path dir) {
        if (dir == null) return;
        try (var files = Files.walk(dir)) {
            files.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException ignored) {
            // temp dir; the OS cleans up eventually
        }
    }
}
