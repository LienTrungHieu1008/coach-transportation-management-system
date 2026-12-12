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

    public record Stop(UUID stopId, int index, Instant plannedArrivalTime,
            Instant plannedDepartureTime) { }
}
