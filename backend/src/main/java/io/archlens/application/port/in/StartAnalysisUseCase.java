package io.archlens.application.port.in;

import io.archlens.domain.analysis.AnalysisId;
import io.archlens.domain.repo.AccessToken;

public interface StartAnalysisUseCase {

    AnalysisId start(StartAnalysisCommand command);

    /**
     * @param token optional; never logged (masked {@code toString})
     * @param force re-model even if this commit was analysed before (new LLM call)
     */
    record StartAnalysisCommand(String repoUrl, AccessToken token, boolean force) {
        public StartAnalysisCommand {
            token = token == null ? AccessToken.none() : token;
        }

        public StartAnalysisCommand(String repoUrl, AccessToken token) {
            this(repoUrl, token, false);
        }
    }
}
