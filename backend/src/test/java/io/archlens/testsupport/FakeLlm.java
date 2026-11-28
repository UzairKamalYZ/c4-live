package io.archlens.testsupport;

import io.archlens.application.port.out.LlmPort;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Supplier;

/** Scripted LlmPort: returns queued answers in order (the last one repeats) and records requests. */
public final class FakeLlm implements LlmPort {

    private final Deque<Supplier<LlmCompletion>> script = new ArrayDeque<>();
    private final List<LlmRequest> requests = new ArrayList<>();
    private Supplier<LlmCompletion> last;

    public static String resource(String name) {
        try (InputStream in = FakeLlm.class.getResourceAsStream("/llm-responses/" + name)) {
            if (in == null) throw new IllegalArgumentException("missing llm-responses/" + name);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static String shopDraft() {
        return resource("shop-draft.json");
    }

    public FakeLlm thenAnswer(String text) {
        script.add(() -> new LlmCompletion(text, "fake-model", 1000, 500));
        return this;
    }

    public FakeLlm thenFail(LlmException e) {
        script.add(() -> {
            throw e;
        });
        return this;
    }

    public List<LlmRequest> requests() {
        return List.copyOf(requests);
    }

    @Override
    public String provider() {
        return "fake";
    }

    @Override
    public synchronized LlmCompletion complete(LlmRequest request) {
        requests.add(request);
        Supplier<LlmCompletion> next = script.isEmpty() ? last : script.poll();
        if (next == null) throw new IllegalStateException("FakeLlm has no scripted answer");
        last = next;
        return next.get();
    }
}
