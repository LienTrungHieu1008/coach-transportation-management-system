package vn.edu.team11.coach.booking.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public final class CancellationPolicy {
    private CancellationPolicy() {}

    public static long passengerRefund(long paidFare) {
        if (paidFare < 0) throw new IllegalArgumentException("Paid fare must be nonnegative");
        return (paidFare / 10) * 9 + (9 * (paidFare % 10) + 5) / 10;
    }

    public static List<String> reasons(BookingStatus status, Instant expiresAt, Instant boardingTime,
                                       boolean checkedIn, Instant asOf) {
        if (status == BookingStatus.Cancelled) return List.of("ALREADY_CANCELLED");
        if (status == BookingStatus.Expired || (status == BookingStatus.Pending && !asOf.isBefore(expiresAt)))
            return List.of("BOOKING_EXPIRED");
        var reasons = new ArrayList<String>();
        if (status == BookingStatus.Confirmed) {
            if (asOf.isAfter(boardingTime.minus(Duration.ofHours(12)))) reasons.add("CANCELLATION_CUTOFF_PASSED");
            if (checkedIn) reasons.add("TICKET_ALREADY_CHECKED_IN");
        }
        return List.copyOf(reasons);
    }
}
