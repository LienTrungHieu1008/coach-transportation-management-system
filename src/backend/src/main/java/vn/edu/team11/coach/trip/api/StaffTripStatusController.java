package vn.edu.team11.coach.trip.api;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import vn.edu.team11.coach.trip.application.TripStatusChangeService;
import vn.edu.team11.coach.trip.contract.TripStatus;

@RestController
public class StaffTripStatusController {
    private final TripStatusChangeService changes;

    public StaffTripStatusController(TripStatusChangeService changes) {
        this.changes = changes;
    }

    @PatchMapping("/api/v1/staff/trips/{tripId}/status")
    ResponseEntity<?> update(@PathVariable String tripId, @RequestBody JsonNode body, Authentication staff) {
        UUID id;
        TripStatus reviewed;
        TripStatus next;
        try {
            id = UUID.fromString(tripId);
            if (!id.toString().equalsIgnoreCase(tripId)) return invalid();
            reviewed = TripStatus.valueOf(body.path("reviewedStatus").asText());
            next = TripStatus.valueOf(body.path("nextStatus").asText());
        } catch (IllegalArgumentException failure) {
            return invalid();
        }
        UUID operationId = null;
        if (next == TripStatus.Cancelled) {
            String raw = body.path("operationId").asText();
            try {
                operationId = UUID.fromString(raw);
                if (!operationId.toString().equalsIgnoreCase(raw)) return invalid();
            } catch (IllegalArgumentException failure) {
                return invalid();
            }
        }
        UUID staffId;
        try {
            staffId = UUID.fromString(staff.getName());
        } catch (IllegalArgumentException failure) {
            return error(403, "ACCESS_DENIED", "Không xác định được tài khoản nhân viên.");
        }
        var reason = body.path("cancellationReason");
        return switch (changes.advance(id, staffId, reviewed, next, reason.isTextual() ? reason.textValue() : null, operationId)) {
            case ALLOWED -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Status(id, next));
            case OPERATION_CONFLICT -> operationConflict();
            case STATUS_CHANGED -> error(409, "STATUS_CHANGED", "Trạng thái chuyến đã đổi. Hãy tải lại.");
            case INVALID_TRANSITION -> error(422, "INVALID_TRANSITION", "Không thể chuyển sang trạng thái đã chọn.");
            case INVALID_DEPARTURE_DATA -> error(422, "INVALID_DEPARTURE_DATA", "Kiểm tra tuyến, xe và giờ khởi hành.");
            case DEPARTURE_TOO_EARLY -> error(422, "DEPARTURE_TOO_EARLY", "Chưa đến giờ khởi hành.");
            case CANCELLATION_REASON_REQUIRED -> error(422, "CANCELLATION_REASON_REQUIRED", "Cần lý do hủy chuyến.");
        };
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiError> invalid() {
        return error(400, "INVALID_REQUEST", "Kiểm tra mã chuyến và trạng thái gửi lên.");
    }

    @ExceptionHandler(NoSuchElementException.class)
    ResponseEntity<ApiError> missing() {
        return error(404, "TRIP_NOT_FOUND", "Không tìm thấy chuyến xe.");
    }

    @ExceptionHandler(TripStatusChangeService.OperationConflict.class)
    ResponseEntity<ApiError> operationConflict() {
        return error(409, "OPERATION_CONFLICT", "Mã thao tác đã được dùng cho yêu cầu khác.");
    }

    @ExceptionHandler({DataAccessException.class, TripStatusChangeService.TripCancellationFailed.class})
    ResponseEntity<ApiError> unavailable() {
        return error(503, "TRIP_STATUS_UNAVAILABLE", "Chưa thể cập nhật trạng thái chuyến.");
    }

    private static ResponseEntity<ApiError> error(int status, String code, String message) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(new ApiError(code, message, List.of()));
    }

    private record Status(UUID tripId, TripStatus status) { }
    private record ApiError(String code, String message, List<FieldError> fieldErrors) { }
    private record FieldError(String field, String message) { }
}
