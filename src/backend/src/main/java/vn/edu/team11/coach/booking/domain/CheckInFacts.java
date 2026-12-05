package vn.edu.team11.coach.booking.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import vn.edu.team11.coach.trip.contract.TripStatus;

/**
 * Current Ticket, Booking and Trip facts that UC-C01 evaluates. Check-in fields are null until the
 * Ticket has been checked in.
 */
public record CheckInFacts(UUID ticketId, String ticketCode, TicketStatus ticketStatus,
                           UUID bookingId, String bookingReference, BookingStatus bookingStatus,
                           UUID tripId, TripStatus tripStatus,
                           UUID boardingStopId, int boardingStopIndex, String boardingStopName,
                           UUID alightingStopId, String alightingStopName, Instant plannedBoardingTime,
                           String travellerName, String seatCode,
                           Instant checkedInAt, UUID checkedInByStaffId) {
    public CheckInFacts {
        Objects.requireNonNull(ticketId, "ticketId");
        Objects.requireNonNull(ticketCode, "ticketCode");
        Objects.requireNonNull(ticketStatus, "ticketStatus");
        Objects.requireNonNull(bookingId, "bookingId");
        Objects.requireNonNull(bookingReference, "bookingReference");
        Objects.requireNonNull(bookingStatus, "bookingStatus");
        Objects.requireNonNull(tripId, "tripId");
        Objects.requireNonNull(tripStatus, "tripStatus");
        Objects.requireNonNull(boardingStopId, "boardingStopId");
        Objects.requireNonNull(alightingStopId, "alightingStopId");
        Objects.requireNonNull(plannedBoardingTime, "plannedBoardingTime");
        Objects.requireNonNull(travellerName, "travellerName");
        Objects.requireNonNull(seatCode, "seatCode");
        if (boardingStopIndex < 0) {
            throw new IllegalArgumentException("boardingStopIndex must be zero or positive");
        }
        if (ticketStatus == TicketStatus.CheckedIn && (checkedInAt == null || checkedInByStaffId == null)) {
            throw new IllegalArgumentException("Checked In ticket requires check-in time and Staff");
        }
    }
}
