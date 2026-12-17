package vn.edu.team11.coach.ai.domain;

public record QuotaResult(boolean allowed, Long retryAfterSeconds, LimitType violatedLimit) {

    public enum LimitType {
        PER_MINUTE,
        DAILY_DEMO
    }

    public static QuotaResult permit() {
        return new QuotaResult(true, null, null);
    }

    public static QuotaResult reject(long retryAfterSeconds, LimitType violatedLimit) {
        return new QuotaResult(false, Math.max(1L, retryAfterSeconds), violatedLimit);
    }
}
