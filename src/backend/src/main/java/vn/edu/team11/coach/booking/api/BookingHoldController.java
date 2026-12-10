package vn.edu.team11.coach.booking.api;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import vn.edu.team11.coach.booking.application.BookingHoldService;
import vn.edu.team11.coach.booking.domain.BookingProblem;
import vn.edu.team11.coach.booking.domain.BookingSelection;
import vn.edu.team11.coach.trip.contract.TripQueryException;

@RestController
public class BookingHoldController {
    private final BookingHoldService service;
    private final ObjectReader reader;

    public BookingHoldController(BookingHoldService service, ObjectMapper mapper) {
        this.service = service;
        this.reader = mapper.copy().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readerFor(JsonNode.class);
    }

    @PostMapping(value = "/api/v1/bookings/preview", consumes = "application/json")
    public ResponseEntity<BookingHoldService.Preview> preview(Authentication authentication,
                                                             @RequestBody(required = false) String body) {
        UUID account = passenger(authentication);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.preview(account,
                selection(read(body), false)));
    }

    @PostMapping(value = "/api/v1/bookings", consumes = "application/json")
    public ResponseEntity<BookingHoldService.Confirmation> create(Authentication authentication,
            @RequestBody(required = false) String body, HttpServletRequest request) {
        UUID account = passenger(authentication);
        var keys = Collections.list(request.getHeaders("Idempotency-Key"));
        if (keys.size() != 1) {
            throw new BookingProblem("INVALID_REQUEST");
        }
        UUID key = uuid(keys.getFirst());
        var json = read(body);
        var selection = selection(json, true);
        var expected = json.get("expectedTotalAmountVnd");
        if (expected == null || !expected.isIntegralNumber() || !expected.canConvertToLong() || expected.longValue() < 0) {
            throw new BookingProblem("INVALID_REQUEST");
        }
        var result = service.create(account, selection, expected.longValue(), key);
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(result.booking());
    }

    private UUID passenger(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new BookingProblem("UNAUTHENTICATED");
        }
        if (authentication.getAuthorities().stream().noneMatch(role -> "ROLE_PASSENGER".equals(role.getAuthority()))) {
            throw new BookingProblem("ACCESS_DENIED");
        }
        try {
            return UUID.fromString(authentication.getName());
        } catch (IllegalArgumentException failure) {
            throw new BookingProblem("UNAUTHENTICATED");
        }
    }

    private JsonNode read(String body) {
        if (body == null || body.isBlank()) {
            throw new BookingProblem("INVALID_REQUEST");
        }
        try {
            JsonNode node = reader.readTree(body);
            if (node == null || !node.isObject()) {
                throw new BookingProblem("INVALID_REQUEST");
            }
            return node;
        } catch (IOException failure) {
            throw new BookingProblem("INVALID_REQUEST");
        }
    }

    private BookingSelection selection(JsonNode json, boolean confirmation) {
        var fields = confirmation ? Set.of("tripId", "fromStopId", "toStopId", "seats", "expectedTotalAmountVnd")
                : Set.of("tripId", "fromStopId", "toStopId", "seats");
        json.fieldNames().forEachRemaining(field -> {
            if (!fields.contains(field)) throw new BookingProblem("INVALID_REQUEST");
        });
        var seats = json.get("seats");
        if (seats == null || !seats.isArray()) {
            throw new BookingProblem("INVALID_REQUEST");
        }
        if (seats.isEmpty() || seats.size() > 6) {
            throw new BookingProblem("INVALID_SELECTION");
        }
        var selections = new ArrayList<BookingSelection.Seat>();
        for (var seat : seats) {
            if (!seat.isObject() || seat.size() != 2 || !seat.has("physicalSeatId") || !seat.has("travellerName")) {
                throw new BookingProblem("INVALID_REQUEST");
            }
            selections.add(new BookingSelection.Seat(uuid(text(seat, "physicalSeatId")), text(seat, "travellerName")));
        }
        return new BookingSelection(uuid(text(json, "tripId")), uuid(text(json, "fromStopId")),
                uuid(text(json, "toStopId")), selections);
    }

    private static String text(JsonNode json, String field) {
        var value = json.get(field);
        if (value == null || !value.isTextual()) {
            throw new BookingProblem("INVALID_REQUEST");
        }
        return value.textValue();
    }

    private static UUID uuid(String value) {
        try {
            UUID id = UUID.fromString(value);
            if (!id.toString().equalsIgnoreCase(value)) throw new IllegalArgumentException();
            return id;
        } catch (IllegalArgumentException failure) {
            throw new BookingProblem("INVALID_REQUEST");
        }
    }

    @ExceptionHandler(BookingProblem.class)
    public ResponseEntity<ApiError> bookingFailure(BookingProblem failure) {
        int status = switch (failure.code()) {
            case "INVALID_REQUEST" -> 400;
            case "UNAUTHENTICATED" -> 401;
            case "ACCESS_DENIED", "ACCOUNT_DISABLED" -> 403;
            case "TRIP_NOT_FOUND" -> 404;
            case "INVALID_SELECTION", "SEAT_NOT_IN_LAYOUT", "STOP_NOT_SERVED", "INVALID_SEGMENT",
                    "CONTACT_DETAILS_INCOMPLETE" -> 422;
            case "PRICE_CHANGED", "SEAT_CONFLICT", "TRIP_NOT_BOOKABLE", "ESSENTIAL_DATA_INCOMPLETE",
                    "IDEMPOTENCY_CONFLICT" -> 409;
            case "BOOKING_UNAVAILABLE" -> 503;
            default -> 500;
        };
        String message = switch (failure.code()) {
            case "PRICE_CHANGED" -> "Giá vé đã thay đổi. Vui lòng xem lại trước khi xác nhận.";
            case "SEAT_CONFLICT" -> "Ít nhất một ghế không còn trống. Vui lòng chọn lại.";
            case "IDEMPOTENCY_CONFLICT" -> "Lần xác nhận này đã được dùng với thông tin khác.";
            case "ACCOUNT_DISABLED" -> "Tài khoản đã bị vô hiệu hóa, không thể đặt vé.";
            case "UNAUTHENTICATED" -> "Vui lòng đăng nhập lại.";
            case "CONTACT_DETAILS_INCOMPLETE" -> "Tài khoản chưa có đủ thông tin liên hệ.";
            case "INVALID_REQUEST", "INVALID_SELECTION" -> "Thông tin giữ ghế chưa hợp lệ.";
            default -> "Không thể hoàn tất yêu cầu giữ ghế.";
        };
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(new ApiError(failure.code(), message, List.of()));
    }

    @ExceptionHandler(TripQueryException.class)
    public ResponseEntity<ApiError> tripFailure(TripQueryException failure) {
        return bookingFailure(new BookingProblem("TRIP_DATA_UNAVAILABLE".equals(failure.getCode().name())
                ? "BOOKING_UNAVAILABLE" : failure.getCode().name()));
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    public ResponseEntity<ApiError> unavailable() {
        return bookingFailure(new BookingProblem("BOOKING_UNAVAILABLE"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> internalFailure() {
        return bookingFailure(new BookingProblem("INTERNAL_ERROR"));
    }

    public record ApiError(String code, String message, List<FieldError> fieldErrors) {}
    public record FieldError(String field, String message) {}
}
