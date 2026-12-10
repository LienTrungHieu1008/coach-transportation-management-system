package vn.edu.team11.coach.trip.domain;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public record VehicleLayoutTemplate(String templateCode, List<SeatPosition> seatPositions) {
    public VehicleLayoutTemplate {
        Objects.requireNonNull(templateCode, "templateCode");
        Objects.requireNonNull(seatPositions, "seatPositions");
        if (templateCode.isBlank()) {
            throw new IllegalArgumentException("Template code must not be blank");
        }

        seatPositions = List.copyOf(seatPositions);
        if (seatPositions.isEmpty()) {
            throw new IllegalArgumentException("Vehicle layout template must contain seats");
        }

        Set<String> seatCodes = new HashSet<>();
        Set<Coordinates> coordinates = new HashSet<>();
        for (SeatPosition seat : seatPositions) {
            if (!seatCodes.add(seat.seatCode())) {
                throw new IllegalArgumentException("Duplicate seat code: " + seat.seatCode());
            }
            if (!coordinates.add(new Coordinates(seat.deck(), seat.row(), seat.column()))) {
                throw new IllegalArgumentException("Duplicate seat coordinates");
            }
        }
    }

    public int capacity() {
        return seatPositions.size();
    }

    private record Coordinates(int deck, int row, int column) { }
}
