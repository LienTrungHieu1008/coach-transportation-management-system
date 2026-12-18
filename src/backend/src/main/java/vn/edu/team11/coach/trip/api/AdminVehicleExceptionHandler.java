package vn.edu.team11.coach.trip.api;

import java.sql.SQLException;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import vn.edu.team11.coach.trip.application.VehicleManagementFailure;

import static vn.edu.team11.coach.trip.application.VehicleManagementFailure.Code.*;

@RestControllerAdvice(assignableTypes = AdminVehicleController.class)
public class AdminVehicleExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(AdminVehicleExceptionHandler.class);

    @ExceptionHandler(VehicleManagementFailure.class)
    public ResponseEntity<ApiError> vehicleFailure(VehicleManagementFailure failure) {
        return error(failure.code().status(), failure.code().name(), failure.getMessage(), failure.field());
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiError> accessDenied() {
        return error(403, "ACCESS_DENIED", "Request is not permitted.", null);
    }

    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<ApiError> duplicate(DuplicateKeyException failure) {
        // The database also enforces uniqueness when two canonical writes race.
        if (failure.getMostSpecificCause() instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
            String constraintLine = sql.getMessage().lines().findFirst().orElse("");
            if (constraintLine.contains("\"vehicle_license_plate_uk\"")) {
                return vehicleFailure(new VehicleManagementFailure(VEHICLE_LICENSE_PLATE_CONFLICT,
                        "licensePlate", "A Vehicle with this license plate already exists."));
            }
            if (constraintLine.contains("\"vehicle_code_uk\"")) {
                return vehicleFailure(new VehicleManagementFailure(INVALID_REQUEST,
                        "vehicleCode", "A Vehicle with this code already exists."));
            }
        }
        return unexpected(failure);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> unexpected(Exception failure) {
        LOG.error("Unexpected A01 request failure", failure);
        return error(500, "INTERNAL_ERROR", "The request could not be completed.", null);
    }

    private static ResponseEntity<ApiError> error(int status, String code, String message, String field) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(new ApiError(code, message, field == null ? List.of() : List.of(new FieldError(field, message))));
    }

    public record ApiError(String code, String message, List<FieldError> fieldErrors) { }
    public record FieldError(String field, String message) { }
}
