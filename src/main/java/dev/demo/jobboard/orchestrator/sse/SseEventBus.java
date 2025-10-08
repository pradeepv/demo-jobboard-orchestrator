package dev.demo.jobboard.orchestrator.sse;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import jakarta.servlet.http.HttpServletResponse;

/**
 * Enhanced SSE Event Bus with better error handling and connection management.
 */
@Component
public class SseEventBus {

    private static final Logger log = LoggerFactory.getLogger(SseEventBus.class);

    // channel -> subscribers
    private final ConcurrentMap<String, CopyOnWriteArraySet<SseEmitter>> subscribers = new ConcurrentHashMap<>();
    private final ScheduledExecutorService heartbeats = Executors.newScheduledThreadPool(1, r -> {
        Thread t = new Thread(r, "sse-heartbeats");
        t.setDaemon(true);
        return t;
    });

    private final Duration emitterTimeout;
    private final Duration heartbeatEvery;
    private ScheduledFuture<?> heartbeat;

    public SseEventBus() {
        this(Duration.ofMinutes(30), Duration.ofSeconds(20));
    }

    public SseEventBus(Duration emitterTimeout, Duration heartbeatEvery) {
        this.emitterTimeout = emitterTimeout;
        this.heartbeatEvery = heartbeatEvery;
        // Start heartbeat scheduler
        this.heartbeat = heartbeats.scheduleAtFixedRate(
            this::sendHeartbeat,
            heartbeatEvery.toSeconds(),
            heartbeatEvery.toSeconds(),
            TimeUnit.SECONDS
        );
    }

    private void sendHeartbeat() {
        // Implementation for sending heartbeat to all subscribers
        // This is a placeholder - actual implementation would ping all active emitters
    }

    public SseEmitter subscribe(String channel) {
        return subscribe(channel, null);
    }

    // Optional: pass HttpServletResponse from controller to set headers
    public SseEmitter subscribe(String channel, HttpServletResponse response) {
        Objects.requireNonNull(channel, "channel");

        if (response != null) {
            // Critical headers for SSE reliability
            response.setHeader("Cache-Control", "no-cache, no-transform");
            response.setHeader("Connection", "keep-alive");
            // If you have a reverse proxy, adding this can help:
            response.setHeader("X-Accel-Buffering", "no"); // nginx
        }

        long timeoutMs = emitterTimeout.toMillis();
        SseEmitter emitter = new SseEmitter(timeoutMs <= 0 ? 0L : timeoutMs);

        subscribers.computeIfAbsent(channel, k -> new CopyOnWriteArraySet<>()).add(emitter);

        AtomicLong lastBeat = new AtomicLong(System.currentTimeMillis());

        // Lifecycle
        emitter.onCompletion(() -> {
            remove(channel, emitter);
            log.info("SSE completion: channel={} subscribersNow={}", channel, size(channel));
        });

        emitter.onTimeout(() -> {
            remove(channel, emitter);
            log.info("SSE timeout for channel: {}", channel);
        });

        emitter.onError((ex) -> {
            log.error("SSE error for channel {}: {}", channel, ex.getMessage());
            remove(channel, emitter);
        });

        // Subscribe to the channel
        return emitter;
    }

    public void publish(String channel, String eventName, Object payload) {
        publish(channel, eventName, payload, null);
    }

    public void publish(String channel, String eventName, Object payload, HttpServletResponse response) {
        Objects.requireNonNull(channel, "channel");
        Objects.requireNonNull(eventName, "eventName");
        Objects.requireNonNull(payload, "payload");

        // Broadcast to existing subscribers; remove broken ones immediately
        CopyOnWriteArraySet<SseEmitter> emitters = subscribers.get(channel);
        if (emitters == null || emitters.isEmpty()) {
            if (log.isDebugEnabled()) {
                log.debug("No subscribers for channel {}, skipping event {}", channel, eventName);
            }
            return;
        }

        Map<String, Object> envelope = Map.of(
                "type", eventName,
                "timestamp", java.time.Instant.now().toString(),
                "correlationId", channel.contains(":") ? channel.split(":")[1] : channel,
                "data", payload instanceof Map ? payload : Map.of("payload", payload)
        );

        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().name(eventName).data(envelope));
            } catch (IOException e) {
                log.warn("Failed to send SSE event to channel {}: {}", channel, e.getMessage());
                remove(channel, emitter);
            } catch (IllegalStateException e) {
                // Already completed
                log.debug("Emitter already completed for channel {}", channel);
                remove(channel, emitter);
            }
        }
    }

    private SseEmitter createEmitter(String channel, String eventName, Object payload, HttpServletResponse response) {
        long timeoutMs = emitterTimeout.toMillis();
        SseEmitter emitter = new SseEmitter(timeoutMs <= 0 ? 0L : timeoutMs);

        if (response != null) {
            // Set proper SSE headers
            response.setHeader("Cache-Control", "no-cache, no-transform");
            response.setHeader("Connection", "keep-alive");
            response.setHeader("X-Accel-Buffering", "no"); // nginx
        }

        // Add lifecycle handlers
        emitter.onCompletion(() -> {
            remove(channel, emitter);
            log.info("SSE completion: channel={} subscribersNow={}", channel, size(channel));
        });

        emitter.onTimeout(() -> {
            remove(channel, emitter);
            log.info("SSE timeout for channel: {}", channel);
        });

        emitter.onError((ex) -> {
            log.error("SSE error for channel {}: {}", channel, ex.getMessage());
            remove(channel, emitter);
        });

        // No automatic initial event here; controller can send a schema-compliant event.

        return emitter;
    }

    private void remove(String channel, SseEmitter emitter) {
        CopyOnWriteArraySet<SseEmitter> emitters = subscribers.get(channel);
        if (emitters != null && emitters.remove(emitter)) {
            log.info("Removed SSE emitter from channel: {}", channel);
            if (emitters.isEmpty()) {
                subscribers.remove(channel, emitters);
            }
        }
    }

    public void unsubscribe(String channel, SseEmitter emitter) {
        CopyOnWriteArraySet<SseEmitter> emitters = subscribers.get(channel);
        if (emitters.contains(emitter)) {
            emitters.remove(emitter);
            log.info("Unsubscribed from channel: {}", channel);
        }
    }

    public int size(String channel) {
        CopyOnWriteArraySet<SseEmitter> emitters = subscribers.get(channel);
        return emitters != null ? emitters.size() : 0;
    }

    public void complete(String channel, String requestId) {
        CopyOnWriteArraySet<SseEmitter> emitters = subscribers.remove(channel);
        if (emitters != null) {
            for (SseEmitter emitter : emitters) {
                try {
                    emitter.complete();
                } catch (Exception e) {
                    log.warn("Error completing SSE emitter for channel {}: {}", channel, e.getMessage());
                }
            }
            log.info("Completed all SSE emitters for channel: {}", channel);
        }
    }
}
