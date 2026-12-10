package vn.edu.team11.coach.trip.domain;

import java.util.Objects;

public record SeatPosition(String seatCode, int deck, int row, int column) {
    public SeatPosition {
        Objects.requireNonNull(seatCode, "seatCode");
        if (seatCode.isBlank()) {
            throw new IllegalArgumentException("Seat code must not be blank");
        }
        if (deck < 0 || row < 0 || column < 0) {
            throw new IllegalArgumentException("Seat coordinates must be non-negative");
        }
    }
}
