package vn.edu.team11.coach.booking.application;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import vn.edu.team11.coach.booking.domain.BookingStatus;

/**
 * Fields Staff may see in S02 (BR-S02-02). {@code paymentStatus} is the P09 payment summary
 * (Succeeded/Unknown/Pending/Failed/Cancelled), or null when the Booking has no attempt.
 * {@code contactName}/{@code contactPhone} are the P08 Booking snapshot and are null only for Bookings
 * created before P08 (V8 legacy rows). {@code plannedBoardingTime} is the Trip's current operational
 * departure time at the boarding Stop (decision A, PR #27, 15/12/2026), not the Booking snapshot.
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
        Objects.requireNonNull(tripId, "tripId");
        Objects.requireNonNull(boardingStopId, "boardingStopId");
        Objects.requireNonNull(alightingStopId, "alightingStopId");
        Objects.requireNonNull(plannedBoardingTime, "plannedBoardingTime");
        tickets = List.copyOf(Objects.requireNonNull(tickets, "tickets"));
    }
}
