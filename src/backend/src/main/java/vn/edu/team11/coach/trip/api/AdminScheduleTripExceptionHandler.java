package vn.edu.team11.coach.trip.api;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import vn.edu.team11.coach.trip.application.A03Failure;

@RestControllerAdvice(assignableTypes = AdminScheduleTripController.class)
public class AdminScheduleTripExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(AdminScheduleTripExceptionHandler.class);

    @ExceptionHandler(A03Failure.class)
    public ResponseEntity<ApiError> failure(A03Failure failure) {
        return ResponseEntity.status(failure.status()).body(new ApiError(failure.code(), failure.getMessage(),
                failure.field() == null ? List.of() : List.of(new FieldError(failure.field(), failure.getMessage()))));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> invalidBody() {
        return ResponseEntity.badRequest().body(new ApiError("INVALID_JSON", "Send valid JSON fields.", List.of()));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> invalidPath() {
        return ResponseEntity.badRequest().body(new ApiError("INVALID_PATH", "Provide a valid identifier.", List.of()));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiError> methodNotAllowed() {
        return ResponseEntity.status(405).body(new ApiError("METHOD_NOT_ALLOWED", "HTTP method is not supported.", List.of()));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiError> unsupportedMediaType() {
        return ResponseEntity.status(415).body(new ApiError("UNSUPPORTED_MEDIA_TYPE", "Content-Type is not supported.", List.of()));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiError> denied() {
        return ResponseEntity.status(403).body(new ApiError("ACCESS_DENIED", "Administrator authority is required.", List.of()));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiError> integrity(DataIntegrityViolationException failure) {
        LOG.warn("A03 database constraint rejected a write", failure);
        return ResponseEntity.status(409).body(new ApiError("A03_CONFLICT", "A03 data conflicts with current records.", List.of()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> unexpected(Exception failure) {
        LOG.error("Unexpected A03 failure", failure);
        return ResponseEntity.status(500).body(new ApiError("INTERNAL_ERROR", "The request could not be completed.", List.of()));
    }

    public record FieldError(String field, String message) { }
    public record ApiError(String code, String message, List<FieldError> fieldErrors) { }
}
