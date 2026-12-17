package vn.edu.team11.coach.trip.contract;

import java.util.Objects;
import java.util.UUID;

public record TripHistoryKey(UUID tripId, UUID fromStopId, UUID toStopId) {
    public TripHistoryKey {
        Objects.requireNonNull(tripId, "tripId");
        Objects.requireNonNull(fromStopId, "fromStopId");
        Objects.requireNonNull(toStopId, "toStopId");
    }
}
