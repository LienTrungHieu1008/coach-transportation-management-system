package vn.edu.team11.coach.ai.application;

import java.time.Instant;
import java.time.LocalDate;

import vn.edu.team11.coach.ai.domain.QuotaResult;

public interface AiQuotaRepository {
    QuotaResult acquireBothLimitsAtomically(
            String principalKey,
            LocalDate vietnamDay,
            Instant now,
            int perMinuteLimit,
            int dailyDemoLimit);
}
