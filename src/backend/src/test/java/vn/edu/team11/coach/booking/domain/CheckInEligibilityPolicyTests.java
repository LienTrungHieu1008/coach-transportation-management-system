package vn.edu.team11.coach.booking.domain;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import vn.edu.team11.coach.trip.contract.TripStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** UC-C01 / TC-53 and the eligibility rules of TC-38 (BR-S03-02, BR-S03-04). */
class CheckInEligibilityPolicyTests {
    private static final UUID TRIP = UUID.fromString("21000000-0000-4000-8000-000000000501");
    private static final UUID OTHER_TRIP = UUID.fromString("21000000-0000-4000-8000-000000000502");
    private static final UUID FIRST_STOP = UUID.fromString("21000000-0000-4000-8000-000000000101");
    private static final UUID MIDDLE_STOP = UUID.fromString("21000000-0000-4000-8000-000000000103");
    private static final UUID STAFF = UUID.fromString("5aaaaaaa-0000-4000-8000-000000000001");
    private final CheckInEligibilityPolicy policy = new CheckInEligibilityPolicy();

    @Test
    void validTicketOnConfirmedBookingOfScheduledTripIsEligibleForReviewAndSave() {
        var facts = facts(TicketStatus.Valid, BookingStatus.Confirmed, TripStatus.Scheduled, FIRST_STOP, 0);
        assertThat(policy.firstRejection(TRIP, facts, null)).isEmpty();
        assertThat(policy.firstRejection(TRIP, facts, FIRST_STOP)).isEmpty();
    }

    @Test
    void unknownTicketIsNotFound() {
        assertThat(policy.firstRejection(TRIP, null, null)).contains(CheckInRejection.TICKET_NOT_FOUND);
    }

    @Test
    void ticketOfAnotherTripIsRejectedBeforeAnyStatusIsRevealed() {
        var facts = facts(TicketStatus.CheckedIn, BookingStatus.Cancelled, TripStatus.Cancelled, FIRST_STOP, 0);
        assertThat(policy.firstRejection(OTHER_TRIP, facts, null)).contains(CheckInRejection.WRONG_TRIP);
    }

    @Test
    void alreadyCheckedInTicketCannotBeCheckedInTwice() {
        var facts = facts(TicketStatus.CheckedIn, BookingStatus.Confirmed, TripStatus.Scheduled, FIRST_STOP, 0);
        assertThat(policy.firstRejection(TRIP, facts, FIRST_STOP)).contains(CheckInRejection.ALREADY_CHECKED_IN);
    }

    @Test
    void cancelledTicketIsNotValid() {
        var facts = facts(TicketStatus.Cancelled, BookingStatus.Cancelled, TripStatus.Scheduled, FIRST_STOP, 0);
        assertThat(policy.firstRejection(TRIP, facts, null)).contains(CheckInRejection.TICKET_NOT_VALID);
    }

    @ParameterizedTest
    @EnumSource(value = BookingStatus.class, names = "Confirmed", mode = EnumSource.Mode.EXCLUDE)
    void validTicketStillNeedsConfirmedBookingEvenIfPaymentSucceeded(BookingStatus status) {
        var facts = facts(TicketStatus.Valid, status, TripStatus.Scheduled, FIRST_STOP, 0);
        assertThat(policy.firstRejection(TRIP, facts, null)).contains(CheckInRejection.BOOKING_NOT_CONFIRMED);
    }

    @ParameterizedTest
    @EnumSource(value = TripStatus.class, names = {"Cancelled", "Completed"})
    void cancelledOrCompletedTripsAreRejected(TripStatus status) {
        var facts = facts(TicketStatus.Valid, BookingStatus.Confirmed, status, MIDDLE_STOP, 2);
        assertThat(policy.firstRejection(TRIP, facts, null)).contains(CheckInRejection.TRIP_NOT_ACTIVE);
    }

    @ParameterizedTest
    @CsvSource({"0,FIRST_STOP_AFTER_DEPARTURE", "1,", "2,"})
    void departedTripAllowsOnlyIntermediateBoarding(int boardingIndex, CheckInRejection expected) {
        var stop = boardingIndex == 0 ? FIRST_STOP : MIDDLE_STOP;
        var facts = facts(TicketStatus.Valid, BookingStatus.Confirmed, TripStatus.Departed, stop, boardingIndex);
        assertThat(policy.firstRejection(TRIP, facts, stop)).isEqualTo(Optional.ofNullable(expected));
    }

    @Test
    void preSaveInvocationRejectsReviewedStopThatDiffersFromRecordedStop() {
        var facts = facts(TicketStatus.Valid, BookingStatus.Confirmed, TripStatus.Scheduled, MIDDLE_STOP, 2);
        assertThat(policy.firstRejection(TRIP, facts, null)).isEmpty();
        assertThat(policy.firstRejection(TRIP, facts, FIRST_STOP)).contains(CheckInRejection.BOARDING_STOP_MISMATCH);
    }

    @Test
    void checkedInFactsRequireAuditFields() {
        assertThatThrownBy(() -> new CheckInFacts(UUID.randomUUID(), "TK-1", TicketStatus.CheckedIn,
                UUID.randomUUID(), "BK-1", BookingStatus.Confirmed, TRIP, TripStatus.Scheduled, FIRST_STOP, 0,
                "A", MIDDLE_STOP, "C", Instant.EPOCH, "Name", "S01", null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static CheckInFacts facts(TicketStatus ticket, BookingStatus booking, TripStatus trip, UUID stop,
                                      int index) {
        boolean checkedIn = ticket == TicketStatus.CheckedIn;
        return new CheckInFacts(UUID.randomUUID(), "TK-1", ticket, UUID.randomUUID(), "BK-1", booking, TRIP, trip,
                stop, index, "Boarding", UUID.randomUUID(), "Alighting", Instant.parse("2026-12-02T01:00:00Z"),
                "Nguyễn Văn An", "S07", checkedIn ? Instant.parse("2026-12-02T00:50:00Z") : null,
                checkedIn ? STAFF : null);
    }
}
