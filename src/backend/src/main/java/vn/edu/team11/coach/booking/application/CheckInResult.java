package vn.edu.team11.coach.booking.application;

import java.time.Instant;
import java.util.UUID;

/** Successful S03 write for exactly one Ticket. */
public record CheckInResult(String ticketCode, String bookingReference, UUID tripId, Instant checkedInAt,
                            UUID checkedInByStaffId) {
}
