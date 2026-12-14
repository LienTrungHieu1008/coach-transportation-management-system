package vn.edu.team11.coach.booking.infrastructure;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.Future;
import java.util.concurrent.locks.LockSupport;

import javax.sql.DataSource;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.team11.coach.booking.application.BookingHoldService;
import vn.edu.team11.coach.booking.domain.BookingProblem;
import vn.edu.team11.coach.booking.domain.BookingSelection;
import vn.edu.team11.coach.trip.contract.TripOperationsErrorCode;
import vn.edu.team11.coach.trip.contract.TripOperationsException;
import vn.edu.team11.coach.trip.contract.TripOperationsPort;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.flyway.schemas=p08_trip_real_test", "spring.flyway.default-schema=p08_trip_real_test",
        "spring.datasource.hikari.schema=p08_trip_real_test", "booking.expiry.cleanup.enabled=false"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TripBookingIntegrationIT {
    private static final UUID PASSENGER = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa1");
    private static final UUID OTHER = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa2");
    private static final UUID TRIP = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID A = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID B = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID C = UUID.fromString("99999999-9999-4999-8999-999999999999");
    private static final UUID SEAT = UUID.fromString("77777777-7777-4777-8777-777777777777");
    private static final UUID VEHICLE = UUID.fromString("66666666-6666-4666-8666-666666666666");
    private static final Instant NOW = Instant.parse("2026-11-19T00:08:00Z");

    private static final String TEST_PASSWORD = "p08-integration-only";
    @LocalServerPort int port;
    @Autowired ObjectMapper json;
    @Autowired PasswordEncoder passwords;
    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;
    @Autowired BookingHoldService service;
    @Autowired TripOperationsPort operations;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean(name = "bookingClock") Clock clock;
    private final AtomicReference<Instant> time = new AtomicReference<>(NOW);

    @BeforeEach
    void seed() {
        jdbc.execute("truncate identity_account, route, stop, vehicle cascade");
        new ResourceDatabasePopulator(new ClassPathResource("fixtures/identity_accounts.sql"),
                new ClassPathResource("fixtures/trip_demo.sql")).execute(dataSource);
        jdbc.update("update identity_account set status = 'ACTIVE'");
        time.set(NOW);
        when(clock.instant()).thenAnswer(invocation -> time.get());
    }

    @AfterAll
    void dropOwnedSchema() {
        jdbc.execute("drop schema p08_trip_real_test cascade");
    }

    @Test
    void bookingSnapshotsTheAuthenticatedAccountsIdentityContact() {
        var key = UUID.randomUUID();
        var created = service.create(PASSENGER, selection(A, C, SEAT), 250000, key);
        var replay = service.create(PASSENGER, selection(A, C, SEAT), 250000, key);
        assertThat(replay.booking().bookingId()).isEqualTo(created.booking().bookingId());
        assertThat(count("booking")).isEqualTo(1);
        assertThat(jdbc.queryForMap("select passenger_account_id, contact_email from booking"))
                .containsEntry("passenger_account_id", PASSENGER)
                .containsEntry("contact_email", "pa4.passenger.one@example.invalid");
    }

    @Test
    void rejectsDisabledIdentityAccount() {
        jdbc.update("update identity_account set status = 'DISABLED' where account_id = ?", PASSENGER);
        assertCode(() -> service.preview(PASSENGER, selection(A, C, SEAT)), "ACCOUNT_DISABLED");
    }

    @Test
    void twoPassengerSessionsKeepBookingOwnershipAndReplayTheSameHold() throws Exception {
        jdbc.update("update identity_account set password_hash = ?", passwords.encode(TEST_PASSWORD));
        var first = passengerSession("pa4.passenger.one@example.invalid");
        var second = passengerSession("pa4.passenger.two@example.invalid");
        var key = UUID.randomUUID();
        String body = json.writeValueAsString(Map.of("tripId", TRIP, "fromStopId", A, "toStopId", C,
                "seats", List.of(Map.of("physicalSeatId", SEAT, "travellerName", "Test traveller")),
                "expectedTotalAmountVnd", 250000));

        var created = submitHold(first, key, body);
        assertThat(created.statusCode()).isEqualTo(201);
        var replay = submitHold(first, key, body);
        assertThat(replay.statusCode()).isEqualTo(201);
        var bookingId = json.readTree(created.body()).path("bookingId").asText();
        assertThat(bookingId).isNotBlank();
        assertThat(json.readTree(replay.body()).path("bookingId").asText()).isEqualTo(bookingId);
        var conflicting = submitHold(second, key, body);
        assertThat(conflicting.statusCode()).isEqualTo(409);
        assertThat(json.readTree(conflicting.body()).path("code").asText()).isEqualTo("SEAT_CONFLICT");
        assertThat(count("booking")).isEqualTo(1);
        assertThat(jdbc.queryForMap("select passenger_account_id, contact_email from booking"))
                .containsEntry("passenger_account_id", PASSENGER)
                .containsEntry("contact_email", "pa4.passenger.one@example.invalid");
    }

    private PassengerSession passengerSession(String email) throws Exception {
        var bootstrap = send(http("/api/session/csrf").GET().build());
        assertThat(bootstrap.statusCode()).isEqualTo(200);
        var login = send(http("/api/v1/auth/login").header("Cookie", cookie(bootstrap))
                .header("X-CSRF-TOKEN", json.readTree(bootstrap.body()).path("token").asText())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(
                        Map.of("email", email, "password", TEST_PASSWORD)))).build());
        assertThat(login.statusCode()).isEqualTo(200);
        String session = cookie(login);
        var csrf = send(http("/api/session/csrf").header("Cookie", session).GET().build());
        assertThat(csrf.statusCode()).isEqualTo(200);
        return new PassengerSession(session, json.readTree(csrf.body()).path("token").asText());
    }

    private HttpResponse<String> submitHold(PassengerSession session, UUID key, String body) throws Exception {
        return send(http("/api/v1/bookings").header("Cookie", session.cookie())
                .header("X-CSRF-TOKEN", session.csrf()).header("Idempotency-Key", key.toString())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build());
    }

    private HttpRequest.Builder http(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    }

    private String cookie(HttpResponse<String> response) {
        return response.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
    }

    private record PassengerSession(String cookie, String csrf) {}

    @Test
    void previewUsesProductionTripFactsWithoutWriting() {
        var preview = service.preview(PASSENGER, selection(A, C, SEAT));
        assertThat(preview.totalAmountVnd()).isEqualTo(250000);
        assertThat(preview.seats()).singleElement().satisfies(seat -> assertThat(seat.label()).isEqualTo("A1"));
        assertThat(count("booking")).isZero();
        assertThat(count("seat_allocation")).isZero();
    }

    @Test
    void tripPreviewRequiresActualReadOnlyRepeatableReadTransaction() {
        var transaction = new TransactionTemplate(transactions);
        transaction.setReadOnly(true);
        transaction.setIsolationLevel(Isolation.REPEATABLE_READ.value());
        transaction.executeWithoutResult(status -> {
            var facts = operations.readNewSalePreview(TRIP, A, C, List.of(SEAT), NOW);
            assertThat(facts.segmentFareAmountVnd()).isEqualTo(250000);
            assertThat(facts.selectedSeats()).singleElement()
                    .satisfies(seat -> assertThat(seat.label()).isEqualTo("A1"));
            assertThat(count("booking")).isZero();
        });
    }

    @Test
    void tripPreviewRejectsReadOnlyReadCommittedTransaction() {
        assertPreviewTransactionRejected(true, Isolation.READ_COMMITTED);
    }

    @Test
    void tripPreviewRejectsWritableReadCommittedTransaction() {
        assertPreviewTransactionRejected(false, Isolation.READ_COMMITTED);
    }

    @Test
    void tripPreviewRejectsPostgresIsolationMismatchDespiteSpringReadOnlyMetadata() {
        var transaction = new TransactionTemplate(transactions);
        transaction.setReadOnly(true);
        transaction.setIsolationLevel(Isolation.REPEATABLE_READ.value());
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            jdbc.execute("set transaction isolation level read committed");
            operations.readNewSalePreview(TRIP, A, C, List.of(SEAT), NOW);
        })).isInstanceOfSatisfying(TripOperationsException.class,
                failure -> assertThat(failure.getCode())
                        .isEqualTo(TripOperationsErrorCode.INVALID_TRANSACTION));
    }

    @Test
    void tripPreviewRejectsMissingTransactionAndCannotUseWriteVerification() {
        assertThatThrownBy(() -> operations.readNewSalePreview(TRIP, A, C, List.of(SEAT), NOW))
                .isInstanceOf(IllegalTransactionStateException.class);
        var transaction = new TransactionTemplate(transactions);
        transaction.setReadOnly(true);
        transaction.setIsolationLevel(Isolation.REPEATABLE_READ.value());
        transaction.executeWithoutResult(status -> {
            assertThatThrownBy(() ->
                    operations.verifyNewSaleAfterLocks(TRIP, VEHICLE, A, C, List.of(SEAT), NOW))
                    .isInstanceOfSatisfying(TripOperationsException.class,
                            failure -> assertThat(failure.getCode())
                                    .isEqualTo(TripOperationsErrorCode.INVALID_TRANSACTION));
            status.setRollbackOnly();
        });
    }

    private void assertPreviewTransactionRejected(boolean readOnly, Isolation isolation) {
        var transaction = new TransactionTemplate(transactions);
        transaction.setReadOnly(readOnly);
        transaction.setIsolationLevel(isolation.value());
        assertThatThrownBy(() -> transaction.executeWithoutResult(status ->
                operations.readNewSalePreview(TRIP, A, C, List.of(SEAT), NOW)))
                .isInstanceOfSatisfying(TripOperationsException.class,
                        failure -> assertThat(failure.getCode())
                                .isEqualTo(TripOperationsErrorCode.INVALID_TRANSACTION));
    }

    @Test
    void createPersistsBookingAndHoldAndReplayDoesNotDuplicate() {
        UUID key = UUID.randomUUID();
        var first = service.create(PASSENGER, selection(A, C, SEAT), 250000, key);
        var replay = service.create(PASSENGER, selection(A, C, SEAT), 250000, key);
        assertThat(first.created()).isTrue();
        assertThat(replay.created()).isFalse();
        assertThat(replay.booking().bookingId()).isEqualTo(first.booking().bookingId());
        assertThat(replay.booking().expiresAt()).isEqualTo(first.booking().expiresAt());
        assertThat(count("booking")).isEqualTo(1);
        assertThat(count("seat_allocation")).isEqualTo(1);
    }

    @Test
    void overlappingSeatConflictsButAdjacentSegmentIsAllowed() {
        service.create(PASSENGER, selection(A, B, SEAT), 100000, UUID.randomUUID());
        assertCode(() -> service.create(OTHER, selection(A, C, SEAT), 250000, UUID.randomUUID()),
                "SEAT_CONFLICT");
        service.create(OTHER, selection(B, C, SEAT), 150000, UUID.randomUUID());
        assertThat(count("booking")).isEqualTo(2);
    }

    @Test
    void changedFareRequiresFreshConfirmationPrice() {
        assertThat(service.preview(PASSENGER, selection(A, C, SEAT)).totalAmountVnd()).isEqualTo(250000);
        jdbc.update("update leg_fare set fare_amount_vnd = fare_amount_vnd + 1000 where trip_id = ? and from_stop_id = ?",
                TRIP, A);
        assertCode(() -> service.create(PASSENGER, selection(A, C, SEAT), 250000, UUID.randomUUID()),
                "PRICE_CHANGED");
        assertThat(count("booking")).isZero();
    }

    @Test
    void inactiveVehicleAndForeignPhysicalSeatAreRejected() {
        jdbc.update("update vehicle set is_active = false where vehicle_id = ?", VEHICLE);
        assertCode(() -> service.create(PASSENGER, selection(A, C, SEAT), 250000, UUID.randomUUID()),
                "TRIP_NOT_BOOKABLE");
        jdbc.update("update vehicle set is_active = true where vehicle_id = ?", VEHICLE);
        UUID otherVehicle = UUID.randomUUID();
        UUID foreignSeat = UUID.randomUUID();
        jdbc.update("""
                insert into vehicle (vehicle_id, vehicle_code, license_plate, vehicle_type,
                    capacity, layout_template, seat_layout_id, is_active)
                select ?, 'FOREIGN-P08', '47B-999.99', vehicle_type, capacity,
                    layout_template, ?, true from vehicle where vehicle_id = ?
                """, otherVehicle, UUID.randomUUID(), VEHICLE);
        jdbc.update("""
                insert into physical_seat (physical_seat_id, vehicle_id, seat_code, deck, seat_row, seat_column)
                values (?, ?, 'Z1', 0, 0, 0)
                """, foreignSeat, otherVehicle);
        assertCode(() -> service.create(PASSENGER, selection(A, C, foreignSeat),
                250000, UUID.randomUUID()), "SEAT_NOT_IN_LAYOUT");
        assertThat(count("booking")).isZero();
    }

    @Test
    void unservedStopAndReversedSegmentKeepDistinctBookingErrors() {
        assertCode(() -> service.preview(PASSENGER, selection(UUID.randomUUID(), C, SEAT)),
                "STOP_NOT_SERVED");
        assertCode(() -> service.preview(PASSENGER, selection(C, A, SEAT)),
                "INVALID_SEGMENT");
        assertThat(count("booking")).isZero();
    }

    @Test
    void twoPassengersCompetingForOneSeatCreateOnlyOneHold() throws Exception {
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> createAfter(start, PASSENGER));
            var second = executor.submit(() -> createAfter(start, OTHER));
            start.countDown();
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("CREATED", "SEAT_CONFLICT");
        }
        assertThat(count("booking")).isEqualTo(1);
        assertThat(count("seat_allocation")).isEqualTo(1);
    }

    @Test
    void cutoffReachedDuringVehicleLockWaitRejectsNewSale() throws Exception {
        time.set(Instant.parse("2026-11-20T01:29:59Z"));
        var vehicleLocked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var holderPid = new AtomicInteger();
        var executor = Executors.newFixedThreadPool(2, task -> {
            var thread = new Thread(task, "p08-cutoff-lock-test");
            thread.setDaemon(true);
            return thread;
        });
        try {
            var holder = executor.submit(() -> {
                new TransactionTemplate(transactions).executeWithoutResult(status -> {
                    holderPid.set(jdbc.queryForObject("select pg_backend_pid()", Integer.class));
                    jdbc.queryForObject("select vehicle_id from vehicle where vehicle_id = ? for update",
                            UUID.class, VEHICLE);
                    vehicleLocked.countDown();
                    await(release);
                });
            });
            assertThat(vehicleLocked.await(5, TimeUnit.SECONDS)).isTrue();
            var booking = executor.submit(() -> createAfter(new CountDownLatch(0), PASSENGER));
            try {
                assertBookingBlockedByVehicleHolder(holderPid.get(), booking);
                time.set(Instant.parse("2026-11-20T01:30:00Z"));
            } finally {
                release.countDown();
            }
            holder.get(5, TimeUnit.SECONDS);
            assertThat(booking.get(5, TimeUnit.SECONDS)).isEqualTo("TRIP_NOT_BOOKABLE");
        } finally {
            release.countDown();
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(count("booking")).isZero();
    }

    private void assertBookingBlockedByVehicleHolder(int holderPid, Future<String> booking) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            var blockedPids = jdbc.queryForList("""
                    select pid from pg_stat_activity
                    where pid <> ? and query ilike '%from vehicle%'
                      and query ilike '%for update%'
                      and ? = any(pg_blocking_pids(pid))
                    """, Integer.class, holderPid, holderPid);
            if (!blockedPids.isEmpty()) {
                assertThat(booking.isDone()).isFalse();
                return;
            }
            if (booking.isDone()) break;
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));
        }
        throw new AssertionError("Booking never blocked on the held Vehicle row (holder PID "
                + holderPid + ")");
    }

    @Test
    void failedHoldInsertRollsBackBookingAndSeat() {
        jdbc.execute("""
                create function p08_reject_hold() returns trigger language plpgsql as $$
                begin raise exception 'test hold insert failure'; end $$
                """);
        jdbc.execute("create trigger p08_reject_hold before insert on seat_allocation "
                + "for each row execute function p08_reject_hold()");
        try {
            assertThatThrownBy(() -> service.create(PASSENGER, selection(A, C, SEAT),
                    250000, UUID.randomUUID())).isInstanceOf(RuntimeException.class);
            assertThat(count("booking")).isZero();
            assertThat(count("booking_seat")).isZero();
            assertThat(count("seat_allocation")).isZero();
        } finally {
            jdbc.execute("drop trigger p08_reject_hold on seat_allocation");
            jdbc.execute("drop function p08_reject_hold()");
        }
    }

    private String createAfter(CountDownLatch start, UUID passenger) {
        await(start);
        try {
            service.create(passenger, selection(A, C, SEAT), 250000, UUID.randomUUID());
            return "CREATED";
        } catch (BookingProblem failure) {
            return failure.code();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out waiting for test gate");
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(failure);
        }
    }

    private BookingSelection selection(UUID from, UUID to, UUID seat) {
        return new BookingSelection(TRIP, from, to, List.of(new BookingSelection.Seat(seat, "Huy")));
    }

    private long count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Long.class);
    }

    private void assertCode(Runnable action, String code) {
        assertThatThrownBy(action::run).isInstanceOf(BookingProblem.class)
                .satisfies(error -> assertThat(((BookingProblem) error).code()).isEqualTo(code));
    }

}
