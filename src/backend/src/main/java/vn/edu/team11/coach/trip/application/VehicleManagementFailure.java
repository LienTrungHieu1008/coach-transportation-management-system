package vn.edu.team11.coach.trip.application;

public final class VehicleManagementFailure extends RuntimeException {
    public enum Code {
        INVALID_REQUEST(400),
        VEHICLE_NOT_FOUND(404),
        VEHICLE_LICENSE_PLATE_CONFLICT(409),
        VEHICLE_LAYOUT_IMMUTABLE(409),
        VEHICLE_REFERENCED(409),
        INVALID_VEHICLE_TEMPLATE(422);

        private final int status;

        Code(int status) {
            this.status = status;
        }

        public int status() {
            return status;
        }
    }

    private final Code code;
    private final String field;

    public VehicleManagementFailure(Code code, String field, String message) {
        super(message);
        this.code = code;
        this.field = field;
    }

    public Code code() {
        return code;
    }

    public String field() {
        return field;
    }
}
