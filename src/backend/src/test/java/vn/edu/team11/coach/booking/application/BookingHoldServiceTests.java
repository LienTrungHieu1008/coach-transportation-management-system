package vn.edu.team11.coach.booking.application;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import vn.edu.team11.coach.booking.contract.BookingInputs;
import vn.edu.team11.coach.booking.domain.BookingProblem;
import vn.edu.team11.coach.booking.domain.BookingSelection;
import vn.edu.team11.coach.booking.domain.BookingStatus;
import vn.edu.team11.coach.booking.infrastructure.BookingRepository;
import vn.edu.team11.coach.trip.contract.LayoutSeat;
import vn.edu.team11.coach.trip.contract.SeatLayout;
import vn.edu.team11.coach.trip.contract.TripSeatFacts;
import vn.edu.team11.coach.trip.contract.TripStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.*;

class BookingHoldServiceTests {
    private final UUID passenger = UUID.randomUUID();
    private final UUID trip = UUID.randomUUID();
    private final UUID from = UUID.randomUUID();
    private final UUID to = UUID.randomUUID();
    private final UUID seat = UUID.randomUUID();
    private final Instant now = Instant.parse("2026-12-01T00:00:00Z");
    private final BookingRepository repository = mock(BookingRepository.class);
    private final BookingInputs.Trips trips = mock(BookingInputs.Trips.class);
    private final BookingInputs.Passengers passengers = mock(BookingInputs.Passengers.class);
    private BookingHoldService service;
    private BookingSelection selection;

    @BeforeEach
    void setUp() {
        var beans = new StaticListableBeanFactory();
        beans.addBean("trips", trips);
        beans.addBean("passengers", passengers);
        service = new BookingHoldService(repository, beans.getBeanProvider(BookingInputs.Trips.class),
                beans.getBeanProvider(BookingInputs.Passengers.class), Clock.fixed(now, ZoneOffset.UTC));
        selection = new BookingSelection(trip, from, to, List.of(new BookingSelection.Seat(seat, " Huy ")));
        when(passengers.getContact(passenger)).thenReturn(new BookingInputs.Contact(passenger,
                "Huy", "huy@example.invalid", "0901234567", true, "PASSENGER"));
        when(trips.getBookingFacts(eq(trip), nullable(UUID.class), eq(from), eq(to), anyList(), eq(now)))
                .thenReturn(facts(250000));
        when(repository.findCandidates(any(), any())).thenReturn(List.of());
    }

    @Test
    void previewUsesVerifiedFactsAndAccountWithoutWritingOrLocking() {
        var preview = service.preview(passenger, selection);
        assertThat(preview.totalAmountVnd()).isEqualTo(250000);
        assertThat(preview.contactFullName()).isEqualTo("Huy");
        assertThat(preview.boardingTime()).isEqualTo(now.plusSeconds(7200));
        assertThat(preview.seats()).singleElement().satisfies(s -> {
            assertThat(s.label()).isEqualTo("A1");
            assertThat(s.travellerName()).isEqualTo("Huy");
        });
        verify(trips, never()).lockForBooking(any());
        verify(repository, never()).insertPending(any());
    }

    @Test
    void changedPriceDoesNotWriteBooking() {
        assertCode(() -> service.create(passenger, selection, 249999, UUID.randomUUID()), "PRICE_CHANGED");
        verify(repository, never()).insertPending(any());
    }

    @Test
    void rejectsSeatFromOtherLayoutRatherThanTreatingItAsFree() {
        var invalid = new BookingSelection(trip, from, to,
                List.of(new BookingSelection.Seat(UUID.randomUUID(), "Huy")));
        assertCode(() -> service.preview(passenger, invalid), "SEAT_NOT_IN_LAYOUT");
    }

    @Test
    void zeroFareIsAConfiguredPriceButOverflowIsUnavailable() {
        when(trips.getBookingFacts(eq(trip), nullable(UUID.class), eq(from), eq(to), anyList(), eq(now)))
                .thenReturn(facts(0));
        assertThat(service.preview(passenger, selection).totalAmountVnd()).isZero();
        var second = UUID.randomUUID();
        var layout = new SeatLayout(UUID.randomUUID(), List.of(new LayoutSeat(seat, "A1", 0, 0, 0),
                new LayoutSeat(second, "A2", 0, 0, 1)));
        when(trips.getBookingFacts(eq(trip), nullable(UUID.class), eq(from), eq(to), anyList(), eq(now)))
                .thenReturn(new BookingInputs.TripFacts(
                new TripSeatFacts(trip, from, to, 0, 2, TripStatus.Scheduled, now.plusSeconds(3600), layout, now),
                now.plusSeconds(7200), now.plusSeconds(10800), Long.MAX_VALUE));
        assertCode(() -> service.preview(passenger, new BookingSelection(trip, from, to,
                List.of(new BookingSelection.Seat(seat, "Huy"), new BookingSelection.Seat(second, "Linh")))),
                "BOOKING_UNAVAILABLE");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " "})
    void missingAccountContactIsNotReplacedWithClientOrDemoData(String phone) {
        when(passengers.getContact(passenger)).thenReturn(new BookingInputs.Contact(passenger,
                "Huy", "huy@example.invalid", phone, true, "PASSENGER"));
        assertCode(() -> service.preview(passenger, selection), "CONTACT_DETAILS_INCOMPLETE");
    }

    @Test
    void retryReturnsExistingExpiredBookingWithoutTouchingTripOrExtendingExpiry() {
        UUID key = UUID.randomUUID();
        UUID id = UUID.randomUUID();
        var expiry = now.minusSeconds(1);
        when(repository.findCreation(passenger, key)).thenReturn(new BookingRepository.StoredCreation(id,
                "BK-123", BookingStatus.Expired, 250000, expiry, selection.payloadHash(250000)));
        var result = service.create(passenger, selection, 250000, key);
        assertThat(result.created()).isFalse();
        assertThat(result.booking().bookingId()).isEqualTo(id);
        assertThat(result.booking().status()).isEqualTo(BookingStatus.Expired);
        assertThat(result.booking().expiresAt()).isEqualTo(expiry);
        verifyNoInteractions(trips);
        assertCode(() -> service.create(passenger, selection, 250001, key), "IDEMPOTENCY_CONFLICT");
        verify(repository, never()).insertPending(any());
    }

    @Test
    void retryUsesSavedBookingWhenActivePassengerContactChangesButStillChecksAccountStatus() {
        UUID key = UUID.randomUUID();
        UUID id = UUID.randomUUID();
        when(repository.findCreation(passenger, key)).thenReturn(new BookingRepository.StoredCreation(id,
                "BK-123", BookingStatus.Pending, 250000, now.plusSeconds(600), selection.payloadHash(250000)));
        when(passengers.getContact(passenger)).thenReturn(new BookingInputs.Contact(passenger,
                "New name", "", "", true, "PASSENGER"));
        var replay = service.create(passenger, selection, 250000, key);
        assertThat(replay.created()).isFalse();
        assertThat(replay.booking().bookingId()).isEqualTo(id);
        assertThat(replay.booking().expiresAt()).isEqualTo(now.plusSeconds(600));
        assertCode(() -> service.create(passenger, selection, 250001, key), "IDEMPOTENCY_CONFLICT");
        verifyNoInteractions(trips);
        when(passengers.getContact(passenger)).thenReturn(new BookingInputs.Contact(passenger,
                "New name", "", "", false, "PASSENGER"));
        assertCode(() -> service.create(passenger, selection, 250000, key), "ACCOUNT_DISABLED");
    }

    @Test
    void absentAdaptersFailClosed() {
        var beans = new StaticListableBeanFactory();
        var unavailable = new BookingHoldService(repository, beans.getBeanProvider(BookingInputs.Trips.class),
                beans.getBeanProvider(BookingInputs.Passengers.class), Clock.fixed(now, ZoneOffset.UTC));
        assertCode(() -> unavailable.preview(passenger, selection), "BOOKING_UNAVAILABLE");
    }

    private BookingInputs.TripFacts facts(long fare) {
        return new BookingInputs.TripFacts(new TripSeatFacts(trip, from, to, 0, 2, TripStatus.Scheduled,
                now.plusSeconds(3600), new SeatLayout(UUID.randomUUID(),
                List.of(new LayoutSeat(seat, "A1", 0, 0, 0))), now),
                now.plusSeconds(7200), now.plusSeconds(10800), fare);
    }

    private static void assertCode(Runnable action, String code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BookingProblem.class,
                failure -> assertThat(failure.code()).isEqualTo(code));
    }
}
