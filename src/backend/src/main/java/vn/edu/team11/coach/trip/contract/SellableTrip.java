package vn.edu.team11.coach.trip.contract;

import java.time.Instant;
import java.util.UUID;

public record SellableTrip(UUID tripId, String routeName, UUID fromStopId, String fromStopName,
                           UUID toStopId, String toStopName, Instant boardingTime,
                           Instant alightingTime, String vehicleType, long fareAmountVnd,
                           Instant bookingClosesAt) { }
