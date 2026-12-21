package vn.edu.team11.coach.ai.domain;

import java.util.Locale;

public record ConversationTurn(Role role, String text) {
    public static final int MAX_TURNS = 8;
    public static final int MAX_TURN_LENGTH = 800;

    public ConversationTurn {
        if (role == null) {
            throw new IllegalArgumentException("ConversationTurn role must not be null");
        }
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("ConversationTurn text must not be blank");
        }
        if (text.length() > MAX_TURN_LENGTH) {
            throw new IllegalArgumentException("ConversationTurn text exceeds max length " + MAX_TURN_LENGTH);
        }
    }

    public enum Role {
        USER("user"),
        MODEL("model");

        private final String geminiRole;

        Role(String geminiRole) {
            this.geminiRole = geminiRole;
        }

        public String geminiRole() {
            return geminiRole;
        }

        public static Role fromClientRole(String rawRole) {
            if (rawRole == null || rawRole.isBlank()) {
                return null;
            }
            return switch (rawRole.trim().toLowerCase(Locale.ROOT)) {
                case "user" -> USER;
                case "assistant", "model" -> MODEL;
                default -> null;
            };
        }
    }
}
