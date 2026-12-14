package vn.edu.team11.coach.trip.contract;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Write coordination contract. Every method joins the caller's READ COMMITTED write transaction.
 */
public interface TripOperationsPort {
    UUID discoverAssignedVehicleId(UUID tripId);
    void lockVehicle(UUID vehicleId);
    void lockTrip(UUID tripId);
    NewSaleTripFacts verifyNewSaleAfterLocks(UUID tripId, UUID expectedVehicleId,
            UUID fromStopId, UUID toStopId, List<UUID> selectedSeatIds, Instant asOf);
    /**
     * Existing-Booking access requires the Booking owner to independently verify Booking
     * ownership and authorization first. Trip does not perform that authorization.
     */
    ExistingTripFacts readExistingBookingTripAfterLock(UUID tripId, Instant asOf);
}
