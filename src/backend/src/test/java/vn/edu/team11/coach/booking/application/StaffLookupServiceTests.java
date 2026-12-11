package vn.edu.team11.coach.booking.application;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import vn.edu.team11.coach.booking.domain.BookingStatus;
import vn.edu.team11.coach.booking.domain.CheckInFacts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** UC-S02 (TC-35, TC-36 read-only part) against fixture Bookings/Tickets. */
class StaffLookupServiceTests {
    private StaffTicketFixture fixture;
    private StaffLookupService service;

    @BeforeEach
    void setUp() {
        fixture = new StaffTicketFixture();
        service = serviceFor(fixture);
    }

    @Test
    void eachSupportedKeyFindsTheBooking() {
        var byReference = service.lookup(new StaffLookupKey(StaffLookupKey.Kind.BOOKING_REFERENCE, "BK-PA5A01"));
        var byTicket = service.lookup(new StaffLookupKey(StaffLookupKey.Kind.TICKET_CODE, "TK-VALID-0002"));

        assertThat(byReference.items()).extracting(StaffBookingRecord::bookingReference).containsExactly("BK-PA5A01");
        assertThat(byTicket.items()).extracting(StaffBookingRecord::bookingReference).containsExactly("BK-PA5A01");
        assertThat(byReference.items().getFirst().tickets()).hasSize(2);
        assertThat(fixture.writeAttempts()).isZero();
    }

    @Test
    void sharedTelephoneKeepsBookingsSeparateInDepartureOrder() {
        var result = service.lookup(new StaffLookupKey(StaffLookupKey.Kind.CONTACT_PHONE, "0901234567"));

        assertThat(result.items()).extracting(StaffBookingRecord::bookingReference)
                .containsExactly("BK-PA5A02", "BK-PA5A01");
        assertThat(result.truncated()).isFalse();
        assertThat(fixture.writeAttempts()).isZero();
    }

    @Test
    void noMatchIsAnEmptyResultNotAnError() {
        var result = service.lookup(new StaffLookupKey(StaffLookupKey.Kind.BOOKING_REFERENCE, "BK-NOPE"));

        assertThat(result.items()).isEmpty();
        assertThat(result.truncated()).isFalse();
    }

    @Test
    void pendingBookingWithoutTicketsIsStillListed() {
        var result = service.lookup(new StaffLookupKey(StaffLookupKey.Kind.BOOKING_REFERENCE, "BK-PA5A05"));

        assertThat(result.items()).singleElement().satisfies(item -> {
            assertThat(item.bookingStatus()).isEqualTo(BookingStatus.Pending);
            assertThat(item.paymentStatus()).isNull();
            assertThat(item.tickets()).isEmpty();
        });
    }

    @Test
    void moreThanFiftyMatchesAreTruncated() {
        var many = new ArrayList<StaffBookingRecord>();
        for (int i = 0; i < 60; i++) {
            many.add(new StaffBookingRecord(UUID.randomUUID(), "BK-%03d".formatted(i), BookingStatus.Confirmed,
                    "Succeeded", "Name", "0900000000", UUID.randomUUID(), UUID.randomUUID(), "A", UUID.randomUUID(),
                    "B", Instant.parse("2026-12-02T00:00:00Z").plusSeconds(60L - i), List.of()));
        }
        var result = serviceFor(new FixedLookup(many)).lookup(
                new StaffLookupKey(StaffLookupKey.Kind.CONTACT_PHONE, "0900000000"));

        assertThat(result.items()).hasSize(StaffLookupService.MAX_RESULTS);
        assertThat(result.truncated()).isTrue();
        assertThat(result.items().getFirst().plannedBoardingTime())
                .isBefore(result.items().getLast().plannedBoardingTime());
    }

    @Test
    void retrievalFailureIsUnavailable() {
        fixture.failReads();

        assertThatThrownBy(() -> service.lookup(new StaffLookupKey(StaffLookupKey.Kind.TICKET_CODE, "TK-VALID-0001")))
                .isInstanceOf(StaffRecordsUnavailableException.class);
    }

    private static StaffLookupService serviceFor(StaffTicketRecords records) {
        var beans = new DefaultListableBeanFactory();
        beans.registerSingleton("staffTicketRecords", records);
        return new StaffLookupService(beans.getBeanProvider(StaffTicketRecords.class));
    }

    private record FixedLookup(List<StaffBookingRecord> rows) implements StaffTicketRecords {
        @Override
        public List<StaffBookingRecord> lookup(StaffLookupKey key, int limit) {
            return rows.subList(0, Math.min(limit, rows.size()));
        }

        @Override
        public Optional<CheckInFacts> findForCheckIn(String ticketCode) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<CheckInFacts> lockForCheckIn(String ticketCode) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<BookingTickets> findBookingTickets(String bookingReference) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean markCheckedIn(CheckInRecord record) {
            throw new UnsupportedOperationException();
        }
    }
}
