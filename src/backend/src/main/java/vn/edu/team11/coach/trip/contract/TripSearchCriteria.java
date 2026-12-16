package vn.edu.team11.coach.trip.contract;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

/** Optional times are inclusive Vietnam-local boarding times. */
public record TripSearchCriteria(UUID fromStopId, UUID toStopId, LocalDate boardingDate,
                                 LocalTime earliestBoardingTime, LocalTime latestBoardingTime,
                                 Long maxFareAmountVnd, String vehicleType) { }
