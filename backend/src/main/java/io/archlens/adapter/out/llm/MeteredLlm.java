package io.archlens.adapter.out.llm;

import io.archlens.application.port.out.LlmPort;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

/** Decorator adding Micrometer metrics to any provider: latency, outcome and token counts. */
public class MeteredLlm implements LlmPort {

    private final LlmPort delegate;
    private final MeterRegistry registry;

    public MeteredLlm(LlmPort delegate, MeterRegistry registry) {
        this.delegate = delegate;
        this.registry = registry;
    }

    @Override
    public String provider() {
        return delegate.provider();
    }

    @Override
    public LlmCompletion complete(LlmRequest request) {
        var sample = Timer.start(registry);
        String outcome = "error";
        try {
            var completion = delegate.complete(request);
            outcome = "success";
            if (completion.inputTokens() >= 0) {
                registry.counter("archlens.llm.tokens", "provider", provider(), "direction", "input")
                        .increment(completion.inputTokens());
            }
            if (completion.outputTokens() >= 0) {
                registry.counter("archlens.llm.tokens", "provider", provider(), "direction", "output")
                        .increment(completion.outputTokens());
            }
            return completion;
        } finally {
            sample.stop(registry.timer("archlens.llm.requests", "provider", provider(), "outcome", outcome));
        }
    }
}
