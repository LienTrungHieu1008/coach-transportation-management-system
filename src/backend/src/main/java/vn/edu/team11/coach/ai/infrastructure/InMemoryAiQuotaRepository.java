package vn.edu.team11.coach.ai.infrastructure;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import vn.edu.team11.coach.ai.application.AiQuotaRepository;
import vn.edu.team11.coach.ai.domain.QuotaResult;
import vn.edu.team11.coach.ai.domain.QuotaResult.LimitType;

/**
 * Thread-safe, atomic in-memory quota store for shared P11/P12 application limits:
 * 5 requests / 60s sliding window per principal and 200 requests / Vietnam-local calendar day.
 * Stores metadata only (timestamps and daily counter); never persists conversation text.
 *
 * <p>Scope note: designed for the single-instance demo deployment (Docker Compose, no Redis per
 * architecture contract). Quota counters reset on backend restart and are not shared across
 * multiple JVM instances; multi-instance deployments require a shared backing store.
 */
public final class InMemoryAiQuotaRepository implements AiQuotaRepository {
    private static final Duration SLIDING_WINDOW = Duration.ofSeconds(60);
    private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final Map<String, Deque<Instant>> principalWindows = new HashMap<>();
    private LocalDate currentVietnamDay;
    private int dailyCount;

    @Override
    public synchronized QuotaResult acquireBothLimitsAtomically(
            String principalKey,
            LocalDate vietnamDay,
            Instant now,
            int perMinuteLimit,
            int dailyDemoLimit) {
        Objects.requireNonNull(principalKey, "principalKey must not be null");
        Objects.requireNonNull(vietnamDay, "vietnamDay must not be null");
        Objects.requireNonNull(now, "now must not be null");

        if (currentVietnamDay == null || !currentVietnamDay.equals(vietnamDay)) {
            currentVietnamDay = vietnamDay;
            dailyCount = 0;
        }

        Instant windowStart = now.minus(SLIDING_WINDOW);
        Deque<Instant> timestamps = principalWindows.computeIfAbsent(principalKey, key -> new ArrayDeque<>());
        while (!timestamps.isEmpty() && !timestamps.peekFirst().isAfter(windowStart)) {
            timestamps.removeFirst();
        }

        if (timestamps.size() >= perMinuteLimit) {
            Instant oldest = timestamps.peekFirst();
            long retryAfter = secondsUntil(now, oldest.plus(SLIDING_WINDOW));
            return QuotaResult.reject(retryAfter, LimitType.PER_MINUTE);
        }

        if (dailyCount >= dailyDemoLimit) {
            Instant nextVietnamMidnight = vietnamDay.plusDays(1).atStartOfDay(VIETNAM_ZONE).toInstant();
            long retryAfter = secondsUntil(now, nextVietnamMidnight);
            return QuotaResult.reject(retryAfter, LimitType.DAILY_DEMO);
        }

        timestamps.addLast(now);
        dailyCount += 1;
        pruneEmptyPrincipals(windowStart, principalKey);
        return QuotaResult.permit();
    }

    public synchronized void reset() {
        principalWindows.clear();
        currentVietnamDay = null;
        dailyCount = 0;
    }

    private void pruneEmptyPrincipals(Instant windowStart, String keepKey) {
        if (principalWindows.size() <= 128) {
            return;
        }
        principalWindows.entrySet().removeIf(entry -> {
            if (entry.getKey().equals(keepKey)) {
                return false;
            }
            Deque<Instant> deque = entry.getValue();
            while (!deque.isEmpty() && !deque.peekFirst().isAfter(windowStart)) {
                deque.removeFirst();
            }
            return deque.isEmpty();
        });
    }

    private static long secondsUntil(Instant now, Instant target) {
        Duration diff = Duration.between(now, target);
        if (diff.isNegative() || diff.isZero()) {
            return 1L;
        }
        long seconds = diff.getSeconds();
        if (diff.getNano() > 0) {
            seconds += 1L;
        }
        return Math.max(1L, seconds);
    }
}
