package io.archlens.application.port.out;

import java.time.Duration;

/** Fixed-window counter (e.g. Redis). Implementations should fail open if the store is down. */
public interface RateLimiterPort {

    /** @return how many hits {@code key} has in the current window, including this one */
    long hit(String key, Duration window);
}
