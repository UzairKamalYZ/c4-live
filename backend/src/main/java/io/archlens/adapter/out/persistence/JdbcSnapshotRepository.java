package io.archlens.adapter.out.persistence;

import io.archlens.application.port.out.SnapshotRepositoryPort;
import io.archlens.domain.analysis.AnalysisId;
import io.archlens.domain.facts.FactSheet;
import io.archlens.domain.history.ModelSnapshot;
import io.archlens.domain.history.SnapshotSummary;
import io.archlens.domain.model.C4Graph;
import io.archlens.domain.model.GenerationStats;
import io.archlens.domain.repo.RepoCoordinates;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Snapshots in Postgres: graph, facts and generation stats as JSONB, one row per (repo, commit). */
public class JdbcSnapshotRepository implements SnapshotRepositoryPort {

    private static final String SELECT = """
            SELECT r.owner, r.name, s.commit_sha, s.branch, s.created_at, s.analysis_id,
                   s.graph::text AS graph, s.fact_sheet::text AS fact_sheet, s.generation::text AS generation
            FROM snapshot s JOIN repository r ON r.id = s.repository_id
            """;

    private final JdbcTemplate jdbc;

    public JdbcSnapshotRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final RowMapper<ModelSnapshot> ROW = (rs, i) -> {
        var analysisId = (UUID) rs.getObject("analysis_id");
        return new ModelSnapshot(
                new RepoCoordinates(rs.getString("owner"), rs.getString("name")),
                rs.getString("commit_sha"),
                rs.getString("branch"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                analysisId == null ? null : new AnalysisId(analysisId),
                PersistenceJson.read(rs.getString("fact_sheet"), FactSheet.class),
                PersistenceJson.read(rs.getString("graph"), C4Graph.class),
                PersistenceJson.read(rs.getString("generation"), GenerationStats.class));
    };

    @Override
    public Optional<ModelSnapshot> find(RepoCoordinates repo, String commitSha) {
        return jdbc.query(SELECT + " WHERE r.repo_key = ? AND s.commit_sha = ?", ROW, repo.key(), commitSha)
                .stream().findFirst();
    }

    @Override
    public Optional<ModelSnapshot> latestOtherThan(RepoCoordinates repo, String commitSha) {
        return jdbc.query(SELECT + " WHERE r.repo_key = ? AND s.commit_sha <> ? ORDER BY s.created_at DESC LIMIT 1",
                ROW, repo.key(), commitSha).stream().findFirst();
    }

    @Override
    public void save(ModelSnapshot s) {
        upsert(s, "DO NOTHING");
    }

    @Override
    public void replace(ModelSnapshot s) {
        upsert(s, """
                DO UPDATE SET branch = EXCLUDED.branch, created_at = EXCLUDED.created_at, analysis_id = EXCLUDED.analysis_id,
                    graph = EXCLUDED.graph, fact_sheet = EXCLUDED.fact_sheet, generation = EXCLUDED.generation""");
    }

    private void upsert(ModelSnapshot s, String onConflict) {
        UUID repoId = RepositoryRows.ensure(jdbc, s.repo());
        jdbc.update("""
                INSERT INTO snapshot (repository_id, commit_sha, branch, created_at, analysis_id, graph, fact_sheet, generation)
                VALUES (?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?::jsonb)
                ON CONFLICT (repository_id, commit_sha)
                """ + onConflict, repoId, s.commitSha(), s.branch(), OffsetDateTime.ofInstant(s.createdAt(), ZoneOffset.UTC),
                s.analysisId() == null ? null : s.analysisId().value(),
                PersistenceJson.write(s.graph()), PersistenceJson.write(s.facts()), PersistenceJson.write(s.stats()));
    }

    @Override
    public List<SnapshotSummary> history(RepoCoordinates repo) {
        return jdbc.query("""
                SELECT r.owner || '/' || r.name AS repo, s.commit_sha, s.branch, s.created_at, s.analysis_id,
                       jsonb_array_length(s.graph -> 'nodes') AS elements,
                       jsonb_array_length(s.graph -> 'edges') AS relationships,
                       jsonb_array_length(s.graph -> 'violations') AS violations,
                       s.generation ->> 'provider' AS provider, s.generation ->> 'model' AS model
                FROM snapshot s JOIN repository r ON r.id = s.repository_id
                WHERE r.repo_key = ?
                ORDER BY s.created_at DESC, s.commit_sha
                """, (rs, i) -> new SnapshotSummary(rs.getString("repo"), rs.getString("commit_sha"), rs.getString("branch"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                rs.getObject("analysis_id") == null ? null : rs.getObject("analysis_id").toString(),
                rs.getInt("elements"), rs.getInt("relationships"), rs.getInt("violations"),
                rs.getString("provider"), rs.getString("model")), repo.key());
    }
}
