package vn.edu.team11.coach.trip.contract;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record NewSaleTripFacts(UUID tripId, UUID vehicleId, UUID seatLayoutId,
        UUID fromStopId, UUID toStopId, int fromStopIndex, int toStopIndex,
        List<UUID> selectedSeatIds, TripStatus status, Instant bookingClosesAt,
        long segmentFareAmountVnd, Instant asOf, Instant boardingTime,
        Instant alightingTime, List<SelectedSeatFacts> selectedSeats) {
    public NewSaleTripFacts {
        Objects.requireNonNull(tripId);
        Objects.requireNonNull(vehicleId);
        Objects.requireNonNull(seatLayoutId);
        Objects.requireNonNull(fromStopId);
        Objects.requireNonNull(toStopId);
        selectedSeatIds = List.copyOf(selectedSeatIds);
        Objects.requireNonNull(status);
        Objects.requireNonNull(bookingClosesAt);
        Objects.requireNonNull(asOf);
        Objects.requireNonNull(boardingTime);
        Objects.requireNonNull(alightingTime);
        selectedSeats = List.copyOf(selectedSeats);
        if (!selectedSeatIds.equals(selectedSeats.stream().map(SelectedSeatFacts::physicalSeatId).toList())) {
            throw new IllegalArgumentException("Selected seat facts must match selected seat IDs in order");
        }
        if (fromStopIndex < 0 || toStopIndex <= fromStopIndex || segmentFareAmountVnd < 0) {
            throw new IllegalArgumentException("Invalid verified sale facts");
        }
    }
}
