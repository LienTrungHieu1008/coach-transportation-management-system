package vn.edu.team11.coach.ai.domain;

import java.util.Objects;

public record FaqEntry(
        SupportTopic topic,
        String title,
        String content,
        String version,
        String sourceRef,
        FaqApprovalStatus approvalStatus) {

    public FaqEntry {
        Objects.requireNonNull(topic, "topic must not be null");
        title = requireNonBlank(title, "title");
        content = requireNonBlank(content, "content");
        version = requireNonBlank(version, "version");
        sourceRef = requireNonBlank(sourceRef, "sourceRef");
        Objects.requireNonNull(approvalStatus, "approvalStatus must not be null");
    }

    public boolean isApproved() {
        return approvalStatus == FaqApprovalStatus.APPROVED;
    }

    private static String requireNonBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        return value.trim();
    }
}
