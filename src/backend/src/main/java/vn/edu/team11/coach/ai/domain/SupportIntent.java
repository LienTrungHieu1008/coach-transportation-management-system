package vn.edu.team11.coach.ai.domain;

import java.util.Objects;

public record SupportIntent(
        String language,
        Category category,
        SupportTopic topic,
        String tripReference,
        String bookingReference,
        String requestedAction,
        String understoodSummary,
        String replyMessage) {

    public enum Category {
        GENERAL_POLICY,
        SMALL_TALK,
        TRIP_FACT,
        BOOKING_STATUS,
        ACTION_REQUEST,
        TRIP_RECOMMENDATION,
        OUT_OF_SCOPE,
        UNCLEAR
    }

    public SupportIntent(
            String language,
            Category category,
            SupportTopic topic,
            String tripReference,
            String bookingReference,
            String requestedAction,
            String understoodSummary) {
        this(language, category, topic, tripReference, bookingReference, requestedAction, understoodSummary, null);
    }

    public SupportIntent {
        if (language == null || language.isBlank()) {
            throw new IllegalArgumentException("language must not be blank");
        }
        language = language.trim().toLowerCase(java.util.Locale.ROOT);
        Objects.requireNonNull(category, "category must not be null");
        tripReference = normalizeOptional(tripReference);
        bookingReference = normalizeOptional(bookingReference);
        requestedAction = normalizeOptional(requestedAction);
        understoodSummary = normalizeOptional(understoodSummary);
        replyMessage = normalizeOptional(replyMessage);
    }

    private static String normalizeOptional(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
