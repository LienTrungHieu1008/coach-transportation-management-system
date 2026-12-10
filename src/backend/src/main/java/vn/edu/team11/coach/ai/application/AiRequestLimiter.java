package vn.edu.team11.coach.ai.application;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;

import vn.edu.team11.coach.ai.domain.QuotaResult;

public final class AiRequestLimiter {
    private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final AiQuotaRepository quotaRepository;
    private final int perMinuteLimit;
    private final int dailyDemoLimit;

    public AiRequestLimiter(AiQuotaRepository quotaRepository, int perMinuteLimit, int dailyDemoLimit) {
        this.quotaRepository = Objects.requireNonNull(quotaRepository, "quotaRepository must not be null");
        if (perMinuteLimit <= 0 || dailyDemoLimit <= 0) {
            throw new IllegalArgumentException("AI quota limits must be positive");
        }
        this.perMinuteLimit = perMinuteLimit;
        this.dailyDemoLimit = dailyDemoLimit;
    }

    public QuotaResult tryAcquire(String principalKey, Instant now) {
        Objects.requireNonNull(principalKey, "principalKey must not be null");
        Objects.requireNonNull(now, "now must not be null");
        LocalDate vietnamDay = now.atZone(VIETNAM_ZONE).toLocalDate();
        return quotaRepository.acquireBothLimitsAtomically(
                principalKey,
                vietnamDay,
                now,
                perMinuteLimit,
                dailyDemoLimit);
    }
}
