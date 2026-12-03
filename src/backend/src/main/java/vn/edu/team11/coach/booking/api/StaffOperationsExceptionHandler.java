package vn.edu.team11.coach.booking.api;

import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.HandlerMethod;

import vn.edu.team11.coach.booking.application.CheckInRejectedException;
import vn.edu.team11.coach.booking.application.StaffRecordsUnavailableException;

/** Error mapping for S02/S03 (contract proposal section 3.4). Bodies never echo passenger data. */
@RestControllerAdvice(assignableTypes = {StaffBookingLookupController.class, StaffCheckInController.class})
public class StaffOperationsExceptionHandler {
    @ExceptionHandler(StaffRequests.InvalidStaffRequestException.class)
    public ResponseEntity<ApiError> invalidRequest(StaffRequests.InvalidStaffRequestException failure) {
        return error(400, "INVALID_REQUEST", "Thông tin tra cứu hoặc check-in chưa hợp lệ",
                failure.fields().stream().map(field -> new FieldError(field.field(), field.message())).toList(), null);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, HttpMediaTypeNotSupportedException.class})
    public ResponseEntity<ApiError> unreadable() {
        return error(400, "INVALID_REQUEST", "Nội dung yêu cầu phải là JSON hợp lệ", List.of(), null);
    }

    @ExceptionHandler(StaffRequests.StaffAccessDeniedException.class)
    public ResponseEntity<ApiError> accessDenied() {
        return error(403, "ACCESS_DENIED", "Request is not permitted.", List.of(), null);
    }

    @ExceptionHandler(CheckInRejectedException.class)
    public ResponseEntity<ApiError> rejected(CheckInRejectedException failure) {
        return switch (failure.reason()) {
            case TICKET_NOT_FOUND -> error(404, "TICKET_NOT_FOUND", "Không tìm thấy vé hoặc Booking với mã đã nhập",
                    List.of(), null);
            case WRONG_TRIP -> error(409, "WRONG_TRIP", "Vé không thuộc chuyến đã chọn", List.of(), null);
            case ALREADY_CHECKED_IN -> error(409, "ALREADY_CHECKED_IN", "Vé đã được check-in trước đó", List.of(),
                    failure.existingCheckedInAt());
            case TICKET_NOT_VALID -> error(409, "TICKET_NOT_VALID", "Vé đã bị hủy", List.of(), null);
            case BOOKING_NOT_CONFIRMED -> error(409, "BOOKING_NOT_CONFIRMED", "Booking chưa được xác nhận",
                    List.of(), null);
            case TRIP_NOT_ACTIVE -> error(409, "TRIP_NOT_ACTIVE", "Chuyến đã hủy hoặc đã hoàn thành", List.of(), null);
            case FIRST_STOP_AFTER_DEPARTURE -> error(409, "FIRST_STOP_AFTER_DEPARTURE",
                    "Chuyến đã khởi hành, không thể check-in tại điểm đầu tuyến", List.of(), null);
            case BOARDING_STOP_MISMATCH -> error(409, "BOARDING_STOP_MISMATCH",
                    "Điểm lên đã xem không khớp điểm lên ghi trên vé", List.of(), null);
        };
    }

    @ExceptionHandler({StaffRecordsUnavailableException.class, DataAccessException.class, TransactionException.class})
    public ResponseEntity<ApiError> unavailable(HandlerMethod handler) {
        if (handler != null && StaffBookingLookupController.class.equals(handler.getBeanType())) {
            return error(503, "LOOKUP_UNAVAILABLE", "Chưa thể tra cứu Booking/vé, vui lòng thử lại", List.of(), null);
        }
        return error(503, "CHECK_IN_UNAVAILABLE", "Chưa thể kiểm tra hoặc lưu check-in, vui lòng thử lại",
                List.of(), null);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> internalFailure() {
        return error(500, "INTERNAL_ERROR", "Không thể xử lý yêu cầu", List.of(), null);
    }

    private static ResponseEntity<ApiError> error(int status, String code, String message, List<FieldError> fields,
                                                  Instant checkedInAt) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(new ApiError(code, message, fields, checkedInAt));
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ApiError(String code, String message, List<FieldError> fieldErrors, Instant checkedInAt) {
    }

    public record FieldError(String field, String message) {
    }
}
