package vn.edu.team11.coach.booking.application;

import java.util.Objects;

/** One normalized S02 lookup value (BR-S02-01). */
public record StaffLookupKey(Kind kind, String value) {
    public enum Kind {
        BOOKING_REFERENCE,
        TICKET_CODE,
        CONTACT_PHONE
    }

    public StaffLookupKey {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(value, "value");
    }
}
