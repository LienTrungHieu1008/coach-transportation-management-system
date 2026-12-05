package vn.edu.team11.coach.trip.domain;

import java.util.Objects;
import java.util.UUID;

public record PhysicalSeat(UUID physicalSeatId, UUID vehicleId, String seatCode,
                           int deck, int row, int column) {
    public PhysicalSeat {
        Objects.requireNonNull(physicalSeatId, "physicalSeatId");
        Objects.requireNonNull(vehicleId, "vehicleId");
        Objects.requireNonNull(seatCode, "seatCode");
        if (seatCode.isBlank()) {
            throw new IllegalArgumentException("Seat code must not be blank");
        }
        if (deck < 0 || row < 0 || column < 0) {
            throw new IllegalArgumentException("Seat coordinates must be non-negative");
        }
    }

    SeatPosition position() {
        return new SeatPosition(seatCode, deck, row, column);
    }
}
