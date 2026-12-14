package vn.edu.team11.coach.trip.contract;

import java.util.Objects;

public final class TripOperationsException extends RuntimeException {
    private final TripOperationsErrorCode code;

    public TripOperationsException(TripOperationsErrorCode code, String message) {
        super(message);
        this.code = Objects.requireNonNull(code);
    }

    public TripOperationsException(TripOperationsErrorCode code, String message, Throwable cause) {
        super(message, cause);
        this.code = Objects.requireNonNull(code);
    }

    public TripOperationsErrorCode getCode() { return code; }
}
