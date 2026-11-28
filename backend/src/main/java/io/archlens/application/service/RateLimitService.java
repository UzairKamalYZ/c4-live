package io.archlens.application.service;

import io.archlens.application.port.in.RateLimitUseCase;
import io.archlens.application.port.out.RateLimiterPort;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;

/** Per-client limit on starting analyses (each may trigger an LLM call). */
public class RateLimitService implements RateLimitUseCase {

    static final Duration WINDOW = Duration.ofMinutes(1);

    private final RateLimiterPort limiter;
    private final int perMinute;
    private final Clock clock;

    public RateLimitService(RateLimiterPort limiter, int perMinute, Clock clock) {
        this.limiter = Objects.requireNonNull(limiter);
        this.perMinute = perMinute;
        this.clock = Objects.requireNonNull(clock);
    }

    @Override
    public Decision tryStartAnalysis(String client) {
        if (perMinute <= 0) return new Decision(true, 0, 0); // disabled
        long window = clock.millis() / WINDOW.toMillis();
        long hits = limiter.hit("archlens:rl:analyses:" + client + ":" + window, WINDOW);
        long retryAfter = WINDOW.toSeconds() - (clock.millis() / 1000) % WINDOW.toSeconds();
        return new Decision(hits <= perMinute, perMinute, hits <= perMinute ? 0 : retryAfter);
    }
}
