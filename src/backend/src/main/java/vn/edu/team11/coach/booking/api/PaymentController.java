package vn.edu.team11.coach.booking.api;

import java.net.URI;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.TransactionException;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import vn.edu.team11.coach.booking.application.PaymentService;
import vn.edu.team11.coach.booking.domain.BookingProblem;
import vn.edu.team11.coach.booking.infrastructure.VnpayGateway;

@RestController
public class PaymentController {
    private final PaymentService service;
    private final ObjectReader reader;
    public PaymentController(PaymentService service, ObjectMapper mapper) {
        this.service = service;
        this.reader = mapper.copy().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readerFor(JsonNode.class);
    }

    private URI returnPage;

    @Value("${VNPAY_PAYMENT_UI_URL:}")
    void setReturnPage(String configured) {
        if (configured.isBlank()) return;
        URI url = URI.create(configured);
        boolean loopback = "localhost".equals(url.getHost()) || "127.0.0.1".equals(url.getHost());
        if (url.getHost() == null || url.getRawUserInfo() != null || url.getRawQuery() != null
                || (!"payment".equals(url.getFragment()) && !"my-bookings".equals(url.getFragment()))
                || !("https".equals(url.getScheme()) || (loopback && "http".equals(url.getScheme())))) {
            throw new IllegalArgumentException("Invalid booking payment UI URL");
        }
        returnPage = url;
    }

    @PostMapping("/api/v1/bookings/{bookingId}/payment-attempts")
    public ResponseEntity<PaymentService.AttemptView> create(Authentication auth, @PathVariable String bookingId,
            @RequestBody(required = false) String body, HttpServletRequest request) {
        UUID account = passenger(auth);
        empty(body);
        var keys = Collections.list(request.getHeaders("Idempotency-Key"));
        if (keys.size() != 1) throw new BookingProblem("INVALID_REQUEST");
        var result = service.create(account, uuid(bookingId), uuid(keys.getFirst()), request.getRemoteAddr());
        return ResponseEntity.status(result.created() ? 201 : 200).cacheControl(CacheControl.noStore()).body(result);
    }

    @GetMapping("/api/v1/bookings/{bookingId}/payment-status")
    public ResponseEntity<PaymentService.Status> status(Authentication auth, @PathVariable String bookingId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.status(passenger(auth), uuid(bookingId)));
    }

    @PostMapping("/api/v1/bookings/{bookingId}/payment-reconciliation")
    public ResponseEntity<Void> reconcile(Authentication auth, @PathVariable String bookingId,
                                           @RequestBody(required = false) String body) {
        UUID account = passenger(auth);
        empty(body);
        service.requestReconciliation(account, uuid(bookingId));
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping("/api/v1/payments/vnpay/ipn")
    public ResponseEntity<Map<String, String>> ipn(@RequestParam MultiValueMap<String, String> query) {
        String code;
        try { code = service.ipn(query); }
        catch (VnpayGateway.InvalidResultException failure) {
            code = failure.error() == VnpayGateway.ResultError.AMOUNT_MISMATCH ? "04" : "97";
        } catch (BookingProblem failure) {
            code = "PAYMENT_NOT_FOUND".equals(failure.code()) ? "01" : "99";
        } catch (RuntimeException failure) { code = "99"; }
        String message = switch (code) {
            case "00" -> "Confirm success";
            case "02" -> "Already confirmed";
            case "01" -> "Order not found";
            case "04" -> "Invalid amount";
            case "97" -> "Invalid signature";
            default -> "Processing unavailable";
        };
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("RspCode", code, "Message", message));
    }

    @GetMapping("/api/v1/payments/{reference}/booking")
    public ResponseEntity<Map<String, UUID>> booking(Authentication auth, @PathVariable String reference) {
        var id = service.bookingFor(passenger(auth), reference);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("bookingId", id));
    }

    @GetMapping("/api/v1/payments/vnpay/return")
    public ResponseEntity<?> returned(@RequestParam MultiValueMap<String, String> query) {
        var reference = service.verifyReturn(query);
        if (returnPage != null) {
            var target = URI.create(returnPage.toASCIIString().split("#", 2)[0]
                    + "?paymentRef=" + reference + "#my-bookings");
            return ResponseEntity.status(303).location(target).cacheControl(CacheControl.noStore())
                    .header("Referrer-Policy", "no-referrer").build();
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("status", "CHECK_PAYMENT_STATUS"));
    }

    private void empty(String body) {
        if (body == null || body.isBlank()) return;
        try {
            JsonNode value = reader.readValue(body);
            if (value == null || !value.isObject() || !value.isEmpty()) throw new BookingProblem("INVALID_REQUEST");
        } catch (JsonProcessingException failure) { throw new BookingProblem("INVALID_REQUEST"); }
    }
    private static UUID uuid(String value) {
        try {
            UUID id = UUID.fromString(value);
            if (!id.toString().equalsIgnoreCase(value)) throw new IllegalArgumentException();
            return id;
        } catch (IllegalArgumentException failure) { throw new BookingProblem("INVALID_REQUEST"); }
    }
    private static UUID passenger(Authentication auth) {
        if (auth == null || !auth.isAuthenticated()) throw new BookingProblem("UNAUTHENTICATED");
        if (auth.getAuthorities().stream().noneMatch(a -> a.getAuthority().equals("ROLE_PASSENGER")))
            throw new BookingProblem("ACCESS_DENIED");
        try { return uuid(auth.getName()); }
        catch (BookingProblem failure) { throw new BookingProblem("UNAUTHENTICATED"); }
    }

    @ExceptionHandler(BookingProblem.class)
    public ResponseEntity<Map<String,Object>> problem(BookingProblem failure) {
        int status = switch (failure.code()) {
            case "INVALID_REQUEST" -> 400;
            case "UNAUTHENTICATED" -> 401;
            case "ACCESS_DENIED" -> 403;
            case "BOOKING_NOT_FOUND", "PAYMENT_NOT_FOUND" -> 404;
            case "BOOKING_NOT_PAYABLE", "PAYMENT_PENDING", "PAYMENT_ATTEMPTS_EXHAUSTED", "IDEMPOTENCY_CONFLICT", "PAYMENT_AMOUNT_UNSUPPORTED" -> 409;
            default -> 503;
        };
        return error(status, failure.code());
    }
    @ExceptionHandler({VnpayGateway.UnavailableException.class, DataAccessException.class, TransactionException.class})
    public ResponseEntity<Map<String,Object>> unavailable() { return error(503, "PAYMENT_UNAVAILABLE"); }
    @ExceptionHandler(VnpayGateway.InvalidResultException.class)
    public ResponseEntity<Map<String,Object>> invalidReturn() { return error(400, "INVALID_PAYMENT_RESULT"); }
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String,Object>> internal() { return error(500, "INTERNAL_ERROR"); }
    private static ResponseEntity<Map<String,Object>> error(int status, String code) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of(
                "code", code, "message", "Không thể hoàn tất yêu cầu thanh toán.", "fieldErrors", List.of()));
    }
}
