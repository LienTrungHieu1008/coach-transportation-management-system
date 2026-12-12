package vn.edu.team11.coach.trip.contract;

import java.time.Instant;
import java.util.UUID;

/** Booking-owned implementation; caller already holds the Trip lock. */
public interface BookingTripGuardPort {
    ProtectedAllocationFacts getProtectedAllocations(UUID tripId, Instant asOf);

    record ProtectedAllocationFacts(boolean protectedByAllocation, long confirmedCount,
            long effectiveHoldCount) { }
}
