package vn.edu.team11.coach.ai.api;

import java.time.Instant;
import java.time.OffsetDateTime;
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
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import vn.edu.team11.coach.ai.application.CustomerSupportOutcome;
import vn.edu.team11.coach.ai.application.CustomerSupportService;
import vn.edu.team11.coach.ai.application.OwnedBookingFactsReader.OwnedBookingFacts;
import vn.edu.team11.coach.ai.application.OwnedBookingFactsReader.SeatTicketFact;
import vn.edu.team11.coach.ai.domain.ConversationTurn;
import vn.edu.team11.coach.ai.domain.RequesterContext;
import vn.edu.team11.coach.trip.contract.PublicTripFacts;

@RestController
@RequestMapping("/api/v1/ai")
public class AiCustomerSupportController {
    private final CustomerSupportService customerSupportService;

    public AiCustomerSupportController(CustomerSupportService customerSupportService) {
        this.customerSupportService = customerSupportService;
    }

    @PostMapping("/support")
    public ResponseEntity<?> askSupport(
            @RequestBody(required = false) JsonNode body,
            Authentication authentication,
            HttpServletRequest request) {
        if (body == null || !body.isObject()) {
            return invalidRequest("Yêu cầu không đúng định dạng JSON.", List.of());
        }
        JsonNode messageNode = body.get("message");
        if (messageNode == null || messageNode.isNull() || !messageNode.isTextual()) {
            return invalidRequest(
                    "Vui lòng nhập câu hỏi hỗ trợ bằng văn bản.",
                    List.of(new FieldError("message", "Trường message phải là chuỗi văn bản.")));
        }

        String tripId;
        try {
            tripId = readOptionalString(body, "tripId");
        } catch (IllegalArgumentException ex) {
            return invalidRequest(
                    "Trường tripId không hợp lệ.",
                    List.of(new FieldError("tripId", "Trường tripId phải là chuỗi hoặc null.")));
        }

        String bookingReference;
        try {
            bookingReference = readOptionalString(body, "bookingReference");
        } catch (IllegalArgumentException ex) {
            return invalidRequest(
                    "Trường bookingReference không hợp lệ.",
                    List.of(new FieldError("bookingReference", "Trường bookingReference phải là chuỗi hoặc null.")));
        }

        List<ConversationTurn> history;
        try {
            history = readOptionalHistory(body);
        } catch (IllegalArgumentException ex) {
            return invalidRequest(
                    "Trường history không hợp lệ.",
                    List.of(new FieldError("history", "Trường history phải là mảng các lượt hội thoại.")));
        }

        RequesterContext requester = resolveRequesterContext(authentication, request);
        CustomerSupportOutcome outcome = customerSupportService.answer(
                messageNode.asText(),
                tripId,
                bookingReference,
                history,
                requester);

        if (outcome instanceof CustomerSupportOutcome.Success success) {
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .body(SupportResponse.fromSuccess(success));
        }
        if (outcome instanceof CustomerSupportOutcome.Clarification clarification) {
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .body(SupportResponse.fromClarification(clarification));
        }

        CustomerSupportOutcome.Fallback fallback = (CustomerSupportOutcome.Fallback) outcome;
        if (fallback.httpStatus() == 200) {
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .body(SupportResponse.fromFallback(fallback));
        }

        ResponseEntity.BodyBuilder builder = ResponseEntity.status(fallback.httpStatus())
                .cacheControl(CacheControl.noStore());
        if (fallback.httpStatus() == 429 && fallback.retryAfterSeconds() != null && fallback.retryAfterSeconds() > 0) {
            builder.header(HttpHeaders.RETRY_AFTER, Long.toString(fallback.retryAfterSeconds()));
        }
        return builder.body(new SupportErrorFallbackResponse(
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

    private static String readOptionalString(JsonNode body, String field) {
        JsonNode node = body.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isTextual()) {
            throw new IllegalArgumentException(field + " must be textual");
        }
        String value = node.asText().trim();
        return value.isEmpty() ? null : value;
    }

    private static RequesterContext resolveRequesterContext(
            Authentication authentication,
            HttpServletRequest request) {
        if (authentication != null
                && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken)
                && authentication.getName() != null
                && !authentication.getName().isBlank()) {
            try {
                UUID accountId = UUID.fromString(authentication.getName().trim());
                String role = extractRole(authentication);
                if (role != null) {
                    return RequesterContext.authenticated(accountId, role);
                }
            } catch (IllegalArgumentException ignored) {
                // Fail closed to anonymous if principal is not a trusted account UUID.
            }
        }
        HttpSession session = request.getSession(true);
        return RequesterContext.anonymous(session.getId());
    }

    private static String extractRole(Authentication authentication) {
        if (authentication.getAuthorities() == null) {
            return null;
        }
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            String value = authority.getAuthority();
            if (value == null || value.isBlank()) {
                continue;
            }
            if (value.startsWith("ROLE_")) {
                return value.substring("ROLE_".length());
            }
        }
        return null;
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
    public record SupportErrorFallbackResponse(
            String code,
            String message,
            List<FieldError> fieldErrors,
            String requestId,
            String status,
            String reason,
            String suggestedUseCase,
            Long retryAfterSeconds) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SupportResponse(
            String requestId,
            String status,
            String sourceType,
            String sourceRef,
            String topic,
            String topicLabel,
            String answer,
            String reason,
            String understoodSummary,
            String missingReferenceType,
            String contactChannel,
            String suggestedUseCase,
            PublicTripFactsDto publicTripFacts,
            OwnedBookingFactsDto bookingFacts) {

        static SupportResponse fromSuccess(CustomerSupportOutcome.Success success) {
            return new SupportResponse(
                    success.requestId(),
                    "Success",
                    success.sourceType(),
                    success.sourceRef(),
                    success.topic(),
                    success.topicLabel(),
                    success.answer(),
                    null,
                    null,
                    null,
                    null,
                    success.suggestedUseCase(),
                    PublicTripFactsDto.from(success.publicTripFacts()),
                    OwnedBookingFactsDto.from(success.bookingFacts()));
        }

        static SupportResponse fromClarification(CustomerSupportOutcome.Clarification clarification) {
            return new SupportResponse(
                    clarification.requestId(),
                    "Clarification",
                    clarification.sourceType(),
                    clarification.sourceRef(),
                    null,
                    null,
                    clarification.message(),
                    clarification.reason().name(),
                    clarification.understoodSummary(),
                    clarification.missingReferenceType(),
                    null,
                    clarification.suggestedUseCase(),
                    null,
                    null);
        }

        static SupportResponse fromFallback(CustomerSupportOutcome.Fallback fallback) {
            return new SupportResponse(
                    fallback.requestId(),
                    "Fallback",
                    fallback.sourceType(),
                    fallback.sourceRef(),
                    null,
                    null,
                    fallback.message(),
                    fallback.reason().name(),
                    null,
                    null,
                    fallback.contactChannel(),
                    fallback.suggestedUseCase(),
                    null,
                    null);
        }
    }

    public record PublicTripFactsDto(
            UUID tripId,
            String status,
            String routeName,
            String vehicleType,
            Instant bookingClosesAt,
            List<String> bookingReasons,
            List<TripStopDto> stops,
            List<TripFareDto> fares) {

        static PublicTripFactsDto from(PublicTripFacts facts) {
            if (facts == null) {
                return null;
            }
            return new PublicTripFactsDto(
                    facts.tripId(),
                    facts.status() != null ? facts.status().name() : null,
                    facts.routeName(),
                    facts.vehicleType(),
                    facts.bookingClosesAt(),
                    facts.bookingReasons().stream().map(Enum::name).toList(),
                    facts.stops().stream().map(TripStopDto::from).toList(),
                    facts.fares().stream().map(TripFareDto::from).toList());
        }
    }

    public record TripStopDto(
            UUID id,
            String name,
            int index,
            Instant plannedArrivalTime,
            Instant plannedDepartureTime) {

        static TripStopDto from(PublicTripFacts.Stop stop) {
            return new TripStopDto(
                    stop.id(),
                    stop.name(),
                    stop.index(),
                    stop.plannedArrivalTime(),
                    stop.plannedDepartureTime());
        }
    }

    public record TripFareDto(UUID fromStopId, UUID toStopId, long fareAmountVnd) {
        static TripFareDto from(PublicTripFacts.Fare fare) {
            return new TripFareDto(fare.fromStopId(), fare.toStopId(), fare.fareAmountVnd());
        }
    }

    public record OwnedBookingFactsDto(
            String bookingReference,
            String routeName,
            String fromStopName,
            String toStopName,
            OffsetDateTime boardingTime,
            OffsetDateTime alightingTime,
            String bookingStatus,
            String paymentStatus,
            List<String> refundStatuses,
            List<String> reconciliationStatuses,
            List<SeatTicketDto> seats) {

        static OwnedBookingFactsDto from(OwnedBookingFacts facts) {
            if (facts == null) {
                return null;
            }
            return new OwnedBookingFactsDto(
                    facts.bookingReference(),
                    facts.routeName(),
                    facts.fromStopName(),
                    facts.toStopName(),
                    facts.boardingTime(),
                    facts.alightingTime(),
                    facts.bookingStatus(),
                    facts.paymentStatus(),
                    facts.refundStatuses(),
                    facts.reconciliationStatuses(),
                    facts.seats().stream().map(SeatTicketDto::from).toList());
        }
    }

    public record SeatTicketDto(String seatLabel, String ticketStatus) {
        static SeatTicketDto from(SeatTicketFact seat) {
            return new SeatTicketDto(seat.seatLabel(), seat.ticketStatus());
        }
    }
}
