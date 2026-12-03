package vn.edu.team11.coach.booking.domain;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * UC-C01 Validate Ticket for Check-in (BR-S03-01..05, BR-C01-01..02). Side-effect free: it only
 * returns the first failure reason, or empty when the Ticket is Eligible.
 */
public final class CheckInEligibilityPolicy {
    /**
     * @param selectedTripId        Trip chosen by Staff in S03 step 1
     * @param facts                 current facts, or null when no Ticket matches the code
     * @param reviewedBoardingStopId null for the first (review) invocation; the Stop Staff reviewed for
     *                              the pre-save invocation
     */
    public Optional<CheckInRejection> firstRejection(UUID selectedTripId, CheckInFacts facts,
                                                     UUID reviewedBoardingStopId) {
        Objects.requireNonNull(selectedTripId, "selectedTripId");
        if (facts == null) {
            return Optional.of(CheckInRejection.TICKET_NOT_FOUND);
        }
        if (!selectedTripId.equals(facts.tripId())) {
            return Optional.of(CheckInRejection.WRONG_TRIP);
        }
        if (facts.ticketStatus() == TicketStatus.CheckedIn) {
            return Optional.of(CheckInRejection.ALREADY_CHECKED_IN);
        }
        if (facts.ticketStatus() != TicketStatus.Valid) {
            return Optional.of(CheckInRejection.TICKET_NOT_VALID);
        }
        if (facts.bookingStatus() != BookingStatus.Confirmed) {
            return Optional.of(CheckInRejection.BOOKING_NOT_CONFIRMED);
        }
        switch (facts.tripStatus()) {
            case Cancelled, Completed -> {
                return Optional.of(CheckInRejection.TRIP_NOT_ACTIVE);
            }
            case Departed -> {
                if (facts.boardingStopIndex() == 0) {
                    return Optional.of(CheckInRejection.FIRST_STOP_AFTER_DEPARTURE);
                }
            }
            case Scheduled -> {
                // Eligible state; boarding at any recorded Stop is allowed.
            }
        }
        if (reviewedBoardingStopId != null && !reviewedBoardingStopId.equals(facts.boardingStopId())) {
            return Optional.of(CheckInRejection.BOARDING_STOP_MISMATCH);
        }
        return Optional.empty();
    }
}
