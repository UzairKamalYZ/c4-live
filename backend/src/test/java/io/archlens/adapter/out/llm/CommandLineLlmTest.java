package io.archlens.adapter.out.llm;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.archlens.application.port.out.LlmPort.LlmException;
import io.archlens.application.port.out.LlmPort.LlmRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Uses small shell scripts as stand-ins for real CLIs. */
@DisabledOnOs(OS.WINDOWS)
class CommandLineLlmTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final LlmRequest REQUEST = new LlmRequest("SYSTEM PROMPT", "USER PROMPT", "{}", 4000);

    @TempDir
    Path dir;

    private Path script(String name, String body) throws IOException {
        Path p = dir.resolve(name);
        Files.writeString(p, "#!/bin/sh\n" + body + "\n");
        Files.setPosixFilePermissions(p, PosixFilePermissions.fromString("rwx------"));
        return p;
    }

    @Test
    void claudePresetSendsPromptOnStdinAndParsesJsonEnvelope() throws IOException {
        // echoes its argv and stdin back inside a Claude-style JSON envelope
        Path fake = script("claude", """
                args="$*"
                input=$(cat)
                printf '{"type":"result","is_error":false,"result":"ARGS[%s] IN[%s]","usage":{"input_tokens":10,"cache_read_input_tokens":90,"cache_creation_input_tokens":0,"output_tokens":42},"modelUsage":{"claude-opus-5-5":{}}}' "$args" "$input"
                """);
        var llm = ClaudeCli.create(fake.toString(), List.of("--verbose"), "opus", Duration.ofSeconds(10), JSON);

        var completion = llm.complete(REQUEST);

        assertThat(completion.text())
                .contains("-p --output-format json --tools  --strict-mcp-config --disable-slash-commands --no-session-persistence")
                .contains("--system-prompt SYSTEM PROMPT --model opus --verbose")
                .contains("IN[USER PROMPT]")
                .doesNotContain("ARGS[USER PROMPT"); // prompt goes via stdin, not argv
        assertThat(completion.inputTokens()).isEqualTo(100);
        assertThat(completion.outputTokens()).isEqualTo(42);
        assertThat(completion.model()).isEqualTo("claude-opus-5-5");
        assertThat(llm.provider()).isEqualTo("claude-cli");
    }

    @Test
    void omitsModelFlagWhenNoModelConfigured() {
        var llm = ClaudeCli.create("claude", List.of(), "", Duration.ofSeconds(1), JSON);

        assertThat(llm.render(REQUEST, "p", null)).doesNotContain("--model", "{model}").contains("--system-prompt");
    }

    @Test
    void claudeErrorEnvelopeBecomesLlmException() throws IOException {
        Path fake = script("claude", """
                cat > /dev/null
                echo '{"type":"result","is_error":true,"result":"Invalid API key · Please run /login"}'
                exit 1
                """);
        var llm = ClaudeCli.create(fake.toString(), List.of(), null, Duration.ofSeconds(10), JSON);

        assertThatThrownBy(() -> llm.complete(REQUEST))
                .isInstanceOfSatisfying(LlmException.class, e -> {
                    assertThat(e.getMessage()).contains("Please run /login");
                    assertThat(e.retryable()).isFalse();
                });
    }

    @Test
    void genericTextCliWithPromptArgumentAndSystemPrepended() throws IOException {
        Path fake = script("kiro", "printf '%s' \"$2\"");
        var llm = new CommandLineLlm("kiro", List.of(fake.toString(), "--no-interactive", "{prompt}"), null,
                CommandLineLlm.OutputFormat.TEXT, Duration.ofSeconds(10), JSON);

        var completion = llm.complete(REQUEST);

        assertThat(completion.text()).isEqualTo("SYSTEM PROMPT\n\nUSER PROMPT");
        assertThat(completion.inputTokens()).isEqualTo(-1);
        assertThat(completion.model()).isEqualTo("kiro");
    }

    @Test
    void promptFilePlaceholder() throws IOException {
        Path fake = script("tool", "cat \"$1\"");
        var llm = new CommandLineLlm("tool", List.of(fake.toString(), "{prompt_file}"), null,
                CommandLineLlm.OutputFormat.TEXT, Duration.ofSeconds(10), JSON);

        assertThat(llm.complete(REQUEST).text()).isEqualTo("SYSTEM PROMPT\n\nUSER PROMPT");
    }

    @Test
    void runsInEmptyTemporaryWorkingDirectory() throws IOException {
        Path fake = script("tool", "cat > /dev/null; pwd; ls -A | wc -l");
        var llm = new CommandLineLlm("tool", List.of(fake.toString()), null, CommandLineLlm.OutputFormat.TEXT,
                Duration.ofSeconds(10), JSON);

        String[] out = llm.complete(REQUEST).text().split("\n");

        assertThat(out[0]).contains("archlens-llm-");
        assertThat(out[1].strip()).isEqualTo("0");
        assertThat(Path.of(out[0])).doesNotExist(); // cleaned up afterwards
    }

    @Test
    void nonZeroExitIncludesStderrTail() throws IOException {
        Path fake = script("tool", "cat > /dev/null; echo 'model not found' >&2; exit 3");
        var llm = new CommandLineLlm("tool", List.of(fake.toString()), null, CommandLineLlm.OutputFormat.TEXT,
                Duration.ofSeconds(10), JSON);

        assertThatThrownBy(() -> llm.complete(REQUEST)).hasMessage("tool exited with code 3: model not found");
    }

    @Test
    void timeoutKillsProcessAndIsRetryable() throws IOException {
        Path fake = script("slow", "sleep 30");
        var llm = new CommandLineLlm("slow", List.of(fake.toString()), null, CommandLineLlm.OutputFormat.TEXT,
                Duration.ofMillis(500), JSON);

        assertThatThrownBy(() -> llm.complete(REQUEST))
                .isInstanceOfSatisfying(LlmException.class, e -> assertThat(e.retryable()).isTrue())
                .hasMessageContaining("did not answer");
    }

    @Test
    void missingExecutableIsActionable() {
        var llm = new CommandLineLlm("x", List.of("/nonexistent/claude-xyz"), null, CommandLineLlm.OutputFormat.TEXT,
                Duration.ofSeconds(5), JSON);

        assertThatThrownBy(() -> llm.complete(REQUEST)).hasMessageContaining("Is it installed and on PATH?");
    }

    @Test
    void emptyTemplateIsRejectedAtStartup() {
        assertThatThrownBy(() -> new CommandLineLlm("command", List.of(), null, CommandLineLlm.OutputFormat.TEXT,
                Duration.ofSeconds(5), JSON)).hasMessageContaining("empty");
    }
}
