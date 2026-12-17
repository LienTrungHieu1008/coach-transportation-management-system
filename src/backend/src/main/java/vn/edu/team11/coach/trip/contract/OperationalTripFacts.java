package vn.edu.team11.coach.trip.contract;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Current operational Trip facts for Staff lookup and check-in (S02/S03/C01).
 * Independent of P07/P08 sales eligibility and Route/Stop/Vehicle active flags.
 */
public record OperationalTripFacts(
        UUID tripId,
        TripStatus status,
        List<Stop> stops
) {
    public OperationalTripFacts {
        Objects.requireNonNull(tripId, "tripId");
        Objects.requireNonNull(status, "status");
        stops = List.copyOf(Objects.requireNonNull(stops, "stops"));
    }

    public record Stop(
            UUID stopId,
            int index,
            String stopName,
            Instant plannedArrivalTime,
            Instant plannedDepartureTime
    ) {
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
