package io.archlens.application.service;

import io.archlens.application.port.in.AnalysisEventsQuery;
import io.archlens.application.port.out.AnalysisEventPublisherPort;
import io.archlens.application.port.out.AnalysisRepositoryPort;
import io.archlens.domain.analysis.Analysis;
import io.archlens.domain.analysis.AnalysisEvent;
import io.archlens.domain.analysis.AnalysisId;
import io.archlens.domain.analysis.AnalysisStatus;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * In-process pub/sub for analysis progress with per-analysis history, so a client that
 * connects late (or reconnects) still sees every step. Bounded: the oldest channels are
 * evicted; for those, a terminal snapshot is synthesised from the stored analysis.
 */
public class AnalysisEventBus implements AnalysisEventPublisherPort, AnalysisEventsQuery {

    private static final System.Logger LOG = System.getLogger(AnalysisEventBus.class.getName());

    private final AnalysisRepositoryPort analyses;
    private final Clock clock;
    private final Map<AnalysisId, Channel> channels;

    private static final class Channel {
        final List<AnalysisEvent> history = new ArrayList<>();
        final List<Consumer<AnalysisEvent>> listeners = new CopyOnWriteArrayList<>();
        boolean terminal;
    }

    public AnalysisEventBus(AnalysisRepositoryPort analyses, Clock clock, int maxChannels) {
        this.analyses = Objects.requireNonNull(analyses);
        this.clock = Objects.requireNonNull(clock);
        this.channels = new LinkedHashMap<>(16, 0.75f, false) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<AnalysisId, Channel> eldest) {
                return size() > maxChannels;
            }
        };
    }

    @Override
    public void publish(AnalysisEvent event) {
        List<Consumer<AnalysisEvent>> targets;
        synchronized (this) {
            Channel channel = channels.computeIfAbsent(event.analysisId(), id -> new Channel());
            if (channel.terminal) return;
            channel.history.add(event);
            channel.terminal = event.type().isTerminal();
            targets = List.copyOf(channel.listeners);
            if (channel.terminal) channel.listeners.clear();
        }
        targets.forEach(l -> deliver(l, event));
    }

    @Override
    public Optional<Subscription> subscribe(AnalysisId id, Consumer<AnalysisEvent> listener) {
        Optional<Analysis> analysis = analyses.findById(id);
        if (analysis.isEmpty()) return Optional.empty();
        List<AnalysisEvent> replay;
        Channel channel;
        synchronized (this) {
            channel = channels.get(id);
            if (channel == null) {
                replay = List.of(snapshot(analysis.get()));
                if (!analysis.get().status().isTerminal()) {
                    channel = channels.computeIfAbsent(id, k -> new Channel());
                    channel.listeners.add(listener);
                }
            } else {
                replay = channel.history.isEmpty() ? List.of(snapshot(analysis.get())) : List.copyOf(channel.history);
                if (!channel.terminal) channel.listeners.add(listener);
            }
        }
        replay.forEach(e -> deliver(listener, e));
        Channel registered = channel;
        return Optional.of(() -> {
            if (registered != null) registered.listeners.remove(listener);
        });
    }

    /** Best-effort state for analyses whose history is gone (evicted) or not started yet. */
    private AnalysisEvent snapshot(Analysis a) {
        var stage = a.currentStage().orElse(null);
        return switch (a.status()) {
            case COMPLETED -> new AnalysisEvent(a.id(), AnalysisEvent.Type.COMPLETED, stage, "Analysis completed", clock.instant(), null);
            case FAILED -> new AnalysisEvent(a.id(), AnalysisEvent.Type.FAILED, stage, a.failureReason().orElse("Failed"), clock.instant(), null);
            case QUEUED, RUNNING -> new AnalysisEvent(a.id(), AnalysisEvent.Type.PROGRESS, stage,
                    a.status() == AnalysisStatus.QUEUED ? "Queued" : "Running", clock.instant(), null);
        };
    }

    private static void deliver(Consumer<AnalysisEvent> listener, AnalysisEvent event) {
        try {
            listener.accept(event);
        } catch (RuntimeException e) {
            LOG.log(System.Logger.Level.DEBUG, "Event listener failed: {0}", e.toString());
        }
    }
}
