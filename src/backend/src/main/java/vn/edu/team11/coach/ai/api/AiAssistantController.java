package vn.edu.team11.coach.ai.api;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import vn.edu.team11.coach.ai.application.TripRecommendationOutcome;
import vn.edu.team11.coach.ai.application.TripRecommendationService;
import vn.edu.team11.coach.ai.domain.ConversationTurn;
import vn.edu.team11.coach.ai.domain.CriteriaValidationResult.AppliedCriteriaSummary;
import vn.edu.team11.coach.ai.domain.CriteriaValidationResult.UnderstoodCriteria;
import vn.edu.team11.coach.ai.domain.FallbackReason;
import vn.edu.team11.coach.trip.contract.SellableTrip;

@RestController
@RequestMapping("/api/v1/ai")
public class AiAssistantController {
    private final TripRecommendationService tripRecommendationService;

    public AiAssistantController(TripRecommendationService tripRecommendationService) {
        this.tripRecommendationService = tripRecommendationService;
    }

    @PostMapping("/trip-recommendations")
    public ResponseEntity<?> recommendTrips(
            @RequestBody(required = false) JsonNode body,
            Authentication authentication,
            HttpServletRequest request) {
        if (body == null || !body.isObject()) {
            return invalidRequest("Yêu cầu không đúng định dạng JSON.", List.of());
        }
        JsonNode messageNode = body.get("message");
        if (messageNode == null || messageNode.isNull() || !messageNode.isTextual()) {
            return invalidRequest(
                    "Vui lòng nhập mô tả hành trình bằng văn bản.",
                    List.of(new FieldError("message", "Trường message phải là chuỗi văn bản.")));
        }

        List<ConversationTurn> history;
        try {
            history = readOptionalHistory(body);
        } catch (IllegalArgumentException ex) {
            return invalidRequest(
                    "Trường history không hợp lệ.",
                    List.of(new FieldError("history", "Trường history phải là mảng các lượt hội thoại.")));
        }

        String principalKey = resolvePrincipalKey(authentication, request);
        TripRecommendationOutcome outcome = tripRecommendationService.recommend(
                messageNode.asText(),
                history,
                principalKey);

        if (outcome instanceof TripRecommendationOutcome.Success success) {
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .body(TripRecommendationResponse.fromSuccess(success));
        }
        if (outcome instanceof TripRecommendationOutcome.Clarification clarification) {
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .body(TripRecommendationResponse.fromClarification(clarification));
        }
        TripRecommendationOutcome.Fallback fallback = (TripRecommendationOutcome.Fallback) outcome;
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(fallback.httpStatus())
                .cacheControl(CacheControl.noStore());
        if (fallback.httpStatus() == 429 && fallback.retryAfterSeconds() != null && fallback.retryAfterSeconds() > 0) {
            builder.header(HttpHeaders.RETRY_AFTER, Long.toString(fallback.retryAfterSeconds()));
        }
        return builder.body(new AiFallbackErrorResponse(
                fallback.code(),
                fallback.message(),
                List.of(),
                fallback.requestId(),
                "Fallback",
                fallback.reason().name(),
                fallback.suggestedUseCase(),
                fallback.httpStatus() == 429 ? fallback.retryAfterSeconds() : null));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> invalidJsonBody() {
        return invalidRequest("Yêu cầu không đúng định dạng JSON.", List.of());
    }

    private static List<ConversationTurn> readOptionalHistory(JsonNode body) {
        JsonNode historyNode = body.get("history");
        if (historyNode == null || historyNode.isNull()) {
            return List.of();
        }
        if (!historyNode.isArray()) {
            throw new IllegalArgumentException("history must be an array");
        }
        List<ConversationTurn> turns = new ArrayList<>();
        for (JsonNode item : historyNode) {
            if (item == null || !item.isObject()) {
                continue;
            }
            JsonNode roleNode = item.get("role");
            JsonNode textNode = item.get("text");
            if (roleNode == null || !roleNode.isTextual() || textNode == null || !textNode.isTextual()) {
                continue;
            }
            ConversationTurn.Role role = ConversationTurn.Role.fromClientRole(roleNode.asText());
            String text = textNode.asText().trim();
            if (role == null || text.isEmpty()) {
                continue;
            }
            if (text.length() > ConversationTurn.MAX_TURN_LENGTH) {
                text = text.substring(0, ConversationTurn.MAX_TURN_LENGTH).trim();
            }
            if (!text.isEmpty()) {
                turns.add(new ConversationTurn(role, text));
            }
        }
        if (turns.size() > ConversationTurn.MAX_TURNS) {
            return List.copyOf(turns.subList(turns.size() - ConversationTurn.MAX_TURNS, turns.size()));
        }
        return List.copyOf(turns);
    }

    private static String resolvePrincipalKey(Authentication authentication, HttpServletRequest request) {
        if (authentication != null
                && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken)
                && authentication.getName() != null
                && !authentication.getName().isBlank()) {
            return "account:" + authentication.getName();
        }
        HttpSession session = request.getSession(true);
        return "session:" + session.getId();
    }

    private static ResponseEntity<ApiError> invalidRequest(String message, List<FieldError> fieldErrors) {
        return ResponseEntity.badRequest()
                .cacheControl(CacheControl.noStore())
                .body(new ApiError("INVALID_REQUEST", message, fieldErrors));
    }

    public record ApiError(String code, String message, List<FieldError> fieldErrors) {
    }

    public record FieldError(String field, String message) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AiFallbackErrorResponse(
            String code,
            String message,
            List<FieldError> fieldErrors,
            String requestId,
            String status,
            String reason,
            String suggestedUseCase,
            Long retryAfterSeconds) {
    }

    public record TripRecommendationResponse(
            String requestId,
            String status,
            String sourceType,
            String sourceRef,
            String message,
            String reason,
            AppliedCriteriaDto appliedCriteria,
            UnderstoodCriteriaDto understoodCriteria,
            List<String> missingFields,
            List<String> invalidFields,
            List<RecommendedTripDto> trips,
            String suggestedUseCase) {

        static TripRecommendationResponse fromSuccess(TripRecommendationOutcome.Success success) {
            return new TripRecommendationResponse(
                    success.requestId(),
                    "Success",
                    "TRIP_QUERY_PORT",
                    "UC-P11",
                    success.message(),
                    success.reason() != null ? success.reason().name() : null,
                    AppliedCriteriaDto.from(success.appliedCriteria()),
                    null,
                    List.of(),
                    List.of(),
                    success.trips().stream().map(RecommendedTripDto::from).toList(),
                    success.suggestedUseCase());
        }

        static TripRecommendationResponse fromClarification(TripRecommendationOutcome.Clarification clarification) {
            return new TripRecommendationResponse(
                    clarification.requestId(),
                    "Clarification",
                    "TRIP_CRITERIA_VALIDATOR",
                    "UC-P11",
                    clarification.message(),
                    clarification.reason() != null ? clarification.reason().name() : FallbackReason.INVALID_CRITERIA.name(),
                    null,
                    UnderstoodCriteriaDto.from(clarification.understoodCriteria()),
                    clarification.missingFields(),
                    clarification.invalidFields(),
                    List.of(),
                    clarification.suggestedUseCase());
        }
    }

    public record AppliedCriteriaDto(
            UUID fromStopId,
            String fromStopName,
            UUID toStopId,
            String toStopName,
            LocalDate boardingDate,
            LocalTime earliestBoardingTime,
            LocalTime latestBoardingTime,
            Long maxFareAmountVnd,
            String vehicleType) {

        static AppliedCriteriaDto from(AppliedCriteriaSummary summary) {
            if (summary == null) {
                return null;
            }
            return new AppliedCriteriaDto(
                    summary.fromStopId(),
                    summary.fromStopName(),
                    summary.toStopId(),
                    summary.toStopName(),
                    summary.boardingDate(),
                    summary.earliestBoardingTime(),
                    summary.latestBoardingTime(),
                    summary.maxFareAmountVnd(),
                    summary.vehicleType());
        }
    }

    public record UnderstoodCriteriaDto(
            String fromStopName,
            String toStopName,
            String boardingDate,
            String earliestBoardingTime,
            String latestBoardingTime,
            Long maxFareAmountVnd,
            String vehicleType) {

        static UnderstoodCriteriaDto from(UnderstoodCriteria understood) {
            if (understood == null) {
                return null;
            }
            return new UnderstoodCriteriaDto(
                    understood.fromStopName(),
                    understood.toStopName(),
                    understood.boardingDate(),
                    understood.earliestBoardingTime(),
                    understood.latestBoardingTime(),
                    understood.maxFareAmountVnd(),
                    understood.vehicleType());
        }
    }

    public record RecommendedTripDto(
            UUID tripId,
            String routeName,
            UUID fromStopId,
            String fromStopName,
            UUID toStopId,
            String toStopName,
            Instant boardingTime,
            Instant alightingTime,
            String vehicleType,
            long fareAmountVnd,
            Instant bookingClosesAt) {

        static RecommendedTripDto from(SellableTrip trip) {
            return new RecommendedTripDto(
                    trip.tripId(),
                    trip.routeName(),
                    trip.fromStopId(),
                    trip.fromStopName(),
                    trip.toStopId(),
                    trip.toStopName(),
                    trip.boardingTime(),
                    trip.alightingTime(),
                    trip.vehicleType(),
                    trip.fareAmountVnd(),
                    trip.bookingClosesAt());
        }
    }
}
