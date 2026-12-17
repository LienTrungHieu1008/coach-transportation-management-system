package vn.edu.team11.coach.ai.infrastructure;

import java.util.regex.Pattern;

import vn.edu.team11.coach.ai.application.OwnedBookingFactsReader;
import vn.edu.team11.coach.ai.domain.RequesterContext;

/**
 * Default fallback adapter when BookingQueryPort (CTMS-19) is not yet wired in the application context.
 * Enforces authentication, Passenger role, and reference validation, then signals UNAVAILABLE (UC-P12 A7)
 * rather than reading Booking tables directly or fabricating booking state.
 */
public final class UnavailableOwnedBookingFactsReader implements OwnedBookingFactsReader {
    private static final Pattern BOOKING_REF_PATTERN = Pattern.compile("^[A-Za-z0-9-]{1,64}$");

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
        if (bookingReference == null || !BOOKING_REF_PATTERN.matcher(bookingReference.trim()).matches()) {
            throw new BookingAccessException(
                    BookingAccessException.Reason.INVALID_REFERENCE,
                    "Booking reference format is invalid.");
        }
        throw new BookingAccessException(
                BookingAccessException.Reason.UNAVAILABLE,
                "BookingQueryPort is not available in this build.");
    }
}
