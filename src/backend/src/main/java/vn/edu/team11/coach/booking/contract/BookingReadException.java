package vn.edu.team11.coach.booking.contract;

public final class BookingReadException extends RuntimeException {
    private final String code;

    public BookingReadException(String code) { super(code); this.code = code; }
    public BookingReadException(String code, Throwable cause) { super(code, cause); this.code = code; }
    public String code() { return code; }
}
