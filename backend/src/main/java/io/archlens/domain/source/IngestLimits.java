package io.archlens.domain.source;

/**
 * Bounds on what ingest may download, so one huge repository cannot exhaust the GitHub
 * rate limit, memory or the LLM token budget.
 *
 * @param maxFiles        maximum number of file contents to fetch
 * @param maxFileBytes    files larger than this are skipped
 * @param maxTotalBytes   stop fetching once this many bytes are selected
 * @param maxTreeRequests extra tree requests allowed when the recursive tree is truncated
 */
public record IngestLimits(int maxFiles, long maxFileBytes, long maxTotalBytes, int maxTreeRequests) {

    public IngestLimits {
        if (maxFiles <= 0 || maxFileBytes <= 0 || maxTotalBytes <= 0 || maxTreeRequests < 0) {
            throw new IllegalArgumentException("Ingest limits must be positive");
        }
    }

    public static IngestLimits defaults() {
        return new IngestLimits(400, 200_000, 8_000_000, 50);
    }
}
