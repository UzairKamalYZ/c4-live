package io.archlens.testsupport;

import io.archlens.application.port.out.SourceRepositoryPort;
import io.archlens.domain.repo.AccessToken;
import io.archlens.domain.repo.RepoCoordinates;
import io.archlens.domain.source.HeadCommit;
import io.archlens.domain.source.IngestLimits;
import io.archlens.domain.source.SourceSnapshot;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/** SourceRepositoryPort backed by a fixture snapshot; counts calls and records the token/limits seen. */
public final class FixtureSource implements SourceRepositoryPort {

    private final Supplier<SourceSnapshot> snapshot;
    public final AtomicInteger heads = new AtomicInteger();
    public final AtomicInteger fetches = new AtomicInteger();
    public final AtomicReference<AccessToken> lastToken = new AtomicReference<>();
    public final AtomicReference<IngestLimits> lastLimits = new AtomicReference<>();

    public FixtureSource(Supplier<SourceSnapshot> snapshot) {
        this.snapshot = snapshot;
    }

    public static FixtureSource shop() {
        return new FixtureSource(() -> SampleRepos.snapshot("shop"));
    }

    @Override
    public HeadCommit resolveHead(RepoCoordinates repo, AccessToken token) {
        heads.incrementAndGet();
        lastToken.set(token);
        var s = snapshot.get();
        return new HeadCommit(s.defaultBranch(), s.commitSha());
    }

    @Override
    public SourceSnapshot fetch(RepoCoordinates repo, AccessToken token, IngestLimits limits, HeadCommit head) {
        fetches.incrementAndGet();
        lastToken.set(token);
        lastLimits.set(limits);
        return snapshot.get();
    }
}
