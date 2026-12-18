package vn.edu.team11.coach.booking.contract;

/** Booking-owned signal that Ticket aggregates could not be retrieved or verified. */
public class BookingTicketRetrievalException extends RuntimeException {
    public BookingTicketRetrievalException(String message, Throwable cause) {
        super(message, cause);
    }
}
