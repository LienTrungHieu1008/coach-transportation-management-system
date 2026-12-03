package vn.edu.team11.coach.booking.application;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import vn.edu.team11.coach.booking.domain.CheckInRejection;
import vn.edu.team11.coach.booking.domain.TicketStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static vn.edu.team11.coach.booking.application.StaffTicketFixture.STOP_0;
import static vn.edu.team11.coach.booking.application.StaffTicketFixture.STOP_1;
import static vn.edu.team11.coach.booking.application.StaffTicketFixture.STOP_2;
import static vn.edu.team11.coach.booking.application.StaffTicketFixture.TRIP_DEPARTED;
import static vn.edu.team11.coach.booking.application.StaffTicketFixture.TRIP_SCHEDULED;

/** UC-S03 with included UC-C01: TC-37, TC-38, TC-39 and TC-53 against fixture Tickets. */
class TicketCheckInServiceTests {
    private static final Instant NOW = Instant.parse("2026-12-02T00:55:12.123456789Z");
    private static final UUID STAFF = UUID.fromString("5aaaaaaa-0000-4000-8000-000000000001");
    private StaffTicketFixture fixture;
    private TicketCheckInService service;

    @BeforeEach
    void setUp() {
        fixture = new StaffTicketFixture();
        var beans = new DefaultListableBeanFactory();
        beans.registerSingleton("staffTicketRecords", fixture);
        service = new TicketCheckInService(beans.getBeanProvider(StaffTicketRecords.class),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void reviewReturnsRecordedStopAndTravellerWithoutWriting() {
        var facts = service.validate(TRIP_SCHEDULED, "TK-VALID-0001");

        assertThat(facts.boardingStopId()).isEqualTo(STOP_1);
        assertThat(facts.boardingStopName()).isEqualTo("Bến xe Phủ Lý");
        assertThat(facts.travellerName()).isEqualTo("Nguyễn Văn An");
        assertThat(facts.seatCode()).isEqualTo("S07");
        assertThat(fixture.writeAttempts()).isZero();
        assertThat(fixture.ticket("TK-VALID-0001").ticketStatus()).isEqualTo(TicketStatus.Valid);
    }

    @Test
    void confirmedCheckInChangesOnlySelectedTicketAndStoresAudit() {
        var result = service.checkIn(TRIP_SCHEDULED, "TK-VALID-0001", STOP_1, STAFF);

        assertThat(result.checkedInAt()).isEqualTo(Instant.parse("2026-12-02T00:55:12.123456Z"));
        assertThat(result.checkedInByStaffId()).isEqualTo(STAFF);
        assertThat(result.bookingReference()).isEqualTo("BK-PA5A01");
        var ticket = fixture.ticket("TK-VALID-0001");
        assertThat(ticket.ticketStatus()).isEqualTo(TicketStatus.CheckedIn);
        assertThat(ticket.checkedInByStaffId()).isEqualTo(STAFF);
        assertThat(fixture.ticket("TK-VALID-0002").ticketStatus()).isEqualTo(TicketStatus.Valid);
        assertThat(fixture.audits()).singleElement().satisfies(audit -> {
            assertThat(audit.ticketId()).isEqualTo(ticket.ticketId());
            assertThat(audit.bookingId()).isEqualTo(ticket.bookingId());
            assertThat(audit.tripId()).isEqualTo(TRIP_SCHEDULED);
            assertThat(audit.boardingStopId()).isEqualTo(STOP_1);
            assertThat(audit.staffAccountId()).isEqualTo(STAFF);
        });
    }

    @ParameterizedTest
    @CsvSource({
            "TK-UNKNOWN-01, TICKET_NOT_FOUND",
            "TK-OTHER-0001, WRONG_TRIP",
            "TK-CHECKED-0001, ALREADY_CHECKED_IN",
            "TK-CANCEL-0001, TICKET_NOT_VALID",
            "TK-PENDING-0001, BOOKING_NOT_CONFIRMED"})
    void ineligibleTicketsAreRejectedAtReviewAndSaveWithoutWriting(String code, CheckInRejection reason) {
        assertRejected(() -> service.validate(TRIP_SCHEDULED, code), reason);
        assertRejected(() -> service.checkIn(TRIP_SCHEDULED, code, STOP_0, STAFF), reason);
        assertThat(fixture.audits()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            "31000000-0000-4000-8000-000000000602, TK-TRIPCXL-01",
            "31000000-0000-4000-8000-000000000603, TK-COMPLETED-01"})
    void cancelledAndCompletedTripsAreRejected(UUID trip, String code) {
        assertRejected(() -> service.validate(trip, code), CheckInRejection.TRIP_NOT_ACTIVE);
        assertThat(fixture.audits()).isEmpty();
    }

    @Test
    void departedTripAcceptsIntermediateBoardingButNotFirstStop() {
        assertRejected(() -> service.checkIn(TRIP_DEPARTED, "TK-DEP-FIRST-01", STOP_0, STAFF),
                CheckInRejection.FIRST_STOP_AFTER_DEPARTURE);

        var result = service.checkIn(TRIP_DEPARTED, "TK-DEP-MID-01", STOP_2, STAFF);

        assertThat(result.ticketCode()).isEqualTo("TK-DEP-MID-01");
        assertThat(fixture.audits()).hasSize(1);
    }

    @Test
    void alreadyCheckedInRejectionReportsExistingCheckInTime() {
        assertThatThrownBy(() -> service.validate(TRIP_SCHEDULED, "TK-CHECKED-0001"))
                .isInstanceOfSatisfying(CheckInRejectedException.class, failure ->
                        assertThat(failure.existingCheckedInAt()).isEqualTo(StaffTicketFixture.EARLIER_CHECK_IN));
    }

    @Test
    void preSaveRevalidationRejectsBoardingStopThatStaffDidNotReview() {
        assertRejected(() -> service.checkIn(TRIP_SCHEDULED, "TK-VALID-0001", STOP_0, STAFF),
                CheckInRejection.BOARDING_STOP_MISMATCH);
        assertThat(fixture.ticket("TK-VALID-0001").ticketStatus()).isEqualTo(TicketStatus.Valid);
        assertThat(fixture.writeAttempts()).isZero();
    }

    @Test
    void ticketCancelledBetweenReviewAndSaveIsRejectedByPreSaveCheck() {
        service.validate(TRIP_SCHEDULED, "TK-VALID-0002");
        fixture.cancelTicket("TK-VALID-0002");

        assertRejected(() -> service.checkIn(TRIP_SCHEDULED, "TK-VALID-0002", STOP_1, STAFF),
                CheckInRejection.TICKET_NOT_VALID);
        assertThat(fixture.audits()).isEmpty();
    }

    @Test
    void secondConfirmationOfSameTicketDoesNotCreateSecondCheckIn() {
        service.checkIn(TRIP_SCHEDULED, "TK-VALID-0001", STOP_1, STAFF);

        assertRejected(() -> service.checkIn(TRIP_SCHEDULED, "TK-VALID-0001", STOP_1, STAFF),
                CheckInRejection.ALREADY_CHECKED_IN);
        assertThat(fixture.audits()).hasSize(1);
    }

    @Test
    void saveFailureIsUnavailableAndNeverReportsSuccess() {
        fixture.failWrites();

        assertThatThrownBy(() -> service.checkIn(TRIP_SCHEDULED, "TK-VALID-0001", STOP_1, STAFF))
                .isInstanceOf(StaffRecordsUnavailableException.class);
        assertThat(fixture.ticket("TK-VALID-0001").ticketStatus()).isEqualTo(TicketStatus.Valid);
        assertThat(fixture.audits()).isEmpty();
    }

    @Test
    void conditionalUpdateMatchingNoRowIsUnavailableNotSuccess() {
        fixture.refuseWrites();

        assertThatThrownBy(() -> service.checkIn(TRIP_SCHEDULED, "TK-VALID-0001", STOP_1, STAFF))
                .isInstanceOf(StaffRecordsUnavailableException.class);
        assertThat(fixture.audits()).isEmpty();
    }

    @Test
    void readFailureIsUnavailableInsteadOfGuessing() {
        fixture.failReads();

        assertThatThrownBy(() -> service.validate(TRIP_SCHEDULED, "TK-VALID-0001"))
                .isInstanceOf(StaffRecordsUnavailableException.class);
    }

    @Test
    void missingRecordsImplementationIsUnavailable() {
        var empty = new DefaultListableBeanFactory();
        var unwired = new TicketCheckInService(empty.getBeanProvider(StaffTicketRecords.class),
                Clock.fixed(NOW, ZoneOffset.UTC));

        assertThatThrownBy(() -> unwired.validate(TRIP_SCHEDULED, "TK-VALID-0001"))
                .isInstanceOf(StaffRecordsUnavailableException.class);
    }

    @Test
    void bookingReferenceListsItsTicketsForExplicitSelectionOnly() {
        var booking = service.ticketsOfBooking(TRIP_SCHEDULED, "BK-PA5A01");

        assertThat(booking.tickets()).extracting(TicketSummary::ticketCode)
                .containsExactly("TK-VALID-0001", "TK-VALID-0002");
        assertThat(fixture.writeAttempts()).isZero();
        assertRejected(() -> service.ticketsOfBooking(TRIP_DEPARTED, "BK-PA5A01"), CheckInRejection.WRONG_TRIP);
        assertRejected(() -> service.ticketsOfBooking(TRIP_SCHEDULED, "BK-NOPE"), CheckInRejection.TICKET_NOT_FOUND);
    }

    private static void assertRejected(org.assertj.core.api.ThrowableAssert.ThrowingCallable call,
                                       CheckInRejection reason) {
        assertThatThrownBy(call).isInstanceOfSatisfying(CheckInRejectedException.class,
                failure -> assertThat(failure.reason()).isEqualTo(reason));
    }
}
