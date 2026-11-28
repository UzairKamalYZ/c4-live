package io.archlens.application.port.out;

import io.archlens.domain.repo.AccessToken;
import io.archlens.domain.repo.RepoCoordinates;

import java.util.Optional;

/** Remembers a user's GitHub token per repository (encrypted at rest) for webhook re-analysis. */
public interface TokenVaultPort {

    void store(RepoCoordinates repo, AccessToken token);

    Optional<AccessToken> find(RepoCoordinates repo);
}
