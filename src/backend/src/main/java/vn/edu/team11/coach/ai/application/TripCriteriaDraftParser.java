package vn.edu.team11.coach.ai.application;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import vn.edu.team11.coach.ai.domain.TripCriteriaDraft;

public final class TripCriteriaDraftParser {
    private static final Set<String> SUPPORTED_LANGUAGES = Set.of("vi", "other");
    private static final Set<String> SUPPORTED_INTENTS = Set.of(
            "RECOMMEND_TRIP",
            "OUT_OF_SCOPE_ACTION",
            "OUT_OF_SCOPE_PRIVATE_DATA",
            "UNCLEAR");

    private final ObjectMapper objectMapper;

    public TripCriteriaDraftParser(ObjectMapper objectMapper) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    public TripCriteriaDraft parse(String rawModelText) {
        if (rawModelText == null || rawModelText.isBlank()) {
            throw new AiProviderAccessException(
                    AiAccessErrorCode.PROVIDER_INVALID_RESPONSE,
                    "AI provider returned empty criteria draft.",
                    200,
                    "EMPTY_CRITERIA_DRAFT");
        }
        String json = stripMarkdownFence(rawModelText.trim());
        try {
            JsonNode root = objectMapper.readTree(json);
            if (!root.isObject()) {
                throw new AiProviderAccessException(
                        AiAccessErrorCode.PROVIDER_INVALID_RESPONSE,
                        "AI provider criteria draft must be a JSON object.",
                        200,
                        "NON_OBJECT_CRITERIA_DRAFT");
            }

            String language = parseRequiredLanguage(root.path("language"));
            String intent = parseRequiredIntent(root.path("intent"));
            String fromStopName = parseOptionalString(root, "fromStopName");
            String toStopName = parseOptionalString(root, "toStopName");
            String boardingDate = parseOptionalString(root, "boardingDate");
            String earliestBoardingTime = parseOptionalString(root, "earliestBoardingTime");
            String latestBoardingTime = parseOptionalString(root, "latestBoardingTime");
            Long maxFare = parseMaxFareVnd(root.path("maxFareAmountVnd"));
            String vehicleType = parseOptionalString(root, "vehicleType");
            List<String> unsupported = parseOptionalStringList(root, "unsupportedCriteria");
            String clarificationNote = parseOptionalString(root, "clarificationNote");

            return new TripCriteriaDraft(
                    language,
                    intent,
                    fromStopName,
                    toStopName,
                    boardingDate,
                    earliestBoardingTime,
                    latestBoardingTime,
                    maxFare,
                    vehicleType,
                    unsupported,
                    clarificationNote);
        } catch (AiProviderAccessException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new AiProviderAccessException(
                    AiAccessErrorCode.PROVIDER_INVALID_RESPONSE,
                    "AI provider returned unreadable criteria JSON.",
                    200,
                    "UNREADABLE_CRITERIA_JSON",
                    ex);
        }
    }

    private static String parseRequiredLanguage(JsonNode languageNode) {
        if (languageNode == null || languageNode.isMissingNode() || languageNode.isNull() || !languageNode.isTextual()) {
            throw new AiProviderAccessException(
                    AiAccessErrorCode.PROVIDER_INVALID_RESPONSE,
                    "AI provider returned missing or invalid language.",
                    200,
                    "MISSING_OR_INVALID_LANGUAGE");
        }
        String value = languageNode.asText().trim();
        if (value.isEmpty() || !SUPPORTED_LANGUAGES.contains(value.toLowerCase(Locale.ROOT))) {
            throw new AiProviderAccessException(
                    AiAccessErrorCode.PROVIDER_INVALID_RESPONSE,
                    "AI provider returned missing or invalid language.",
                    200,
                    "MISSING_OR_INVALID_LANGUAGE");
        }
        return value.toLowerCase(Locale.ROOT);
    }

    private static String parseRequiredIntent(JsonNode intentNode) {
        if (intentNode == null || intentNode.isMissingNode() || intentNode.isNull() || !intentNode.isTextual()) {
            throw new AiProviderAccessException(
                    AiAccessErrorCode.PROVIDER_INVALID_RESPONSE,
                    "AI provider returned missing or invalid intent.",
                    200,
                    "MISSING_OR_INVALID_INTENT");
        }
        String value = intentNode.asText().trim();
        if (value.isEmpty() || !SUPPORTED_INTENTS.contains(value.toUpperCase(Locale.ROOT))) {
            throw new AiProviderAccessException(
                    AiAccessErrorCode.PROVIDER_INVALID_RESPONSE,
                    "AI provider returned missing or invalid intent.",
                    200,
                    "MISSING_OR_INVALID_INTENT");
        }
        return value.toUpperCase(Locale.ROOT);
    }

    private static String parseOptionalString(JsonNode root, String fieldName) {
        JsonNode node = root.path(fieldName);
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        if (!node.isTextual()) {
            throw new AiProviderAccessException(
                    AiAccessErrorCode.PROVIDER_INVALID_RESPONSE,
                    "AI provider returned non-string value for " + fieldName + ".",
                    200,
                    "INVALID_FIELD_TYPE");
        }
        String text = node.asText().trim();
        return text.isEmpty() ? null : text;
    }

    private static List<String> parseOptionalStringList(JsonNode root, String fieldName) {
        JsonNode node = root.path(fieldName);
        if (node == null || node.isMissingNode() || node.isNull()) {
            return List.of();
        }
        if (!node.isArray()) {
            throw new AiProviderAccessException(
                    AiAccessErrorCode.PROVIDER_INVALID_RESPONSE,
                    "AI provider returned non-array value for " + fieldName + ".",
                    200,
                    "INVALID_UNSUPPORTED_CRITERIA_TYPE");
        }
        List<String> values = new ArrayList<>();
        for (JsonNode item : node) {
            if (item == null || item.isNull() || !item.isTextual()) {
                throw new AiProviderAccessException(
                        AiAccessErrorCode.PROVIDER_INVALID_RESPONSE,
                        "AI provider returned invalid item in " + fieldName + ".",
                        200,
                        "INVALID_UNSUPPORTED_CRITERIA_TYPE");
            }
            String trimmed = item.asText().trim();
            if (!trimmed.isEmpty()) {
                values.add(trimmed);
            }
        }
        return values;
    }

    private static Long parseMaxFareVnd(JsonNode maxFareNode) {
        if (maxFareNode == null || maxFareNode.isMissingNode() || maxFareNode.isNull()) {
            return null;
        }
        if (maxFareNode.isIntegralNumber() && maxFareNode.canConvertToLong()) {
            return maxFareNode.longValue();
        }
        if (maxFareNode.isTextual()) {
            String trimmed = maxFareNode.asText().trim();
            if (trimmed.isEmpty()) {
                return null;
            }
            if (trimmed.matches("^-?\\d+$")) {
                try {
                    return Long.parseLong(trimmed);
                } catch (NumberFormatException ex) {
                    throw new AiProviderAccessException(
                            AiAccessErrorCode.PROVIDER_INVALID_RESPONSE,
                            "AI provider returned out-of-range maxFareAmountVnd.",
                            200,
                            "INVALID_MAX_FARE_FORMAT",
                            ex);
                }
            }
        }
        throw new AiProviderAccessException(
                AiAccessErrorCode.PROVIDER_INVALID_RESPONSE,
                "AI provider returned invalid maxFareAmountVnd type or format.",
                200,
                "INVALID_MAX_FARE_FORMAT");
    }

    private static String stripMarkdownFence(String text) {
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
}
