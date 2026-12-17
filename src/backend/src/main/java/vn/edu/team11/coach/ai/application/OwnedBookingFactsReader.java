package vn.edu.team11.coach.ai.application;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;

import vn.edu.team11.coach.ai.domain.RequesterContext;

/**
 * Read-only boundary for UC-P12 A9 owned Booking facts.
 * Mirrors BookingQueryPort.getOwnedBookingFacts (CTMS-19) with zero PII
 * (no travellerName, email, phone, accountId, or payment gateway secrets).
 */
public interface OwnedBookingFactsReader {

    OwnedBookingFacts getOwnedBookingFacts(String bookingReference, RequesterContext requester);

    record SeatTicketFact(String seatLabel, String ticketStatus) {
        public SeatTicketFact {
            if (seatLabel == null || seatLabel.isBlank()) {
                throw new IllegalArgumentException("seatLabel must not be blank");
            }
            seatLabel = seatLabel.trim();
            ticketStatus = (ticketStatus == null || ticketStatus.isBlank()) ? null : ticketStatus.trim();
        }
    }

    record OwnedBookingFacts(
            String bookingReference,
            String routeName,
            String fromStopName,
            String toStopName,
            OffsetDateTime boardingTime,
            OffsetDateTime alightingTime,
            String bookingStatus,
            String paymentStatus,
            List<String> refundStatuses,
            List<String> reconciliationStatuses,
            List<SeatTicketFact> seats) {

        public OwnedBookingFacts {
            bookingReference = requireNonBlank(bookingReference, "bookingReference");
            routeName = requireNonBlank(routeName, "routeName");
            fromStopName = requireNonBlank(fromStopName, "fromStopName");
            toStopName = requireNonBlank(toStopName, "toStopName");
            Objects.requireNonNull(boardingTime, "boardingTime must not be null");
            Objects.requireNonNull(alightingTime, "alightingTime must not be null");
            bookingStatus = requireNonBlank(bookingStatus, "bookingStatus");
            paymentStatus = normalizeOptional(paymentStatus);
            refundStatuses = refundStatuses == null ? List.of() : List.copyOf(refundStatuses);
            reconciliationStatuses = reconciliationStatuses == null ? List.of() : List.copyOf(reconciliationStatuses);
            seats = seats == null ? List.of() : List.copyOf(seats);
        }

        private static String normalizeOptional(String value) {
            if (value == null) {
                return null;
            }
            String trimmed = value.trim();
            return trimmed.isEmpty() ? null : trimmed;
        }

        private static String requireNonBlank(String value, String field) {
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException(field + " must not be blank");
            }
            return value.trim();
        }
    }

    final class BookingAccessException extends RuntimeException {
        public enum Reason {
            LOGIN_REQUIRED,
            ACCESS_DENIED,
            BOOKING_INACCESSIBLE,
            INVALID_REFERENCE,
            UNAVAILABLE
        }

        private final Reason reason;

        public BookingAccessException(Reason reason, String message) {
            super(message);
            this.reason = Objects.requireNonNull(reason, "reason must not be null");
        }

        public BookingAccessException(Reason reason, String message, Throwable cause) {
            super(message, cause);
            this.reason = Objects.requireNonNull(reason, "reason must not be null");
        }

        public Reason reason() {
            return reason;
        }
    }
}
