package vn.edu.team11.coach.booking.domain;

public final class BookingProblem extends RuntimeException {
    private final String code;

    public BookingProblem(String code) {
        super(code);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
