package vn.edu.team11.coach.booking.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.dao.DataAccessException;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import vn.edu.team11.coach.booking.infrastructure.BookingOverviewQuery;
import vn.edu.team11.coach.booking.infrastructure.BookingReviewQuery;
import vn.edu.team11.coach.booking.infrastructure.BookingOverviewQuery.Overview;

@RestController
class BookingOverviewController {
    private static final Set<String> BOOKING_STATUSES = Set.of("Pending", "Confirmed", "Expired", "Cancelled");
    private static final Set<String> PAYMENT_STATUSES = Set.of("Pending", "Unknown", "Succeeded", "Failed", "Cancelled");
    private final BookingOverviewQuery overview;
    private final BookingReviewQuery bookings;

    BookingOverviewController(BookingOverviewQuery overview, BookingReviewQuery bookings) {
        this.overview = overview;
        this.bookings = bookings;
    }

    @GetMapping("/api/v1/admin/bookings/overview")
    ResponseEntity<Overview> overview() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(overview.read());
    }

    @GetMapping("/api/v1/admin/bookings")
    ResponseEntity<?> list(@RequestParam(required = false) String reference,
                           @RequestParam(required = false) UUID routeId,
                           @RequestParam(required = false) UUID tripId,
                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate travelDate,
                           @RequestParam(required = false) String bookingStatus,
                           @RequestParam(required = false) String paymentStatus,
                           @RequestParam(defaultValue = "0") int page) {
        String normalizedReference = reference == null ? null : reference.strip();
        if (page < 0 || (normalizedReference != null && (normalizedReference.isEmpty() || normalizedReference.length() > 100))
                || (bookingStatus != null && !BOOKING_STATUSES.contains(bookingStatus))
                || (paymentStatus != null && !PAYMENT_STATUSES.contains(paymentStatus))) return invalid();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(bookings.list(
                new BookingReviewQuery.Filter(normalizedReference, routeId, tripId, travelDate, bookingStatus, paymentStatus, page)));
    }

    @GetMapping("/api/v1/admin/bookings/{bookingId}")
    ResponseEntity<?> detail(@PathVariable UUID bookingId) {
        var detail = bookings.detail(bookingId);
        if (detail.isEmpty()) {
            return ResponseEntity.status(404).cacheControl(CacheControl.noStore())
                    .body(new ApiError("BOOKING_NOT_FOUND", "Không tìm thấy đặt chỗ.", List.of()));
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(detail.get());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ApiError> invalid() {
        return ResponseEntity.badRequest().cacheControl(CacheControl.noStore())
                .body(new ApiError("INVALID_REQUEST", "Kiểm tra mã đặt chỗ và giá trị bộ lọc.", List.of()));
    }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<ApiError> unavailable() {
        return ResponseEntity.status(503).cacheControl(CacheControl.noStore())
                .body(new ApiError("BOOKING_OVERVIEW_UNAVAILABLE", "Chưa thể tải dữ liệu đặt chỗ.", List.of()));
    }

    private record ApiError(String code, String message, List<?> fieldErrors) { }
}
