package vn.edu.team11.coach.trip.contract;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Trip sale facts and write coordination. Preview joins the caller's read-only
 * REPEATABLE READ transaction; all other methods require a READ COMMITTED write transaction.
 */
public interface TripOperationsPort {
    NewSaleTripFacts readNewSalePreview(UUID tripId, UUID fromStopId, UUID toStopId,
            List<UUID> selectedSeatIds, Instant asOf);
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
