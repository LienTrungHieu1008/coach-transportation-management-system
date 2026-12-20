package vn.edu.team11.coach.ai.application;

import java.util.Locale;
import java.util.Objects;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import vn.edu.team11.coach.ai.domain.SupportIntent;
import vn.edu.team11.coach.ai.domain.SupportTopic;

public final class SupportIntentParser {
    private final ObjectMapper objectMapper;

    public SupportIntentParser(ObjectMapper objectMapper) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    public SupportIntent parse(String rawResponseText) {
        if (rawResponseText == null || rawResponseText.isBlank()) {
            throw new IllegalArgumentException("AI intent classification response is empty.");
        }
        String jsonText = unwrapJsonBlock(rawResponseText.trim());
        JsonNode root;
        try {
            root = objectMapper.readTree(jsonText);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("AI intent classification response is not valid JSON.", ex);
        }
        if (root == null || !root.isObject()) {
            throw new IllegalArgumentException("AI intent classification response must be a JSON object.");
        }

        String language = readRequiredText(root, "language").toLowerCase(Locale.ROOT);
        if (!language.equals("vi") && !language.equals("other") && !language.equals("unknown")) {
            throw new IllegalArgumentException("Unsupported language value in classification response.");
        }

        String rawCategory = readRequiredText(root, "category").toUpperCase(Locale.ROOT);
        SupportIntent.Category category;
        try {
            category = SupportIntent.Category.valueOf(rawCategory);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unsupported category value in classification response.", ex);
        }

        String rawTopic = readOptionalText(root, "topic");
        SupportTopic topic = null;
        if (rawTopic != null) {
            topic = SupportTopic.fromCode(rawTopic).orElse(null);
        }

        String tripReference = readOptionalText(root, "tripReference");
        String bookingReference = readOptionalText(root, "bookingReference");
        String requestedAction = readOptionalText(root, "requestedAction");
        String understoodSummary = readOptionalText(root, "understoodSummary");
        String replyMessage = readOptionalText(root, "replyMessage");

        return new SupportIntent(
                language,
                category,
                topic,
                tripReference,
                bookingReference,
                requestedAction,
                understoodSummary,
                replyMessage);
    }

    private static String unwrapJsonBlock(String text) {
        String candidate = text;
        if (candidate.startsWith("```")) {
            int firstNewline = candidate.indexOf('\n');
            if (firstNewline >= 0) {
                candidate = candidate.substring(firstNewline + 1);
            }
            if (candidate.endsWith("```")) {
                candidate = candidate.substring(0, candidate.length() - 3);
            }
            candidate = candidate.trim();
        }
        int firstBrace = candidate.indexOf('{');
        int lastBrace = candidate.lastIndexOf('}');
        if (firstBrace >= 0 && lastBrace > firstBrace) {
            return candidate.substring(firstBrace, lastBrace + 1);
        }
        return candidate;
    }

    private static String readRequiredText(JsonNode root, String field) {
        JsonNode node = root.get(field);
        if (node == null || node.isNull() || !node.isTextual() || node.asText().isBlank()) {
            throw new IllegalArgumentException("Missing required field: " + field);
        }
        return node.asText().trim();
    }

    private static String readOptionalText(JsonNode root, String field) {
        JsonNode node = root.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isTextual()) {
            throw new IllegalArgumentException("Field " + field + " must be textual or null.");
        }
        String value = node.asText().trim();
        return value.isEmpty() ? null : value;
    }
}
