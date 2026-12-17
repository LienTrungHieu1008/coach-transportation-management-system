package vn.edu.team11.coach.ai.domain;

import java.util.Locale;
import java.util.Optional;

public enum SupportTopic {
    BOOKING("booking", "Đặt vé"),
    SEAT_HOLD("seat_hold", "Giữ ghế"),
    PAYMENT("payment", "Thanh toán"),
    CANCELLATION_REFUND("cancellation_refund", "Hủy vé & hoàn tiền"),
    CHECK_IN("check_in", "Lên xe & check-in");

    private final String code;
    private final String displayName;

    SupportTopic(String code, String displayName) {
        this.code = code;
        this.displayName = displayName;
    }

    public String code() {
        return code;
    }

    public String displayName() {
        return displayName;
    }

    public static Optional<SupportTopic> fromCode(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT).replace('-', '_');
        for (SupportTopic topic : values()) {
            if (topic.code.equals(normalized) || topic.name().equalsIgnoreCase(normalized)) {
                return Optional.of(topic);
            }
        }
        return Optional.empty();
    }
}
