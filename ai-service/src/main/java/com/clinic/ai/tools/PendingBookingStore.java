package com.clinic.ai.tools;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

@Component
public class PendingBookingStore {

    public record Pending(String pendingId, String userId, long scheduleId,
                          String summary, Instant expiresAt) {}

    private static final Duration TTL = Duration.ofMinutes(5);
    private final ConcurrentHashMap<String, Pending> store = new ConcurrentHashMap<>();

    public Pending create(String userId, long scheduleId, String summary) {
        store.values().removeIf(p -> p.expiresAt().isBefore(Instant.now()));
        Pending p = new Pending(UUID.randomUUID().toString(), userId, scheduleId, summary,
                Instant.now().plus(TTL));
        store.put(p.pendingId(), p);
        return p;
    }

    /** 取出並移除：只能確認一次、必須是建立者本人、不能過期。不是本人時不會動到紀錄。 */
    public Optional<Pending> take(String pendingId, String userId) {
        Pending p = store.get(pendingId);
        if (p == null || !p.userId().equals(userId)) {
            return Optional.empty();
        }
        if (!store.remove(pendingId, p)) {      // 其他請求已經先取走
            return Optional.empty();
        }
        if (p.expiresAt().isBefore(Instant.now())) {
            return Optional.empty();
        }
        return Optional.of(p);
    }
}