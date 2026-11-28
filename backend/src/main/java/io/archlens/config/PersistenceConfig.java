package io.archlens.config;

import io.archlens.adapter.out.cache.RedisRateLimiter;
import io.archlens.adapter.out.compiler.MermaidC4Compiler;
import io.archlens.adapter.out.persistence.AesGcmTokenCipher;
import io.archlens.adapter.out.persistence.JdbcAnalysisRepository;
import io.archlens.adapter.out.persistence.JdbcTokenVault;
import io.archlens.adapter.out.persistence.JdbcSnapshotRepository;
import io.archlens.application.port.out.AnalysisRepositoryPort;
import io.archlens.application.port.out.SnapshotRepositoryPort;
import io.archlens.application.port.out.TokenVaultPort;
import io.archlens.application.service.HistoryService;
import io.archlens.application.service.RateLimitService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;

/** Postgres (analyses, snapshots), Redis (rate limiting), history/diff. */
@Configuration(proxyBeanMethods = false)
class PersistenceConfig {

    @Bean
    JdbcSnapshotRepository snapshotRepository(JdbcTemplate jdbc) {
        return new JdbcSnapshotRepository(jdbc);
    }

    @Bean
    AnalysisRepositoryPort analysisRepository(JdbcTemplate jdbc, JdbcSnapshotRepository snapshots) {
        return new JdbcAnalysisRepository(jdbc, snapshots);
    }

    @Bean
    TokenVaultPort tokenVault(JdbcTemplate jdbc, Clock clock,
                              @Value("${archlens.security.token-encryption-key:}") String key) {
        return new JdbcTokenVault(jdbc, key == null || key.isBlank() ? null : new AesGcmTokenCipher(key), clock);
    }

    @Bean
    HistoryService historyService(SnapshotRepositoryPort snapshots) {
        return new HistoryService(snapshots, new MermaidC4Compiler());
    }

    @Bean
    RateLimitService rateLimitService(StringRedisTemplate redis, Clock clock,
                                      @Value("${archlens.security.rate-limit-per-minute:10}") int perMinute) {
        return new RateLimitService(new RedisRateLimiter(redis), perMinute, clock);
    }
}
