package org.example.satellite.platform;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Server-Sent Events (SSE) hub broadcasting real-time digital-twin events
 * (scene changes, multi-scene runtimes, propulsion ignition / maneuver states)
 * across all connected browser tabs, separate browsers, and incognito windows.
 */
@Slf4j
@RestController
@RequestMapping("/api/simulation/events")
public class TwinEventController {
    private final ObjectMapper json;
    private final List<SseEmitter> emitters = new CopyOnWriteArrayList<>();
    private final ScheduledExecutorService heartbeat;

    public TwinEventController(ObjectMapper json) {
        this.json = json;
        this.heartbeat = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "twin-sse-heartbeat");
            t.setDaemon(true);
            return t;
        });
        this.heartbeat.scheduleAtFixedRate(this::sendHeartbeat, 25, 25, TimeUnit.SECONDS);
    }

    @GetMapping(produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-cache");
        response.setHeader("X-Accel-Buffering", "no");

        SseEmitter emitter = new SseEmitter(0L);
        emitters.add(emitter);
        Runnable cleanup = () -> emitters.remove(emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(e -> cleanup.run());

        try {
            emitter.send(SseEmitter.event().name("ready").data("{\"ok\":true}"));
        } catch (IOException e) {
            cleanup.run();
        }
        return emitter;
    }

    public void broadcast(String eventType, Object payload) {
        if (emitters.isEmpty()) return;
        String serialized;
        try {
            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("type", eventType);
            envelope.put("payload", payload);
            envelope.put("ts", System.currentTimeMillis());
            serialized = json.writeValueAsString(envelope);
        } catch (Exception e) {
            log.warn("Failed to serialize SSE event {}: {}", eventType, e.getMessage());
            return;
        }
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().name("twin").data(serialized));
            } catch (Exception e) {
                emitters.remove(emitter);
            }
        }
    }

    private void sendHeartbeat() {
        if (emitters.isEmpty()) return;
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().comment("ping"));
            } catch (Exception e) {
                emitters.remove(emitter);
            }
        }
    }

    @PreDestroy
    public void shutdown() {
        heartbeat.shutdownNow();
        for (SseEmitter emitter : emitters) {
            try {
                emitter.complete();
            } catch (Exception ignored) {
                // Ignore disconnect errors on shutdown
            }
        }
        emitters.clear();
    }
}
