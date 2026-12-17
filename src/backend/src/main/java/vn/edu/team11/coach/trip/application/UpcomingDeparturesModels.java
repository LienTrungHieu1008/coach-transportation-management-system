package vn.edu.team11.coach.trip.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import vn.edu.team11.coach.trip.contract.TripStatus;

public final class UpcomingDeparturesModels {
    private UpcomingDeparturesModels() { }

    public record Filters(LocalDate fromDate, LocalDate toDate, UUID routeId, TripStatus status) { }
    public record Route(UUID routeId, String routeCode, String routeName) { }
    public record Vehicle(UUID vehicleId, String vehicleCode, String licensePlate) { }
    public record TripRow(UUID tripId, String tripCode, Route route, Instant firstStopDepartureTime, Vehicle vehicle,
                          TripStatus status) { }
    public record Item(UUID tripId, String tripCode, Route route, Instant firstStopDepartureTime,
                       Vehicle vehicle, TripStatus status, Long confirmedIssuedTicketCount,
                       Long checkedInTicketCount, boolean ticketStatisticsAvailable) { }
    public record Response(List<Item> items, Filters filters, Instant serverTime) { }
}
