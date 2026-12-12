package vn.edu.team11.coach.trip.contract;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PublicTripFacts(UUID tripId, TripStatus status, String routeName, String vehicleType,
                              List<Stop> stops, List<Fare> fares, Instant bookingClosesAt,
                              List<BookingReason> bookingReasons) {
    public PublicTripFacts {
        stops = List.copyOf(stops);
        fares = List.copyOf(fares);
        bookingReasons = List.copyOf(bookingReasons);
    }
    public record Stop(UUID id, String name, int index, Instant plannedArrivalTime,
                       Instant plannedDepartureTime) { }
    public record Fare(UUID fromStopId, UUID toStopId, long fareAmountVnd) { }
    public enum BookingReason { TRIP_NOT_SCHEDULED, BOOKING_CLOSED, ESSENTIAL_DATA_INCOMPLETE }
}
