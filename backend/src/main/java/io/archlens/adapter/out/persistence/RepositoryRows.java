package io.archlens.adapter.out.persistence;

import io.archlens.domain.repo.RepoCoordinates;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

/** Shared upsert of the repository row (owner/name are case-insensitive on GitHub). */
final class RepositoryRows {

    private RepositoryRows() {
    }

    static UUID ensure(JdbcTemplate jdbc, RepoCoordinates repo) {
        return jdbc.queryForObject("""
                INSERT INTO repository (id, repo_key, owner, name) VALUES (?, ?, ?, ?)
                ON CONFLICT (repo_key) DO UPDATE SET owner = EXCLUDED.owner, name = EXCLUDED.name
                RETURNING id
                """, UUID.class, UUID.randomUUID(), repo.key(), repo.owner(), repo.name());
    }
}
