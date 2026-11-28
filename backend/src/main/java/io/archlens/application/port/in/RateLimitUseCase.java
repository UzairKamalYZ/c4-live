package io.archlens.application.port.in;

public interface RateLimitUseCase {

    /** Counts one analysis request from {@code client} (e.g. IP) and says whether it may proceed. */
    Decision tryStartAnalysis(String client);

    record Decision(boolean allowed, int limit, long retryAfterSeconds) {
    }
}
