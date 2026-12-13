package vn.edu.team11.coach.trip.contract;

import java.time.Instant;
import java.util.UUID;

/** Booking owns querying and populating these facts; caller already holds the Trip lock. */
public interface BookingTripGuardPort {
    ProtectedAllocationFacts getProtectedAllocations(UUID tripId, Instant asOf);

    /** History includes Cancelled and Expired Bookings, even without an effective allocation. */
    record ProtectedAllocationFacts(boolean hasBookingHistory, boolean protectedByAllocation, long confirmedCount,
            long effectiveHoldCount) { }
}
