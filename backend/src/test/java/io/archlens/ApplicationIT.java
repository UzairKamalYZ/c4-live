package io.archlens;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Boots the full app against real Postgres + Redis containers. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApplicationIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    @ServiceConnection(name = "redis")
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void flywayMigratesSchema() {
        var tables = jdbc.queryForList(
                "select table_name from information_schema.tables where table_schema = 'public'", String.class);

        assertThat(tables).contains("repository", "analysis", "snapshot");
    }

    @Test
    void healthIsUp() {
        var health = http.getForObject("/actuator/health", Map.class);

        assertThat(health).containsEntry("status", "UP");
    }

    @Test
    void startAndFetchAnalysis() {
        var created = http.postForObject("/api/analyses", Map.of("repoUrl", "https://github.com/acme/shop"), Map.class);
        var id = (String) created.get("analysisId");

        var fetched = http.getForObject("/api/analyses/" + id, Map.class);

        assertThat(fetched).containsEntry("repo", "acme/shop").containsEntry("status", "QUEUED");
    }
}
