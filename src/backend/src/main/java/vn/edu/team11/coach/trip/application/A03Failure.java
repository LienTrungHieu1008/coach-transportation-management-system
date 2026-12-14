package vn.edu.team11.coach.trip.application;

public final class A03Failure extends RuntimeException {
    private final int status;
    private final String code;
    private final String field;

    public A03Failure(int status, String code, String field, String message) {
        super(message);
        this.status = status;
        this.code = code;
        this.field = field;
    }

    public int status() { return status; }
    public String code() { return code; }
    public String field() { return field; }
}
