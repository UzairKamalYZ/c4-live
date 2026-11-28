package io.archlens.adapter.in.web;

import io.archlens.application.port.in.AnalysisEventsQuery;
import io.archlens.domain.analysis.AnalysisEvent;
import io.archlens.domain.analysis.AnalysisId;
import jakarta.annotation.PreDestroy;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * GET /api/analyses/{id}/events — Server-Sent Events: past events are replayed, then live ones;
 * the stream ends after "completed" or "failed". Comment heartbeats keep proxies from timing out
 * during long LLM calls.
 */
@RestController
@RequestMapping("/api/analyses")
class AnalysisEventsController {

    static final Duration TIMEOUT = Duration.ofMinutes(30);
    static final Duration HEARTBEAT = Duration.ofSeconds(15);

    private final AnalysisEventsQuery events;
    private final ScheduledExecutorService heartbeats = Executors.newSingleThreadScheduledExecutor(
            Thread.ofVirtual().name("sse-heartbeat").factory());

    AnalysisEventsController(AnalysisEventsQuery events) {
        this.events = events;
    }

    record EventDto(String type, String stage, String message, Instant at, Long durationMs) {
        static EventDto from(AnalysisEvent e) {
            return new EventDto(e.type().wire(), e.stage() == null ? null : e.stage().name(), e.message(), e.at(),
                    e.durationMs());
        }
    }

    @GetMapping(path = "/{id}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter stream(@PathVariable String id) {
        var emitter = new SseEmitter(TIMEOUT.toMillis());
        var sequence = new AtomicLong();
        var heartbeat = new AtomicReference<ScheduledFuture<?>>();

        var subscription = events.subscribe(AnalysisId.parse(id), event -> {
            synchronized (emitter) {
                try {
                    emitter.send(SseEmitter.event()
                            .id(String.valueOf(sequence.incrementAndGet()))
                            .name(event.type().wire())
                            .data(EventDto.from(event), MediaType.APPLICATION_JSON));
                    if (event.type().isTerminal()) emitter.complete();
                } catch (IOException | IllegalStateException e) {
                    emitter.completeWithError(e); // client went away
                }
            }
        }).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

        heartbeat.set(heartbeats.scheduleAtFixedRate(() -> {
            synchronized (emitter) {
                try {
                    emitter.send(SseEmitter.event().comment("keep-alive"));
                } catch (IOException | IllegalStateException e) {
                    cancel(heartbeat);
                }
            }
        }, HEARTBEAT.toMillis(), HEARTBEAT.toMillis(), TimeUnit.MILLISECONDS));

        Runnable cleanup = () -> {
            subscription.close();
            cancel(heartbeat);
        };
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(e -> cleanup.run());
        return emitter;
    }

    private static void cancel(AtomicReference<ScheduledFuture<?>> ref) {
        var f = ref.get();
        if (f != null) f.cancel(false);
    }

    @PreDestroy
    void shutdown() {
        heartbeats.shutdownNow();
    }
}
