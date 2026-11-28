package io.archlens.adapter.out.persistence;

import io.archlens.application.port.out.TokenVaultPort;
import io.archlens.domain.repo.AccessToken;
import io.archlens.domain.repo.RepoCoordinates;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

/**
 * Encrypted token per repository. Without an encryption key nothing is ever stored (tokens are then
 * only held in memory for the duration of one analysis).
 */
public class JdbcTokenVault implements TokenVaultPort {

    private static final Logger log = LoggerFactory.getLogger(JdbcTokenVault.class);

    private final JdbcTemplate jdbc;
    private final AesGcmTokenCipher cipher; // null = disabled
    private final Clock clock;

    public JdbcTokenVault(JdbcTemplate jdbc, AesGcmTokenCipher cipher, Clock clock) {
        this.jdbc = jdbc;
        this.cipher = cipher;
        this.clock = clock;
        if (cipher == null) {
            log.info("ARCHLENS_TOKEN_ENCRYPTION_KEY not set: user tokens are not stored; webhooks re-analyse with the server token only");
        }
    }

    @Override
    public void store(RepoCoordinates repo, AccessToken token) {
        if (cipher == null || !token.isPresent()) return;
        RepositoryRows.ensure(jdbc, repo);
        jdbc.update("UPDATE repository SET encrypted_token = ?, token_updated_at = ? WHERE repo_key = ?",
                cipher.encrypt(token.reveal().orElseThrow(), repo.key()),
                OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC), repo.key());
    }

    @Override
    public Optional<AccessToken> find(RepoCoordinates repo) {
        if (cipher == null) return Optional.empty();
        return jdbc.queryForList("SELECT encrypted_token FROM repository WHERE repo_key = ? AND encrypted_token IS NOT NULL",
                String.class, repo.key()).stream().findFirst().flatMap(stored -> {
            try {
                return Optional.of(AccessToken.of(cipher.decrypt(stored, repo.key())));
            } catch (IllegalArgumentException e) {
                log.warn("Ignoring stored token for {}: {}", repo, e.getMessage());
                return Optional.empty();
            }
        });
    }
}
