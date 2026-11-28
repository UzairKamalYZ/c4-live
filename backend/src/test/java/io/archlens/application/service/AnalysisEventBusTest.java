package io.archlens.application.service;

import io.archlens.adapter.out.metrics.MeteredEventPublisher;
import io.archlens.adapter.out.persistence.InMemoryAnalysisRepository;
import io.archlens.domain.analysis.Analysis;
import io.archlens.domain.analysis.AnalysisEvent;
import io.archlens.domain.analysis.AnalysisEvent.Type;
import io.archlens.domain.analysis.AnalysisId;
import io.archlens.domain.analysis.AnalysisStage;
import io.archlens.domain.repo.RepoCoordinates;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class AnalysisEventBusTest {

    private static final Instant T = Instant.parse("2026-11-28T10:00:00Z");
    private final InMemoryAnalysisRepository repository = new InMemoryAnalysisRepository();
    private final AnalysisEventBus bus = new AnalysisEventBus(repository, Clock.fixed(T, ZoneOffset.UTC), 2);

    private Analysis saved() {
        var a = Analysis.queue(new RepoCoordinates("acme", "shop"), T);
        repository.save(a);
        return a;
    }

    private static AnalysisEvent event(AnalysisId id, Type type, AnalysisStage stage) {
        return new AnalysisEvent(id, type, stage, type.wire(), T, type == Type.STAGE_COMPLETED ? 42L : null);
    }

    @Test
    void lateSubscriberGetsHistoryThenLiveEvents() {
        var a = saved();
        bus.publish(event(a.id(), Type.STAGE_STARTED, AnalysisStage.INGEST));
        bus.publish(event(a.id(), Type.STAGE_COMPLETED, AnalysisStage.INGEST));
        var received = new ArrayList<Type>();

        bus.subscribe(a.id(), e -> received.add(e.type())).orElseThrow();
        bus.publish(event(a.id(), Type.STAGE_STARTED, AnalysisStage.ANALYZE));

        assertThat(received).containsExactly(Type.STAGE_STARTED, Type.STAGE_COMPLETED, Type.STAGE_STARTED);
    }

    @Test
    void terminalEventEndsTheChannel() {
        var a = saved();
        var received = new ArrayList<Type>();
        bus.subscribe(a.id(), e -> received.add(e.type()));

        bus.publish(event(a.id(), Type.FAILED, AnalysisStage.LLM));
        bus.publish(event(a.id(), Type.PROGRESS, AnalysisStage.LLM)); // ignored after terminal

        // the snapshot of the queued analysis comes first
        assertThat(received).containsExactly(Type.PROGRESS, Type.FAILED);
        var replay = new ArrayList<Type>();
        bus.subscribe(a.id(), e -> replay.add(e.type()));
        assertThat(replay).containsExactly(Type.FAILED);
    }

    @Test
    void closedSubscriptionStopsDelivery() {
        var a = saved();
        var received = new ArrayList<Type>();
        var sub = bus.subscribe(a.id(), e -> received.add(e.type())).orElseThrow();
        sub.close();

        bus.publish(event(a.id(), Type.STAGE_STARTED, AnalysisStage.INGEST));

        assertThat(received).containsExactly(Type.PROGRESS); // queued snapshot only
    }

    @Test
    void failingListenerDoesNotBreakOthers() {
        var a = saved();
        var received = new ArrayList<Type>();
        bus.subscribe(a.id(), e -> {
            throw new IllegalStateException("client gone");
        });
        bus.subscribe(a.id(), e -> received.add(e.type()));

        bus.publish(event(a.id(), Type.STAGE_STARTED, AnalysisStage.INGEST));

        assertThat(received).endsWith(Type.STAGE_STARTED);
    }

    @Test
    void evictedHistoryFallsBackToStoredState() {
        var done = saved();
        done.pinCommit("0".repeat(40));
        done.enterStage(AnalysisStage.INGEST);
        done.fail("Repository not found", T);
        bus.publish(event(done.id(), Type.FAILED, AnalysisStage.INGEST));
        bus.publish(event(saved().id(), Type.STAGE_STARTED, AnalysisStage.INGEST));
        bus.publish(event(saved().id(), Type.STAGE_STARTED, AnalysisStage.INGEST)); // evicts the first channel (max 2)

        var received = new ArrayList<AnalysisEvent>();
        bus.subscribe(done.id(), received::add);

        assertThat(received).singleElement().satisfies(e -> {
            assertThat(e.type()).isEqualTo(Type.FAILED);
            assertThat(e.message()).isEqualTo("Repository not found");
        });
    }

    @Test
    void unknownAnalysisIsEmpty() {
        assertThat(bus.subscribe(AnalysisId.newId(), e -> { })).isEmpty();
    }

    @Test
    void meteredPublisherRecordsStageTimingsAndOutcomes() {
        var registry = new SimpleMeterRegistry();
        var received = new ArrayList<AnalysisEvent>();
        var metered = new MeteredEventPublisher(received::add, registry);
        var id = AnalysisId.newId();

        metered.publish(event(id, Type.STAGE_COMPLETED, AnalysisStage.LLM));
        metered.publish(event(id, Type.FAILED, AnalysisStage.LLM));

        assertThat(received).hasSize(2);
        var timer = registry.timer("archlens.analysis.stage", "stage", "llm");
        assertThat(timer.count()).isEqualTo(1);
        assertThat(timer.totalTime(TimeUnit.MILLISECONDS)).isEqualTo(42.0);
        assertThat(registry.counter("archlens.analysis.finished", "outcome", "failed", "stage", "llm").count()).isEqualTo(1);
    }

    @Test
    void deliveryOrderIsPreservedUnderConcurrentSubscribers() throws Exception {
        var a = saved();
        List<List<Type>> perSubscriber = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            var list = java.util.Collections.synchronizedList(new ArrayList<Type>());
            perSubscriber.add(list);
            bus.subscribe(a.id(), e -> list.add(e.type()));
        }
        for (AnalysisStage s : AnalysisStage.values()) {
            bus.publish(event(a.id(), Type.STAGE_STARTED, s));
            bus.publish(event(a.id(), Type.STAGE_COMPLETED, s));
        }
        bus.publish(event(a.id(), Type.COMPLETED, AnalysisStage.COMPILE));

        assertThat(perSubscriber).allSatisfy(l -> assertThat(l).hasSize(12).endsWith(Type.COMPLETED));
    }
}
