package vn.edu.team11.coach.trip.contract;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record ExistingTripFacts(UUID tripId, UUID vehicleId, TripStatus status,
        List<Stop> stops, Instant asOf) {
    public ExistingTripFacts {
        Objects.requireNonNull(tripId);
        Objects.requireNonNull(vehicleId);
        Objects.requireNonNull(status);
        stops = List.copyOf(stops);
        Objects.requireNonNull(asOf);
    }

    public record Stop(UUID stopId, int index, String stopName, Instant plannedArrivalTime,
            Instant plannedDepartureTime) {
        public Stop {
            Objects.requireNonNull(stopId, "stopId");
            if (index < 0) {
                throw new IllegalArgumentException("Stop index must be nonnegative");
            }
            if (stopName == null || stopName.isBlank()) {
                throw new IllegalArgumentException("Stop name is required");
            }
        }
    }
}
