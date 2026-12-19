package vn.edu.team11.coach.booking.api;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.TransactionException;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.filter.OncePerRequestFilter;

import vn.edu.team11.coach.booking.application.BookingHistoryService;
import vn.edu.team11.coach.booking.contract.BookingQueryPort;
import vn.edu.team11.coach.booking.contract.BookingReadException;

@RestController
public class BookingHistoryController {
    private final BookingHistoryService history;

    public BookingHistoryController(BookingHistoryService history) { this.history = history; }

    @GetMapping("/api/v1/bookings")
    public ResponseEntity<BookingHistoryService.Page> list(Authentication auth, @RequestParam MultiValueMap<String, String> query) {
        var requester = requester(auth);
        if (query.keySet().stream().anyMatch(k -> !List.of("page", "size", "status").contains(k))) throw invalid();
        var status = query.get("status");
        if (status != null && (status.size() != 1
                || !List.of("Pending", "Confirmed", "Closed").contains(status.getFirst()))) throw invalid();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(history.list(requester, number(query, "page", 0), number(query, "size", 20),
                        status == null ? "" : status.getFirst()));
    }

    @GetMapping("/api/v1/bookings/{bookingId}")
    public ResponseEntity<BookingHistoryService.Detail> detail(Authentication auth, @PathVariable String bookingId,
            @RequestParam MultiValueMap<String, String> query) {
        var requester = requester(auth);
        if (!query.isEmpty()) throw invalid();
        UUID id;
        try {
            id = UUID.fromString(bookingId);
            if (!id.toString().equalsIgnoreCase(bookingId)) throw invalid();
        } catch (IllegalArgumentException failure) { throw invalid(); }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(history.detail(requester, id));
    }

    private static int number(MultiValueMap<String, String> query, String key, int fallback) {
        if (!query.containsKey(key)) return fallback;
        var values = query.get(key);
        if (values == null || values.size() != 1 || !values.getFirst().matches("[0-9]{1,10}")) throw invalid();
        try { return Integer.parseInt(values.getFirst()); }
        catch (NumberFormatException failure) { throw invalid(); }
    }

    private static BookingQueryPort.Requester requester(Authentication auth) {
        if (auth == null || !auth.isAuthenticated()) throw new BookingReadException("LOGIN_REQUIRED");
        if (auth.getAuthorities().stream().noneMatch(a -> a.getAuthority().equals("ROLE_PASSENGER")))
            throw new BookingReadException("ACCESS_DENIED");
        try { return new BookingQueryPort.Requester(UUID.fromString(auth.getName()), "PASSENGER"); }
        catch (IllegalArgumentException failure) { throw new BookingReadException("LOGIN_REQUIRED"); }
    }

    private static BookingReadException invalid() { return new BookingReadException("INVALID_REQUEST"); }

    @ExceptionHandler(BookingReadException.class)
    public ResponseEntity<Map<String, Object>> problem(BookingReadException failure) {
        int status = switch (failure.code()) {
            case "INVALID_REQUEST" -> 400;
            case "LOGIN_REQUIRED" -> 401;
            case "ACCESS_DENIED" -> 403;
            case "BOOKING_INACCESSIBLE" -> 404;
            default -> 503;
        };
        return error(status, failure.code());
    }

    @ExceptionHandler(TransactionException.class)
    public ResponseEntity<Map<String, Object>> transaction() { return error(503, "BOOKING_HISTORY_UNAVAILABLE"); }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<Map<String, Object>> unexpected() { return error(500, "INTERNAL_ERROR"); }

    private static ResponseEntity<Map<String, Object>> error(int status, String code) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(Map.of("code", code, "message", "Booking history request could not be completed.", "fieldErrors", List.of()));
    }

    // Run before security so rejected history requests are never cached either.
    @Bean
    FilterRegistrationBean<OncePerRequestFilter> historyCacheControl() {
        OncePerRequestFilter filter = new OncePerRequestFilter() {
            @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                    throws ServletException, IOException {
                if ("GET".equals(request.getMethod()) && request.getRequestURI().substring(request.getContextPath().length()).matches("/api/v1/bookings(?:/[^/]+)?"))
                    response.setHeader("Cache-Control", "no-store");
                chain.doFilter(request, response);
            }
        };
        var registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }
}
