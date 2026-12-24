package com.canjian.multiagent.service;

import com.canjian.multiagent.model.AssessmentRun;
import com.canjian.multiagent.repository.AssessmentRunRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
public class RealtimeEventService {

    private static final Logger log = LoggerFactory.getLogger(RealtimeEventService.class);
    private static final int MAX_CONNECTIONS_PER_USER = 10;

    private record Subscriber(SseEmitter emitter, Long userId, boolean admin) {}

    private final CopyOnWriteArrayList<Subscriber> subscribers = new CopyOnWriteArrayList<>();
    private final AssessmentRunRepository runRepo;
    private final ExecutorService sseExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "canjian-multi-agent-security-platform-sse-dispatch");
        t.setDaemon(true);
        return t;
    });

    public RealtimeEventService(AssessmentRunRepository runRepo) {
        this.runRepo = runRepo;
    }

    @PreDestroy
    public void shutdown() {
        sseExecutor.shutdownNow();
    }

    public SseEmitter subscribe(Long userId, boolean admin) {
        // Prevent per-user SSE connection exhaustion
        long userCount = subscribers.stream().filter(s -> Objects.equals(s.userId(), userId)).count();
        if (userCount >= MAX_CONNECTIONS_PER_USER) {
            subscribers.stream()
                    .filter(s -> Objects.equals(s.userId(), userId))
                    .findFirst()
                    .ifPresent(oldest -> {
                        subscribers.remove(oldest);
                        try { oldest.emitter().complete(); } catch (Exception ignored) {}
                    });
        }

        SseEmitter emitter = new SseEmitter(0L);
        Subscriber sub = new Subscriber(emitter, userId, admin);
        subscribers.add(sub);
        emitter.onCompletion(() -> subscribers.remove(sub));
        emitter.onTimeout(() -> subscribers.remove(sub));
        emitter.onError(e -> subscribers.remove(sub));
        try {
            emitter.send(SseEmitter.event()
                    .name("connected")
                    .data(Map.of(
                            "status", "connected",
                            "ts", Instant.now().toString()
                    )));
        } catch (IOException e) {
            subscribers.remove(sub);
        }
        return emitter;
    }

    public void broadcast(String eventType, Object payload) {
        if (subscribers.isEmpty()) return;

        boolean adminOnly = eventType != null && eventType.startsWith("agent-node-");
        Long targetOwnerId = resolveOwnerUserId(eventType, payload);
        boolean tenantScoped = targetOwnerId != null || isTenantEvent(eventType);

        Map<String, Object> envelope = Map.of(
                "type", eventType,
                "ts", Instant.now().toString(),
                "payload", payload == null ? Map.of() : payload
        );

        sseExecutor.execute(() -> {
            for (Subscriber sub : subscribers) {
                if (adminOnly && !sub.admin()) continue;
                if (tenantScoped && !sub.admin()) {
                    if (targetOwnerId == null || !Objects.equals(targetOwnerId, sub.userId())) {
                        continue;
                    }
                }
                try {
                    sub.emitter().send(SseEmitter.event()
                            .name(eventType)
                            .data(envelope));
                } catch (Throwable e) {
                    subscribers.remove(sub);
                }
            }
        });
    }

    private boolean isTenantEvent(String eventType) {
        if (eventType == null) return false;
        return eventType.startsWith("run-")
                || eventType.startsWith("finding-")
                || eventType.startsWith("agent-")
                || eventType.startsWith("ledger-")
                || eventType.startsWith("verifier-");
    }

    private Long resolveOwnerUserId(String eventType, Object payload) {
        if (!(payload instanceof Map<?, ?> map)) return null;
        Object directOwner = map.get("ownerUserId");
        if (directOwner instanceof Number n) return n.longValue();
        Object runIdObj = map.get("runId");
        if (runIdObj instanceof Number n) {
            return runRepo.findById(n.longValue()).map(AssessmentRun::getOwnerUserId).orElse(null);
        }
        if (runIdObj instanceof String s) {
            try {
                return runRepo.findById(Long.parseLong(s)).map(AssessmentRun::getOwnerUserId).orElse(null);
            } catch (NumberFormatException ignored) {}
        }
        return null;
    }

    @Scheduled(fixedRate = 25000)
    public void sendHeartbeat() {
        if (subscribers.isEmpty()) return;
        for (Subscriber sub : subscribers) {
            try {
                sub.emitter().send(SseEmitter.event()
                        .name("heartbeat")
                        .data(Map.of("ts", Instant.now().toString())));
            } catch (Exception e) {
                log.debug("Removing closed SSE subscriber");
                subscribers.remove(sub);
            }
        }
    }

    public int getSubscriberCount() {
        return subscribers.size();
    }
}
