package io.archlens.adapter.out.cache;

import io.archlens.application.port.out.RateLimiterPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.time.Duration;
import java.util.List;

/** Fixed-window counter in Redis (atomic INCR + EXPIRE via Lua). Fails open if Redis is unavailable. */
public class RedisRateLimiter implements RateLimiterPort {

    private static final Logger log = LoggerFactory.getLogger(RedisRateLimiter.class);
    private static final DefaultRedisScript<Long> INCR_WITH_TTL = new DefaultRedisScript<>("""
            local n = redis.call('INCR', KEYS[1])
            if n == 1 then redis.call('PEXPIRE', KEYS[1], ARGV[1]) end
            return n
            """, Long.class);

    private final StringRedisTemplate redis;

    public RedisRateLimiter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public long hit(String key, Duration window) {
        try {
            Long n = redis.execute(INCR_WITH_TTL, List.of(key), String.valueOf(window.toMillis()));
            return n == null ? 0 : n;
        } catch (RuntimeException e) {
            log.warn("Rate limiter unavailable, allowing request: {}", e.getClass().getSimpleName());
            return 0;
        }
    }
}
