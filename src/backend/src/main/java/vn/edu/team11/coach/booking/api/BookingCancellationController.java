package vn.edu.team11.coach.booking.api;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;

import vn.edu.team11.coach.booking.application.BookingCancellationService;
import vn.edu.team11.coach.booking.domain.BookingProblem;
import vn.edu.team11.coach.booking.domain.BookingStatus;

@RestController
public class BookingCancellationController {
    private final BookingCancellationService service;
    private final ObjectReader reader;
    public BookingCancellationController(BookingCancellationService service,ObjectMapper json) {
        this.service=service;
        this.reader=json.copy().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readerFor(JsonNode.class);
    }

    @PostMapping("/api/v1/bookings/{bookingId}/cancellation-preview")
    public ResponseEntity<BookingCancellationService.Preview> preview(Authentication auth,@PathVariable String bookingId,
            @RequestBody(required=false) String body) {
        UUID passenger=passenger(auth);
        if (body!=null && !body.isBlank() && !read(body).isEmpty()) throw invalid();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.preview(passenger,uuid(bookingId)));
    }

    @PostMapping("/api/v1/bookings/{bookingId}/cancel")
    public ResponseEntity<BookingCancellationService.Result> cancel(Authentication auth,@PathVariable String bookingId,
            @RequestBody(required=false) String body) {
        UUID passenger=passenger(auth);
        var value=read(body);
        var fields=Set.of("confirmed","expectedBookingStatus","expectedRefundAmountVnd","expectedCancellationChargeVnd");
        if (value.size()!=fields.size() || !value.has("confirmed") || !value.get("confirmed").isBoolean()
                || !value.get("confirmed").booleanValue()) throw invalid();
        value.fieldNames().forEachRemaining(name -> { if (!fields.contains(name)) throw invalid(); });
        JsonNode status=value.get("expectedBookingStatus");
        if (status==null || !status.isTextual()) throw invalid();
        BookingStatus expected;
        try { expected=BookingStatus.valueOf(status.textValue()); }
        catch (IllegalArgumentException failure) { throw invalid(); }
        var request=new BookingCancellationService.Confirmation(true,expected,amount(value,"expectedRefundAmountVnd"),
                amount(value,"expectedCancellationChargeVnd"));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.cancel(passenger,uuid(bookingId),request));
    }

    private JsonNode read(String body) {
        if (body==null || body.isBlank()) throw invalid();
        try {
            JsonNode value=reader.readValue(body);
            if (value==null || !value.isObject()) throw invalid();
            return value;
        } catch (JsonProcessingException failure) { throw invalid(); }
    }
    private static long amount(JsonNode value,String name) {
        JsonNode amount=value.get(name);
        if (amount==null || !amount.isIntegralNumber() || !amount.canConvertToLong() || amount.longValue()<0) throw invalid();
        return amount.longValue();
    }
    private static UUID uuid(String value) {
        try {
            UUID id=UUID.fromString(value);
            if (!id.toString().equalsIgnoreCase(value)) throw new IllegalArgumentException();
            return id;
        } catch (IllegalArgumentException failure) { throw invalid(); }
    }
    private static UUID passenger(Authentication auth) {
        if (auth==null || !auth.isAuthenticated()) throw new BookingProblem("UNAUTHENTICATED");
        if (auth.getAuthorities().stream().noneMatch(a -> a.getAuthority().equals("ROLE_PASSENGER"))) throw new BookingProblem("ACCESS_DENIED");
        try { return uuid(auth.getName()); }
        catch (BookingProblem failure) { throw new BookingProblem("UNAUTHENTICATED"); }
    }
    private static BookingProblem invalid() { return new BookingProblem("INVALID_REQUEST"); }

    @ExceptionHandler(BookingProblem.class)
    public ResponseEntity<Map<String,Object>> problem(BookingProblem failure) {
        int status=switch(failure.code()) {
            case "INVALID_REQUEST" -> 400;
            case "UNAUTHENTICATED" -> 401;
            case "ACCESS_DENIED" -> 403;
            case "BOOKING_NOT_FOUND" -> 404;
            case "CANCELLATION_NOT_ALLOWED","CANCELLATION_PREVIEW_CHANGED" -> 409;
            default -> 503;
        };
        return error(status,failure.code());
    }
    @ExceptionHandler({DataAccessException.class,TransactionException.class})
    public ResponseEntity<Map<String,Object>> unavailable() { return error(503,"CANCELLATION_UNAVAILABLE"); }
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String,Object>> internal() { return error(500,"INTERNAL_ERROR"); }
    private static ResponseEntity<Map<String,Object>> error(int status,String code) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code",code,
                "message","Không thể hoàn tất yêu cầu hủy Booking.","fieldErrors",List.of()));
    }
}
