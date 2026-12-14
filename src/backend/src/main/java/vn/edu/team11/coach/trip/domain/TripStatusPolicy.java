package vn.edu.team11.coach.trip.domain;

import java.time.Instant;

import vn.edu.team11.coach.trip.contract.TripStatus;

import static vn.edu.team11.coach.trip.contract.TripStatus.*;

public final class TripStatusPolicy {
    public enum Decision {
        ALLOWED,
        STATUS_CHANGED,
        OPERATION_CONFLICT,
        INVALID_TRANSITION,
        INVALID_DEPARTURE_DATA,
        DEPARTURE_TOO_EARLY,
        CANCELLATION_REASON_REQUIRED
    }

    private TripStatusPolicy() { }

    public static Decision evaluate(TripStatus current, TripStatus reviewed, TripStatus next,
                                    boolean validAssignment, Instant firstStopDeparture, Instant now,
                                    String cancellationReason) {
        if (current != reviewed) {
            return Decision.STATUS_CHANGED;
        }

        boolean permittedTransition = switch (current) {
            case Scheduled -> next == Departed || next == Cancelled;
            case Departed -> next == Completed;
            case Completed, Cancelled -> false;
        };
        if (!permittedTransition) {
            return Decision.INVALID_TRANSITION;
        }

        if (next == Departed) {
            if (!validAssignment || firstStopDeparture == null) {
                return Decision.INVALID_DEPARTURE_DATA;
            }
            if (now.isBefore(firstStopDeparture)) {
                return Decision.DEPARTURE_TOO_EARLY;
            }
        }
        if (next == Cancelled && (cancellationReason == null || cancellationReason.isBlank())) {
            return Decision.CANCELLATION_REASON_REQUIRED;
        }
        return Decision.ALLOWED;
    }
}
