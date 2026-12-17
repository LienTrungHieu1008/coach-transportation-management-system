package vn.edu.team11.coach.ai.infrastructure;

import java.util.List;
import java.util.Objects;

import vn.edu.team11.coach.ai.application.OwnedBookingFactsReader;
import vn.edu.team11.coach.ai.domain.RequesterContext;
import vn.edu.team11.coach.booking.contract.BookingQueryPort;
import vn.edu.team11.coach.booking.contract.BookingReadException;

/**
 * Production adapter bridging UC-P12 A9 to BookingQueryPort.getOwnedBookingFacts (CTMS-19 / PR #40).
 * Builds Requester strictly from server-side RequesterContext, maps Journey to display fields,
 * preserves nullable paymentStatus/ticketStatus, and maps missing/non-owned bookings to 404.
 */
public final class BookingQueryPortAdapter implements OwnedBookingFactsReader {
    private final BookingQueryPort bookingQueryPort;

    public BookingQueryPortAdapter(BookingQueryPort bookingQueryPort) {
        this.bookingQueryPort = Objects.requireNonNull(bookingQueryPort, "bookingQueryPort must not be null");
    }

    @Override
    public OwnedBookingFacts getOwnedBookingFacts(String bookingReference, RequesterContext requester) {
        if (requester == null || !requester.authenticated() || requester.accountId() == null) {
            throw new BookingAccessException(
                    BookingAccessException.Reason.LOGIN_REQUIRED,
                    "Passenger login is required.");
        }
        if (!requester.isAuthenticatedPassenger()) {
            throw new BookingAccessException(
                    BookingAccessException.Reason.ACCESS_DENIED,
                    "Only Passenger accounts can query owned bookings.");
        }

        BookingQueryPort.Requester portRequester = new BookingQueryPort.Requester(
                requester.accountId(),
                requester.role());

        BookingQueryPort.OwnedBookingFacts raw;
        try {
            raw = bookingQueryPort.getOwnedBookingFacts(bookingReference, portRequester);
        } catch (BookingReadException ex) {
            throw mapBookingReadException(ex);
        }

        if (raw == null || raw.journey() == null) {
            throw new BookingAccessException(
                    BookingAccessException.Reason.UNAVAILABLE,
                    "BookingQueryPort returned incomplete booking facts.");
        }

        List<SeatTicketFact> seats = raw.seats() == null
                ? List.of()
                : raw.seats().stream()
                        .map(seat -> new SeatTicketFact(seat.label(), seat.ticketStatus()))
                        .toList();

        return new OwnedBookingFacts(
                raw.bookingReference(),
                raw.journey().routeName(),
                raw.journey().fromStopName(),
                raw.journey().toStopName(),
                raw.boardingTime(),
                raw.alightingTime(),
                raw.bookingStatus(),
                raw.paymentStatus(),
                raw.refundStatuses(),
                raw.reconciliationStatuses(),
                seats);
    }

    private static BookingAccessException mapBookingReadException(BookingReadException ex) {
        String code = ex.code() == null ? "" : ex.code().trim();
        return switch (code) {
            case "LOGIN_REQUIRED" -> new BookingAccessException(
                    BookingAccessException.Reason.LOGIN_REQUIRED,
                    "Passenger login is required.",
                    ex);
            case "ACCESS_DENIED" -> new BookingAccessException(
                    BookingAccessException.Reason.ACCESS_DENIED,
                    "Only Passenger accounts can query owned bookings.",
                    ex);
            case "BOOKING_INACCESSIBLE" -> new BookingAccessException(
                    BookingAccessException.Reason.BOOKING_INACCESSIBLE,
                    "Booking is missing or not owned by requester.",
                    ex);
            case "INVALID_REQUEST" -> new BookingAccessException(
                    BookingAccessException.Reason.INVALID_REFERENCE,
                    "Booking reference is invalid.",
                    ex);
            default -> new BookingAccessException(
                    BookingAccessException.Reason.UNAVAILABLE,
                    "Booking data is currently unavailable: " + code,
                    ex);
        };
    }
}
