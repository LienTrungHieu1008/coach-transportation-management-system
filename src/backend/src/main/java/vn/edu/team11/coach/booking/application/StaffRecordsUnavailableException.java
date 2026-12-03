package vn.edu.team11.coach.booking.application;

/** Records could not be read or written; no current data or successful check-in may be claimed. */
public class StaffRecordsUnavailableException extends RuntimeException {
    public StaffRecordsUnavailableException(String message) {
        super(message);
    }

    public StaffRecordsUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
