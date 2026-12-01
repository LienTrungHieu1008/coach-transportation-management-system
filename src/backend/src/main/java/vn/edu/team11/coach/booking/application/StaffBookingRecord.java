package vn.edu.team11.coach.booking.application;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import vn.edu.team11.coach.booking.domain.BookingStatus;

/**
 * Fields Staff may see in S02 (BR-S02-02). {@code paymentStatus} is the operational status of the
 * latest payment attempt, or null when the Booking has no attempt.
 */
public record StaffBookingRecord(UUID bookingId, String bookingReference, BookingStatus bookingStatus,
                                 String paymentStatus, String contactName, String contactPhone, UUID tripId,
                                 UUID boardingStopId, String boardingStopName,
                                 UUID alightingStopId, String alightingStopName, Instant plannedBoardingTime,
                                 List<TicketSummary> tickets) {
    public StaffBookingRecord {
        Objects.requireNonNull(bookingId, "bookingId");
        Objects.requireNonNull(bookingReference, "bookingReference");
        Objects.requireNonNull(bookingStatus, "bookingStatus");
        Objects.requireNonNull(contactName, "contactName");
        Objects.requireNonNull(contactPhone, "contactPhone");
        Objects.requireNonNull(tripId, "tripId");
        Objects.requireNonNull(boardingStopId, "boardingStopId");
        Objects.requireNonNull(alightingStopId, "alightingStopId");
        Objects.requireNonNull(plannedBoardingTime, "plannedBoardingTime");
        tickets = List.copyOf(Objects.requireNonNull(tickets, "tickets"));
    }
}
