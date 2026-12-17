package vn.edu.team11.coach.ai.infrastructure;

import java.time.Instant;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import vn.edu.team11.coach.ai.domain.QuotaResult;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryAiQuotaRepositoryTest {

    @Test
    void enforcesPerMinuteSlidingWindowPerPrincipal() {
        InMemoryAiQuotaRepository repo = new InMemoryAiQuotaRepository();
        LocalDate day = LocalDate.of(2026, 12, 12);
        Instant t0 = Instant.parse("2026-12-12T02:00:00Z");

        for (int i = 0; i < 5; i++) {
            QuotaResult res = repo.acquireBothLimitsAtomically("session:alpha", day, t0.plusSeconds(i), 5, 200);
            assertThat(res.allowed()).isTrue();
        }

        QuotaResult rejected = repo.acquireBothLimitsAtomically("session:alpha", day, t0.plusSeconds(10), 5, 200);
        assertThat(rejected.allowed()).isFalse();
        assertThat(rejected.violatedLimit()).isEqualTo(QuotaResult.LimitType.PER_MINUTE);
        assertThat(rejected.retryAfterSeconds()).isEqualTo(50L);

        // Different principal still permitted.
        QuotaResult other = repo.acquireBothLimitsAtomically("session:beta", day, t0.plusSeconds(10), 5, 200);
        assertThat(other.allowed()).isTrue();

        // After 60 seconds sliding window expires, principal is permitted again.
        QuotaResult afterWindow = repo.acquireBothLimitsAtomically("session:alpha", day, t0.plusSeconds(60), 5, 200);
        assertThat(afterWindow.allowed()).isTrue();
    }

    @Test
    void enforcesSharedDailyDemoCapAndResetsOnNextVietnamDay() {
        InMemoryAiQuotaRepository repo = new InMemoryAiQuotaRepository();
        LocalDate day1 = LocalDate.of(2026, 12, 12);
        LocalDate day2 = LocalDate.of(2026, 12, 13);
        Instant now = Instant.parse("2026-12-12T10:00:00Z");

        assertThat(repo.acquireBothLimitsAtomically("account:u1", day1, now, 5, 2).allowed()).isTrue();
        assertThat(repo.acquireBothLimitsAtomically("account:u2", day1, now, 5, 2).allowed()).isTrue();

        QuotaResult dailyCap = repo.acquireBothLimitsAtomically("account:u3", day1, now, 5, 2);
        assertThat(dailyCap.allowed()).isFalse();
        assertThat(dailyCap.violatedLimit()).isEqualTo(QuotaResult.LimitType.DAILY_DEMO);
        assertThat(dailyCap.retryAfterSeconds()).isPositive();

        // Next Vietnam calendar day resets daily count.
        QuotaResult nextDay = repo.acquireBothLimitsAtomically("account:u3", day2, now.plusSeconds(3600), 5, 2);
        assertThat(nextDay.allowed()).isTrue();
    }
}
