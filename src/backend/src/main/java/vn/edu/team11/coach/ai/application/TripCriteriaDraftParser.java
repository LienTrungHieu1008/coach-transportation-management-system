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

            List<String> unsupported = new ArrayList<>();
            JsonNode unsupportedNode = root.path("unsupportedCriteria");
            if (unsupportedNode.isArray()) {
                for (JsonNode item : unsupportedNode) {
                    if (item.isTextual() && !item.asText().isBlank()) {
                        unsupported.add(item.asText().trim());
                    }
                }
            }

            String language = parseRequiredLanguage(root.path("language"));
            String intent = parseRequiredIntent(root.path("intent"));
            Long maxFare = parseMaxFareVnd(root.path("maxFareAmountVnd"));

            return new TripCriteriaDraft(
                    language,
                    intent,
                    textOrNull(root.path("fromStopName")),
                    textOrNull(root.path("toStopName")),
                    textOrNull(root.path("boardingDate")),
                    textOrNull(root.path("earliestBoardingTime")),
                    textOrNull(root.path("latestBoardingTime")),
                    maxFare,
                    textOrNull(root.path("vehicleType")),
                    unsupported,
                    textOrNull(root.path("clarificationNote")));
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
        String value = textOrNull(languageNode);
        if (value == null || !SUPPORTED_LANGUAGES.contains(value.toLowerCase(Locale.ROOT))) {
            throw new AiProviderAccessException(
                    AiAccessErrorCode.PROVIDER_INVALID_RESPONSE,
                    "AI provider returned missing or invalid language.",
                    200,
                    "MISSING_OR_INVALID_LANGUAGE");
        }
        return value.toLowerCase(Locale.ROOT);
    }

    private static String parseRequiredIntent(JsonNode intentNode) {
        String value = textOrNull(intentNode);
        if (value == null || !SUPPORTED_INTENTS.contains(value.toUpperCase(Locale.ROOT))) {
            throw new AiProviderAccessException(
                    AiAccessErrorCode.PROVIDER_INVALID_RESPONSE,
                    "AI provider returned missing or invalid intent.",
                    200,
                    "MISSING_OR_INVALID_INTENT");
        }
        return value.toUpperCase(Locale.ROOT);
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

    private static String textOrNull(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull() || !node.isTextual()) {
            return null;
        }
        String text = node.asText().trim();
        return text.isEmpty() ? null : text;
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
