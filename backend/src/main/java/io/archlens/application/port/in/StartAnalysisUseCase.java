package io.archlens.application.port.in;

import io.archlens.domain.analysis.AnalysisId;
import io.archlens.domain.repo.AccessToken;

public interface StartAnalysisUseCase {

    AnalysisId start(StartAnalysisCommand command);

    /** @param token optional; never logged (masked {@code toString}). */
    record StartAnalysisCommand(String repoUrl, AccessToken token) {
        public StartAnalysisCommand {
            token = token == null ? AccessToken.none() : token;
        }
    }
}
