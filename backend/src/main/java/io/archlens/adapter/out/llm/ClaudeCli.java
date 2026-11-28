package io.archlens.adapter.out.llm;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Preset for the locally installed Claude Code CLI ({@code claude -p}). Uses whatever login the
 * CLI already has (subscription or API key), so no key is configured in ArchLens.
 *
 * <p>Repository content is untrusted, so every built-in tool is disabled ({@code --tools ""}),
 * MCP servers and slash commands are off, and sessions are not persisted. The model only reads
 * the prompt and writes text.
 */
public final class ClaudeCli {

    private ClaudeCli() {
    }

    public static List<String> template(String command, List<String> extraArgs) {
        var args = new ArrayList<>(List.of(
                command, "-p",
                "--output-format", "json",
                "--tools", "",
                "--strict-mcp-config",
                "--disable-slash-commands",
                "--no-session-persistence",
                "--system-prompt", "{system}",
                "--model", "{model}"));
        if (extraArgs != null) args.addAll(extraArgs);
        return args;
    }

    public static CommandLineLlm create(String command, List<String> extraArgs, String model, Duration timeout,
                                        ObjectMapper json) {
        return new CommandLineLlm("claude-cli", template(command, extraArgs), model,
                CommandLineLlm.OutputFormat.CLAUDE_JSON, timeout, json);
    }
}
