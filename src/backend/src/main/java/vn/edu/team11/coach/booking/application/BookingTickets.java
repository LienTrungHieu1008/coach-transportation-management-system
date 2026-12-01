package vn.edu.team11.coach.booking.application;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Tickets of one Booking for UC-S03 A7; Staff must still select one Ticket explicitly. */
public record BookingTickets(UUID bookingId, String bookingReference, UUID tripId, List<TicketSummary> tickets) {
    public BookingTickets {
        Objects.requireNonNull(bookingId, "bookingId");
        Objects.requireNonNull(bookingReference, "bookingReference");
        Objects.requireNonNull(tripId, "tripId");
        tickets = List.copyOf(Objects.requireNonNull(tickets, "tickets"));
    }
}
