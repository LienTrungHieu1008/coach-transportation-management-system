package vn.edu.team11.coach.ai.infrastructure;

import java.time.Instant;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import vn.edu.team11.coach.ai.domain.QuotaResult;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryAiQuotaRepositoryTest {

    @Test
    void enforcesFiveRequestsPerSlidingMinutePerPrincipal() {
        InMemoryAiQuotaRepository repo = new InMemoryAiQuotaRepository();
        Instant base = Instant.parse("2026-11-20T01:00:00Z");
        LocalDate vnDay = LocalDate.of(2026, 11, 20);

        for (int i = 0; i < 5; i++) {
            QuotaResult res = repo.acquireBothLimitsAtomically("session:s1", vnDay, base.plusSeconds(i * 5L), 5, 200);
            assertThat(res.allowed()).isTrue();
        }

        QuotaResult sixth = repo.acquireBothLimitsAtomically("session:s1", vnDay, base.plusSeconds(30), 5, 200);
        assertThat(sixth.allowed()).isFalse();
        assertThat(sixth.violatedLimit()).isEqualTo(QuotaResult.LimitType.PER_MINUTE);
        assertThat(sixth.retryAfterSeconds()).isEqualTo(30L);

        // Different principal still has its own 5/minute window.
        QuotaResult otherPrincipal = repo.acquireBothLimitsAtomically("session:s2", vnDay, base.plusSeconds(30), 5, 200);
        assertThat(otherPrincipal.allowed()).isTrue();

        // After 60 seconds from the first request, s1 can acquire again.
        QuotaResult afterWindow = repo.acquireBothLimitsAtomically("session:s1", vnDay, base.plusSeconds(60), 5, 200);
        assertThat(afterWindow.allowed()).isTrue();
    }

    @Test
    void enforcesDailyDemoCapAtomicallyAcrossPrincipalsAndResetsNextVietnamDay() {
        InMemoryAiQuotaRepository repo = new InMemoryAiQuotaRepository();
        Instant day1 = Instant.parse("2026-11-20T16:59:00Z"); // 23:59 Asia/Ho_Chi_Minh on 2026-11-20
        LocalDate vnDay1 = LocalDate.of(2026, 11, 20);

        assertThat(repo.acquireBothLimitsAtomically("session:a", vnDay1, day1, 5, 2).allowed()).isTrue();
        assertThat(repo.acquireBothLimitsAtomically("session:b", vnDay1, day1, 5, 2).allowed()).isTrue();

        QuotaResult capped = repo.acquireBothLimitsAtomically("session:c", vnDay1, day1, 5, 2);
        assertThat(capped.allowed()).isFalse();
        assertThat(capped.violatedLimit()).isEqualTo(QuotaResult.LimitType.DAILY_DEMO);
        assertThat(capped.retryAfterSeconds()).isEqualTo(60L);

        // Next Vietnam calendar day resets the daily counter.
        Instant day2 = Instant.parse("2026-11-20T17:00:01Z"); // 00:00:01 Asia/Ho_Chi_Minh on 2026-11-21
        LocalDate vnDay2 = LocalDate.of(2026, 11, 21);
        assertThat(repo.acquireBothLimitsAtomically("session:c", vnDay2, day2, 5, 2).allowed()).isTrue();
    }
}
