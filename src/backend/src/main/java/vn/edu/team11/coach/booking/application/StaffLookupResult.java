package vn.edu.team11.coach.booking.application;

import java.util.List;

/** Ordered S02 matches; {@code truncated} means more than the returned maximum matched. */
public record StaffLookupResult(List<StaffBookingRecord> items, boolean truncated) {
    public StaffLookupResult {
        items = List.copyOf(items);
    }
}
