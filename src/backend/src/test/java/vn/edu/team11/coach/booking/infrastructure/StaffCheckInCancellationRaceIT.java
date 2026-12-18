package vn.edu.team11.coach.booking.infrastructure;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.sql.DataSource;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.LinkedMultiValueMap;

import vn.edu.team11.coach.booking.application.BookingCancellationService;
import vn.edu.team11.coach.booking.application.BookingHoldService;
import vn.edu.team11.coach.booking.application.CheckInRejectedException;
import vn.edu.team11.coach.booking.application.CheckInResult;
import vn.edu.team11.coach.booking.application.PaymentService;
import vn.edu.team11.coach.booking.application.StaffLookupKey;
import vn.edu.team11.coach.booking.application.StaffLookupService;
import vn.edu.team11.coach.booking.application.StaffTicketRecords;
import vn.edu.team11.coach.booking.application.TicketCheckInService;
import vn.edu.team11.coach.booking.domain.BookingProblem;
import vn.edu.team11.coach.booking.domain.BookingSelection;
import vn.edu.team11.coach.booking.domain.CheckInRejection;
import vn.edu.team11.coach.trip.application.TripStatusChangeService;
import vn.edu.team11.coach.trip.contract.TripStatus;
import vn.edu.team11.coach.trip.domain.TripStatusPolicy.Decision;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/**
 * UC-S03 racing the real P10 passenger cancellation and the real S04 Trip cancellation on PostgreSQL, and UC-S02
 * looking up P09-issued Tickets after the operator moves a Trip (CTMS-30/31, review of #27 on 17/12/2026).
 *
 * <p>Every Booking here is held by P08, paid by a signed P09 IPN and gets its Tickets from P09; no Booking, Ticket or
 * cancellation row is written by SQL. The winner of each race runs its real service inside a transaction that is held
 * open after the service returns, so the loser has to wait for the Trip lock and then decide on committed state.
 */
@SpringBootTest(properties = {
        "spring.flyway.schemas=staff_race_test", "spring.flyway.default-schema=staff_race_test",
        "spring.datasource.hikari.schema=staff_race_test", "booking.expiry.cleanup.enabled=false",
        "booking.payment.recovery.enabled=false"
})
@Import({BookingHoldIT.Inputs.class, BookingCancellationIT.Inputs.class})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StaffCheckInCancellationRaceIT {
    static final UUID PASSENGER = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa1");
    static final UUID STAFF = UUID.fromString("5a5a5a5a-0000-4000-8000-000000000032");
    static final UUID DAY_TRIP = UUID.fromString("11111111-1111-4111-8111-111111111111");
    static final UUID NIGHT_TRIP = UUID.fromString("11111111-1111-4111-8111-111111111112");
    static final UUID STOP_A = UUID.fromString("22222222-2222-4222-8222-222222222222");
    static final UUID STOP_C = UUID.fromString("99999999-9999-4999-8999-999999999999");
    /** More than 12 hours before the day Trip leaves Stop A, so P10 allows a passenger cancellation. */
    static final Instant NOW = Instant.parse("2026-11-19T00:08:00Z");
    /** The contact phone every P08 hold gets from {@code BookingHoldIT.Inputs}. */
    static final String CONTACT_PHONE = "0901234567";
    static final long FARE = 150000;

    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;
    @Autowired BookingHoldService holds;
    @Autowired PaymentService payments;
    @Autowired BookingCancellationService cancellations;
    @Autowired TripStatusChangeService tripStatus;
    @Autowired TicketCheckInService checkIns;
    @Autowired StaffLookupService lookups;
    @Autowired StaffTicketRecords records;
    @Autowired BookingHoldIT.Hooks hooks;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean(name = "bookingClock") Clock clock;

    @AfterAll
    void dropSchema() {
        jdbc.execute("drop schema staff_race_test cascade");
    }

    @BeforeEach
    void seed() {
        when(clock.instant()).thenReturn(NOW);
        hooks.fare.set(FARE);
        jdbc.execute("truncate identity_account, route, stop, vehicle cascade");
        new ResourceDatabasePopulator(new ClassPathResource("fixtures/identity_accounts.sql"),
                new ClassPathResource("fixtures/trip_demo.sql")).execute(dataSource);
        jdbc.update("""
                insert into identity_account (account_id, email, password_hash, full_name, phone, role, status)
                values (?, 's03.race@example.invalid', '!DISABLED_TEST', 'S03 Race Staff', '0900000032', 'STAFF', 'ACTIVE')
                """, STAFF);
    }

    @Test
    void passengerCancellationWinsThenWaitingCheckInRejectsWithoutAudit() throws Exception {
        var booking = paidBooking(DAY_TRIP);
        var code = ticketCode(booking);
        var quote = cancellations.preview(PASSENGER, booking);
        assertThat(quote.eligible()).isTrue();

        var outcomes = race(
                () -> cancellations.cancel(PASSENGER, booking, confirmation(quote)),
                () -> checkIn(DAY_TRIP, code));

        assertThat(((BookingCancellationService.Result) outcomes.winner()).source()).isEqualTo("Passenger");
        assertThat(outcomes.loser()).isEqualTo(CheckInRejection.TICKET_NOT_VALID);
        assertThat(ticketStatuses(booking)).containsOnly("Cancelled");
        assertThat(count("ticket_check_in_audit")).isZero();
        assertThat(count("booking_cancellation")).isEqualTo(1);
    }

    @Test
    void checkInWinsThenWaitingPassengerCancellationIsRefused() throws Exception {
        var booking = paidBooking(DAY_TRIP);
        var code = ticketCode(booking);
        var quote = cancellations.preview(PASSENGER, booking);
        assertThat(quote.eligible()).isTrue();

        var outcomes = race(
                () -> checkIn(DAY_TRIP, code),
                () -> problem(() -> cancellations.cancel(PASSENGER, booking, confirmation(quote))));

        assertThat(((CheckInResult) outcomes.winner()).ticketCode()).isEqualTo(code);
        assertThat(outcomes.loser()).isEqualTo("CANCELLATION_NOT_ALLOWED");
        assertThat(ticketStatuses(booking)).containsOnly("CheckedIn");
        assertThat(bookingStatus(booking)).isEqualTo("Confirmed");
        assertThat(count("ticket_check_in_audit")).isEqualTo(1);
        assertThat(count("booking_cancellation")).isZero();
        assertThat(count("refund_request")).isZero();
    }

    @Test
    void tripCancellationWinsThenWaitingCheckInRejectsWithoutAudit() throws Exception {
        var booking = paidBooking(DAY_TRIP);
        var code = ticketCode(booking);

        var outcomes = race(this::cancelDayTrip, () -> checkIn(DAY_TRIP, code));

        assertThat(outcomes.winner()).isEqualTo(Decision.ALLOWED);
        assertThat(outcomes.loser()).isEqualTo(CheckInRejection.TICKET_NOT_VALID);
        assertThat(jdbc.queryForObject("select status from trip where trip_id = ?", String.class, DAY_TRIP))
                .isEqualTo("Cancelled");
        assertThat(bookingStatus(booking)).isEqualTo("Cancelled");
        assertThat(ticketStatuses(booking)).containsOnly("Cancelled");
        assertThat(count("ticket_check_in_audit")).isZero();
        assertThat(jdbc.queryForObject("select requested_amount_vnd from refund_request where booking_id = ?",
                Long.class, booking)).isEqualTo(FARE);
    }

    @Test
    void checkInWinsThenWaitingTripCancellationStillCancelsAndKeepsTheAudit() throws Exception {
        var booking = paidBooking(DAY_TRIP);
        var code = ticketCode(booking);

        var outcomes = race(() -> checkIn(DAY_TRIP, code), this::cancelDayTrip);

        assertThat(((CheckInResult) outcomes.winner()).ticketCode()).isEqualTo(code);
        assertThat(outcomes.loser()).isEqualTo(Decision.ALLOWED);
        assertThat(jdbc.queryForObject("select status from trip where trip_id = ?", String.class, DAY_TRIP))
                .isEqualTo("Cancelled");
        assertThat(bookingStatus(booking)).isEqualTo("Cancelled");
        assertThat(jdbc.queryForObject("select source from booking_cancellation where booking_id = ?", String.class,
                booking)).isEqualTo("Operator");
        // Operator cancellation refunds the whole fare even after boarding, and never erases who checked the Ticket in.
        assertThat(jdbc.queryForObject("select requested_amount_vnd from refund_request where booking_id = ?",
                Long.class, booking)).isEqualTo(FARE);
        var audit = jdbc.queryForMap("""
                select a.staff_account_id, a.boarding_stop_id, t.ticket_code from ticket_check_in_audit a
                join ticket t using (ticket_id) where a.booking_id = ?
                """, booking);
        assertThat(audit).containsEntry("staff_account_id", STAFF).containsEntry("boarding_stop_id", STOP_A)
                .containsEntry("ticket_code", code);
        assertThat(count("ticket_check_in_audit")).isEqualTo(1);
    }

    @Test
    void lookupOfP09TicketsFollowsTheMovedTripBeforeLimitWhileBookingKeepsItsSnapshot() {
        var day = paidBooking(DAY_TRIP);
        var night = paidBooking(NIGHT_TRIP);
        var dayCode = ticketCode(day);
        var key = new StaffLookupKey(StaffLookupKey.Kind.CONTACT_PHONE, CONTACT_PHONE);
        var dayBoarding = Instant.parse("2026-11-20T02:00:00Z");
        var nightBoarding = Instant.parse("2026-11-20T15:30:00Z");

        var before = lookups.lookup(key);
        assertThat(before.items()).extracting(r -> r.bookingReference())
                .containsExactly(reference(day), reference(night));
        assertThat(before.items()).extracting(r -> r.plannedBoardingTime()).containsExactly(dayBoarding, nightBoarding);
        assertThat(before.items()).extracting(r -> r.paymentStatus()).containsOnly("Succeeded");
        assertThat(before.items().getFirst().tickets()).extracting(t -> t.ticketCode()).containsExactly(dayCode);

        // Test data only: the operator moves the day Trip 16 hours later, past the night Trip.
        jdbc.update("""
                update trip_stop set planned_arrival_time = planned_arrival_time + interval '16 hours',
                    planned_departure_time = planned_departure_time + interval '16 hours'
                where trip_id = ?
                """, DAY_TRIP);

        var after = lookups.lookup(key);
        assertThat(after.items()).extracting(r -> r.bookingReference())
                .containsExactly(reference(night), reference(day));
        assertThat(after.items()).extracting(r -> r.plannedBoardingTime())
                .containsExactly(nightBoarding, Instant.parse("2026-11-20T18:00:00Z"));
        assertThat(after.items().get(1).tickets()).extracting(t -> t.ticketCode()).containsExactly(dayCode);
        assertThat(jdbc.queryForObject("select boarding_time from booking where booking_id = ?", OffsetDateTime.class,
                day).toInstant()).isEqualTo(dayBoarding);

        // The order is decided before the limit: a limit of one keeps the night Booking, now the earliest.
        var firstOnly = readOnly(() -> records.lookup(key, 1));
        assertThat(firstOnly).extracting(r -> r.bookingReference()).containsExactly(reference(night));
        assertThat(lookups.lookup(new StaffLookupKey(StaffLookupKey.Kind.TICKET_CODE, dayCode)).items())
                .extracting(r -> r.plannedBoardingTime()).containsExactly(Instant.parse("2026-11-20T18:00:00Z"));
        assertThat(count("ticket_check_in_audit")).isZero();
    }

    /** P08 hold for one seat from Stop A to Stop C, paid through a signed P09 IPN that issues the Ticket. */
    private UUID paidBooking(UUID trip) {
        var seat = jdbc.queryForObject("""
                select p.physical_seat_id from physical_seat p
                where p.vehicle_id = (select vehicle_id from trip where trip_id = ?)
                  and not exists (select 1 from booking_seat s join booking b using (booking_id)
                                  where s.physical_seat_id = p.physical_seat_id and b.trip_id = ?)
                order by p.physical_seat_id limit 1
                """, UUID.class, trip, trip);
        var selection = new BookingSelection(trip, STOP_A, STOP_C, List.of(new BookingSelection.Seat(seat, "Race Traveller")));
        var booking = holds.create(PASSENGER, selection, FARE, UUID.randomUUID()).booking().bookingId();
        var attempt = payments.create(PASSENGER, booking, UUID.randomUUID(), "127.0.0.1");
        notify(attempt, Long.toString(20000L + Integer.toUnsignedLong(booking.hashCode()) % 1_000_000L));
        assertThat(bookingStatus(booking)).isEqualTo("Confirmed");
        assertThat(ticketStatuses(booking)).containsExactly("Valid");
        return booking;
    }

    private void notify(PaymentService.AttemptView attempt, String transaction) {
        var values = new TreeMap<String, String>(Map.of("vnp_TmnCode", "TESTCODE", "vnp_TxnRef", attempt.reference(),
                "vnp_Amount", Long.toString(attempt.amountVnd() * 100), "vnp_ResponseCode", "00",
                "vnp_TransactionStatus", "00", "vnp_TransactionNo", transaction, "vnp_PayDate", "20261119070800"));
        try {
            String signed = values.entrySet().stream()
                    .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "="
                            + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                    .collect(Collectors.joining("&"));
            var mac = Mac.getInstance("HmacSHA512");
            mac.init(new SecretKeySpec(BookingCancellationIT.SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
            values.put("vnp_SecureHash", HexFormat.of().formatHex(mac.doFinal(signed.getBytes(StandardCharsets.UTF_8))));
        } catch (java.security.GeneralSecurityException failure) {
            throw new IllegalStateException(failure);
        }
        var query = new LinkedMultiValueMap<String, String>();
        values.forEach(query::set);
        payments.ipn(query);
    }

    private Object checkIn(UUID trip, String code) {
        try {
            return checkIns.checkIn(trip, code, STOP_A, STAFF);
        } catch (CheckInRejectedException rejected) {
            return rejected.reason();
        }
    }

    private Object cancelDayTrip() {
        return tripStatus.advance(DAY_TRIP, STAFF, TripStatus.Scheduled, TripStatus.Cancelled, "Xe hỏng", UUID.randomUUID());
    }

    private static Object problem(Runnable action) {
        try {
            action.run();
            return "NO_PROBLEM";
        } catch (BookingProblem problem) {
            return problem.code();
        }
    }

    /**
     * Runs {@code first} through its real service in a write transaction that stays open after the service returns,
     * starts {@code second}, waits until it blocks on a PostgreSQL lock, then commits the first.
     */
    private Outcomes race(Supplier<Object> first, Supplier<Object> second) throws Exception {
        var done = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            Future<Object> winner = pool.submit(() -> write(() -> {
                var result = first.get();
                done.countDown();
                await(release);
                return result;
            }));
            assertThat(done.await(20, TimeUnit.SECONDS)).as("first action finished inside its transaction").isTrue();
            Future<Object> loser = pool.submit(second::get);
            waitForLockWaiter();
            release.countDown();
            return new Outcomes(winner.get(20, TimeUnit.SECONDS), loser.get(20, TimeUnit.SECONDS));
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    private BookingCancellationService.Confirmation confirmation(BookingCancellationService.Preview quote) {
        return new BookingCancellationService.Confirmation(true, quote.bookingStatus(), quote.refundAmountVnd(),
                quote.cancellationChargeVnd());
    }

    private String ticketCode(UUID booking) {
        return jdbc.queryForObject("select ticket_code from ticket where booking_id = ?", String.class, booking);
    }

    private String reference(UUID booking) {
        return jdbc.queryForObject("select booking_reference from booking where booking_id = ?", String.class, booking);
    }

    private String bookingStatus(UUID booking) {
        return jdbc.queryForObject("select status from booking where booking_id = ?", String.class, booking);
    }

    private List<String> ticketStatuses(UUID booking) {
        return jdbc.queryForList("select status from ticket where booking_id = ?", String.class, booking);
    }

    private long count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Long.class);
    }

    private <T> T readOnly(Supplier<T> work) {
        var template = new TransactionTemplate(transactions);
        template.setReadOnly(true);
        template.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        return template.execute(status -> work.get());
    }

    private <T> T write(Supplier<T> work) {
        var template = new TransactionTemplate(transactions);
        template.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        return template.execute(status -> work.get());
    }

    private void waitForLockWaiter() throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            Integer waiting = jdbc.queryForObject("""
                    select count(*) from pg_stat_activity
                    where datname = current_database() and wait_event_type = 'Lock'
                    """, Integer.class);
            if (waiting != null && waiting > 0) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("The second action never waited for the first one's lock");
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(20, TimeUnit.SECONDS)) {
                throw new AssertionError("Timed out waiting for release");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        }
    }

    private record Outcomes(Object winner, Object loser) {
    }
}
