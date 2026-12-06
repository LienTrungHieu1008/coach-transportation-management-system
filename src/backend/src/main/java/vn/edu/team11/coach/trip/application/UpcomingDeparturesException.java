package vn.edu.team11.coach.trip.application;

import java.util.List;

public class UpcomingDeparturesException extends RuntimeException {
    private final int status;
    private final String code;
    private final List<FieldError> fieldErrors;

    private UpcomingDeparturesException(int status, String code, String message, List<FieldError> fields, Throwable cause) {
        super(message, cause);
        this.status = status;
        this.code = code;
        this.fieldErrors = List.copyOf(fields);
    }

    public static UpcomingDeparturesException invalid(String field) {
        return new UpcomingDeparturesException(400, "INVALID_REQUEST", "Request parameters are invalid.",
                List.of(new FieldError(field, "Supply one valid value.")), null);
    }

    public static UpcomingDeparturesException range() {
        return new UpcomingDeparturesException(422, "INVALID_DATE_RANGE", "Choose a date range no longer than seven days.",
                List.of(new FieldError("toDate", "The selected range must not exceed seven inclusive calendar dates.")), null);
    }

    public static UpcomingDeparturesException unavailable(Throwable cause) {
        return new UpcomingDeparturesException(503, "TRIP_DATA_UNAVAILABLE",
                "Departure information could not be verified. Please retry.", List.of(), cause);
    }

    public int status() { return status; }
    public String code() { return code; }
    public List<FieldError> fieldErrors() { return fieldErrors; }
    public record FieldError(String field, String message) { }
}
