package vn.edu.team11.coach.trip.application;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class A03Models {
    private A03Models() { }

    public record ScheduleInput(UUID routeId, LocalDate startDate, LocalDate endDate,
                                Set<DayOfWeek> operatingDays, LocalTime firstDepartureTime) { }
    public record ScheduleView(UUID scheduleId, UUID routeId, LocalDate startDate, LocalDate endDate,
                               Set<DayOfWeek> operatingDays, LocalTime firstDepartureTime, boolean retired) { }
    public record StopTiming(UUID stopId, Long arrivalOffsetMinutes, Long departureOffsetMinutes) { }
    public record LegFare(UUID fromStopId, UUID toStopId, Long amountVnd) { }
    public record GenerationInput(UUID scheduleId, UUID vehicleId, LocalDate startDate, LocalDate endDate,
                                  List<StopTiming> stops, List<LegFare> fares) { }
    public record TripStopView(UUID stopId, int stopOrder, Instant arrival, Instant departure) { }
    public record TripView(UUID tripId, String tripCode, UUID scheduleId, UUID routeId, UUID vehicleId,
                           LocalDate departureDate, String status, List<TripStopView> stops,
                           List<LegFare> fares) { }
    public record GenerationPreview(List<LocalDate> departureDates, UUID scheduleId, UUID vehicleId,
                                    List<TripStopView> sampleStops, List<LegFare> fares) { }
    public record TripUpdate(UUID routeId, UUID vehicleId, LocalTime firstDepartureTime,
                             List<StopTiming> stops, List<LegFare> fares) { }
}
