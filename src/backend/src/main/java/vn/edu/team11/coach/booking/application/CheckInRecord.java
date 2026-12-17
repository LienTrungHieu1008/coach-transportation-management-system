package vn.edu.team11.coach.booking.application;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Audit fields stored with one check-in (BR-S03-03; SAD TicketLifecycleService audit). */
public record CheckInRecord(UUID ticketId, UUID bookingId, UUID tripId, UUID boardingStopId,
                            UUID staffAccountId, Instant checkedInAt) {
    public CheckInRecord {
        Objects.requireNonNull(ticketId, "ticketId");
        Objects.requireNonNull(bookingId, "bookingId");
        Objects.requireNonNull(tripId, "tripId");
        Objects.requireNonNull(boardingStopId, "boardingStopId");
        Objects.requireNonNull(staffAccountId, "staffAccountId");
        Objects.requireNonNull(checkedInAt, "checkedInAt");
    }
}
