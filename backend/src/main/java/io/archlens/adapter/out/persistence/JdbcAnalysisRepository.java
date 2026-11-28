package io.archlens.adapter.out.persistence;

import io.archlens.application.port.out.AnalysisRepositoryPort;
import io.archlens.domain.analysis.Analysis;
import io.archlens.domain.analysis.AnalysisId;
import io.archlens.domain.analysis.AnalysisStage;
import io.archlens.domain.analysis.AnalysisStatus;
import io.archlens.domain.model.ModelArtifacts;
import io.archlens.domain.repo.RepoCoordinates;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

/**
 * Analyses in Postgres. A completed analysis is rehydrated with the facts/graph/stats of its
 * commit's snapshot and its own compiled artifacts.
 */
public class JdbcAnalysisRepository implements AnalysisRepositoryPort {

    private final JdbcTemplate jdbc;
    private final JdbcSnapshotRepository snapshots;

    public JdbcAnalysisRepository(JdbcTemplate jdbc, JdbcSnapshotRepository snapshots) {
        this.jdbc = jdbc;
        this.snapshots = snapshots;
    }

    @Override
    public void save(Analysis a) {
        UUID repoId = RepositoryRows.ensure(jdbc, a.repo());
        jdbc.update("""
                INSERT INTO analysis (id, repository_id, commit_sha, status, current_stage, failure_reason, created_at,
                                      finished_at, from_cache, artifacts)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)
                ON CONFLICT (id) DO UPDATE SET
                    commit_sha = EXCLUDED.commit_sha, status = EXCLUDED.status, current_stage = EXCLUDED.current_stage,
                    failure_reason = EXCLUDED.failure_reason, finished_at = EXCLUDED.finished_at,
                    from_cache = EXCLUDED.from_cache, artifacts = COALESCE(EXCLUDED.artifacts, analysis.artifacts)
                """,
                a.id().value(), repoId, a.commitSha().orElse(null), a.status().name(),
                a.currentStage().map(Enum::name).orElse(null), a.failureReason().orElse(null), utc(a.createdAt()),
                a.finishedAt().map(JdbcAnalysisRepository::utc).orElse(null), a.fromCache(),
                a.artifacts().map(PersistenceJson::write).orElse(null));
    }

    @Override
    public Optional<Analysis> findById(AnalysisId id) {
        return jdbc.query("""
                SELECT a.id, r.owner, r.name, a.commit_sha, a.status, a.current_stage, a.failure_reason, a.created_at,
                       a.finished_at, a.from_cache, a.artifacts::text AS artifacts
                FROM analysis a JOIN repository r ON r.id = a.repository_id
                WHERE a.id = ?
                """, (rs, i) -> {
            var repo = new RepoCoordinates(rs.getString("owner"), rs.getString("name"));
            var status = AnalysisStatus.valueOf(rs.getString("status"));
            String sha = rs.getString("commit_sha");
            String stage = rs.getString("current_stage");
            var finished = rs.getObject("finished_at", OffsetDateTime.class);
            var snapshot = status == AnalysisStatus.COMPLETED && sha != null ? snapshots.find(repo, sha) : Optional.<io.archlens.domain.history.ModelSnapshot>empty();
            return Analysis.restore(new AnalysisId((UUID) rs.getObject("id")), repo,
                    rs.getObject("created_at", OffsetDateTime.class).toInstant(), status,
                    stage == null ? null : AnalysisStage.valueOf(stage), sha, rs.getString("failure_reason"),
                    finished == null ? null : finished.toInstant(), rs.getBoolean("from_cache"),
                    snapshot.map(s -> s.facts()).orElse(null), snapshot.map(s -> s.graph()).orElse(null),
                    snapshot.map(s -> s.stats()).orElse(null),
                    PersistenceJson.read(rs.getString("artifacts"), ModelArtifacts.class));
        }, id.value()).stream().findFirst();
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
