package vn.edu.team11.coach.booking.infrastructure;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.team11.coach.booking.application.CheckInRejectedException;
import vn.edu.team11.coach.booking.application.CheckInResult;
import vn.edu.team11.coach.booking.application.StaffLookupKey;
import vn.edu.team11.coach.booking.application.StaffLookupService;
import vn.edu.team11.coach.booking.application.StaffRecordsUnavailableException;
import vn.edu.team11.coach.booking.application.StaffTicketRecords;
import vn.edu.team11.coach.booking.application.TicketCheckInService;
import vn.edu.team11.coach.booking.domain.CheckInRejection;
import vn.edu.team11.coach.trip.contract.TripOperationsPort;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/**
 * UC-S02/S03/C01 on PostgreSQL with the V9 Ticket/audit schema, real Trip ports and a real Staff login
 * session (CTMS-30/31; contract 6.1 confirmed 05/12, 6.3 confirmed 05/12, decision A 15/12/2026).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.flyway.schemas=staff_ops_test", "spring.flyway.default-schema=staff_ops_test",
        "spring.datasource.hikari.schema=staff_ops_test", "booking.expiry.cleanup.enabled=false",
        "booking.payment.recovery.enabled=false"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class StaffCheckInPostgresIT {
    static final UUID PASSENGER = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa1");
    static final UUID STAFF = UUID.fromString("5a5a5a5a-0000-4000-8000-000000000031");
    static final String STAFF_EMAIL = "s03.staff@example.invalid";
    static final String STAFF_PASSWORD = "s03-staff-test-password";
    static final UUID DAY_TRIP = UUID.fromString("11111111-1111-4111-8111-111111111111");
    static final UUID NIGHT_TRIP = UUID.fromString("11111111-1111-4111-8111-111111111112");
    static final UUID STOP_A = UUID.fromString("22222222-2222-4222-8222-222222222222");
    static final UUID STOP_B = UUID.fromString("33333333-3333-4333-8333-333333333333");
    static final UUID STOP_C = UUID.fromString("99999999-9999-4999-8999-999999999999");
    static final UUID SEAT_A1 = UUID.fromString("77777777-7777-4777-8777-777777777777");
    static final UUID SEAT_B1 = UUID.fromString("77777777-7777-4777-8777-777777777778");
    static final UUID SEAT_B2 = UUID.fromString("77777777-7777-4777-8777-777777777779");
    static final UUID SEAT_C1 = UUID.fromString("77777777-7777-4777-8777-777777777780");
    static final Instant NOW = Instant.parse("2026-11-20T00:30:00Z");
    static final String SHARED_PHONE = "0901234567";

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired ObjectMapper json;
    @Autowired StaffLookupService lookups;
    @Autowired TicketCheckInService checkIns;
    @Autowired StaffTicketRecords records;
    @Autowired TripOperationsPort tripOperations;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean(name = "bookingClock") Clock clock;

    private final HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    void seed() {
        when(clock.instant()).thenReturn(NOW);
        jdbc.execute("drop trigger if exists staff_it_fail_audit on ticket_check_in_audit");
        jdbc.execute("truncate identity_account, route, stop, vehicle cascade");
        new ResourceDatabasePopulator(new ClassPathResource("fixtures/identity_accounts.sql"),
                new ClassPathResource("fixtures/trip_demo.sql")).execute(dataSource);
        jdbc.update("""
                insert into identity_account (account_id, email, password_hash, full_name, phone, role, status)
                values (?, ?, ?, 'S03 Test Staff', '0900000031', 'STAFF', 'ACTIVE')
                """, STAFF, STAFF_EMAIL, new BCryptPasswordEncoder(4).encode(STAFF_PASSWORD));
    }

    @AfterEach
    void cleanUp() {
        jdbc.execute("drop trigger if exists staff_it_fail_audit on ticket_check_in_audit");
        jdbc.update("delete from spring_session where principal_name = ?", STAFF.toString());
    }

    @Test
    void lookupUsesCurrentOperationalBoardingTimeForDisplayAndOrderBeforeLimit() {
        var day = booking("BK-S02-DAY", "Confirmed", DAY_TRIP, STOP_A, 0, STOP_C, 2, "Nguyễn Văn An", "090 123.4567");
        ticket(day, SEAT_A1, "TK-S02-DAY-01", "Nguyễn Văn An", "A1");
        var night = booking("BK-S02-NIGHT", "Confirmed", NIGHT_TRIP, STOP_B, 1, STOP_C, 2, "Trần Thị Bình", SHARED_PHONE);
        paid(night);
        booking("BK-OTHER-PHONE", "Confirmed", DAY_TRIP, STOP_A, 0, STOP_B, 1, "Khác", "0912000000");

        var before = lookups.lookup(new StaffLookupKey(StaffLookupKey.Kind.CONTACT_PHONE, SHARED_PHONE));
        assertThat(before.items()).extracting(r -> r.bookingReference()).containsExactly("BK-S02-DAY", "BK-S02-NIGHT");
        assertThat(before.items().getFirst().plannedBoardingTime()).isEqualTo(Instant.parse("2026-11-20T02:00:00Z"));
        assertThat(before.items().getFirst().boardingStopName()).isEqualTo("Demo Stop A");
        assertThat(before.items().getFirst().paymentStatus()).isNull();
        assertThat(before.items().get(1).paymentStatus()).isEqualTo("Succeeded");
        assertThat(before.items().getFirst().tickets()).extracting(t -> t.ticketCode()).containsExactly("TK-S02-DAY-01");

        // The operator moves the day Trip after booking: Staff sees and sorts by the new time (decision A);
        // the Booking snapshot keeps the time at booking.
        jdbc.update("""
                update trip_stop set planned_arrival_time = planned_arrival_time + interval '16 hours',
                    planned_departure_time = planned_departure_time + interval '16 hours'
                where trip_id = ?
                """, DAY_TRIP);
        var after = lookups.lookup(new StaffLookupKey(StaffLookupKey.Kind.CONTACT_PHONE, SHARED_PHONE));
        assertThat(after.items()).extracting(r -> r.bookingReference()).containsExactly("BK-S02-NIGHT", "BK-S02-DAY");
        assertThat(after.items().get(1).plannedBoardingTime()).isEqualTo(Instant.parse("2026-11-20T18:00:00Z"));
        assertThat(jdbc.queryForObject("select boarding_time from booking where booking_id = ?", OffsetDateTime.class, day)
                .toInstant()).isEqualTo(Instant.parse("2026-11-20T02:00:00Z"));

        var firstOnly = readOnly(() -> records.lookup(new StaffLookupKey(StaffLookupKey.Kind.CONTACT_PHONE, SHARED_PHONE), 1));
        assertThat(firstOnly).extracting(r -> r.bookingReference()).containsExactly("BK-S02-NIGHT");
        assertThat(lookups.lookup(new StaffLookupKey(StaffLookupKey.Kind.TICKET_CODE, "tk-s02-day-01")).items())
                .extracting(r -> r.bookingReference()).containsExactly("BK-S02-DAY");
        assertThat(jdbc.queryForObject("select count(*) from ticket_check_in_audit", Integer.class)).isZero();
    }

    @Test
    void realStaffSessionChecksInExactlyOneTicketAndExpiredSessionIsUnauthorized() throws Exception {
        var booking = booking("BK-S03-HTTP", "Confirmed", DAY_TRIP, STOP_B, 1, STOP_C, 2, "Lê Văn Cường", SHARED_PHONE);
        var first = ticket(booking, SEAT_B1, "TK-S03-HTTP-01", "Lê Văn Cường", "B1");
        var second = ticket(booking, SEAT_B2, "TK-S03-HTTP-02", "Phạm Thị Dung", "B2");
        var session = login();

        var lookup = get("/api/v1/staff/booking-lookup?bookingReference=bk-s03-http", session.cookie());
        assertThat(lookup.statusCode()).isEqualTo(200);
        assertThat(json.readTree(lookup.body()).path("items").get(0).path("tickets")).hasSize(2);

        var review = get("/api/v1/staff/trips/" + DAY_TRIP + "/tickets/TK-S03-HTTP-01/check-in-eligibility",
                session.cookie());
        assertThat(review.statusCode()).isEqualTo(200);
        JsonNode facts = json.readTree(review.body());
        assertThat(facts.path("boardingStopId").asText()).isEqualTo(STOP_B.toString());
        assertThat(facts.path("boardingStopName").asText()).isEqualTo("Demo Stop B");
        assertThat(facts.path("seatCode").asText()).isEqualTo("B1");

        var saved = post("/api/v1/staff/trips/" + DAY_TRIP + "/check-ins", session,
                Map.of("ticketCode", "TK-S03-HTTP-01", "reviewedBoardingStopId", STOP_B.toString()));
        assertThat(saved.statusCode()).isEqualTo(200);
        assertThat(json.readTree(saved.body()).path("checkedInByStaffId").asText()).isEqualTo(STAFF.toString());
        assertThat(ticketStatus(first)).isEqualTo("CheckedIn");
        assertThat(ticketStatus(second)).isEqualTo("Valid");
        assertThat(jdbc.queryForMap("select boarding_stop_id, staff_account_id from ticket_check_in_audit where ticket_id = ?",
                first)).containsEntry("boarding_stop_id", STOP_B).containsEntry("staff_account_id", STAFF);

        var again = post("/api/v1/staff/trips/" + DAY_TRIP + "/check-ins", session,
                Map.of("ticketCode", "TK-S03-HTTP-01", "reviewedBoardingStopId", STOP_B.toString()));
        assertThat(again.statusCode()).isEqualTo(409);
        assertThat(json.readTree(again.body()).path("code").asText()).isEqualTo("ALREADY_CHECKED_IN");
        var wrongStop = post("/api/v1/staff/trips/" + DAY_TRIP + "/check-ins", session,
                Map.of("ticketCode", "TK-S03-HTTP-02", "reviewedBoardingStopId", STOP_A.toString()));
        assertThat(wrongStop.statusCode()).isEqualTo(422);
        assertThat(audits()).isEqualTo(1);

        long expired = System.currentTimeMillis() - 901_000L;
        jdbc.update("update spring_session set last_access_time = ?, expiry_time = ? where principal_name = ?",
                expired, expired + 900_000L, STAFF.toString());
        assertThat(get("/api/v1/staff/booking-lookup?bookingReference=BK-S03-HTTP", session.cookie()).statusCode())
                .isEqualTo(401);
    }

    @Test
    void concurrentConfirmationsOfOneTicketCreateOneCheckIn() throws Exception {
        var booking = booking("BK-S03-RACE", "Confirmed", DAY_TRIP, STOP_A, 0, STOP_C, 2, "Bùi Thị Hoa", SHARED_PHONE);
        var ticket = ticket(booking, SEAT_C1, "TK-S03-RACE-01", "Bùi Thị Hoa", "C1");
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Object> confirm = () -> {
                start.await();
                try {
                    return checkIns.checkIn(DAY_TRIP, "TK-S03-RACE-01", STOP_A, STAFF);
                } catch (CheckInRejectedException rejected) {
                    return rejected.reason();
                }
            };
            Future<Object> one = pool.submit(confirm);
            Future<Object> two = pool.submit(confirm);
            start.countDown();
            var results = List.of(one.get(20, TimeUnit.SECONDS), two.get(20, TimeUnit.SECONDS));
            assertThat(results).filteredOn(CheckInResult.class::isInstance).hasSize(1);
            assertThat(results).filteredOn(CheckInRejection.ALREADY_CHECKED_IN::equals).hasSize(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(ticketStatus(ticket)).isEqualTo("CheckedIn");
        assertThat(audits()).isEqualTo(1);
    }

    @Test
    void cancellationHoldingTripLockFirstMakesWaitingCheckInRejectTheTicket() throws Exception {
        var booking = booking("BK-S03-CANCEL", "Confirmed", DAY_TRIP, STOP_A, 0, STOP_C, 2, "Ngô Văn Khoa", SHARED_PHONE);
        var ticket = ticket(booking, SEAT_A1, "TK-S03-CANCEL-01", "Ngô Văn Khoa", "A1");
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            // Stand-in for P10/S04: same Trip → Booking → Ticket order, cancels while holding the Trip lock.
            Future<?> cancel = pool.submit(() -> write(() -> {
                tripOperations.lockTrip(DAY_TRIP);
                jdbc.update("update booking set status = 'Cancelled' where booking_id = ?", booking);
                jdbc.update("update ticket set status = 'Cancelled' where ticket_id = ?", ticket);
                locked.countDown();
                await(release);
                return null;
            }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Object> checkIn = pool.submit(() -> {
                try {
                    return checkIns.checkIn(DAY_TRIP, "TK-S03-CANCEL-01", STOP_A, STAFF);
                } catch (CheckInRejectedException rejected) {
                    return rejected.reason();
                }
            });
            waitForLockWaiter();
            release.countDown();
            cancel.get(20, TimeUnit.SECONDS);
            assertThat(checkIn.get(20, TimeUnit.SECONDS)).isEqualTo(CheckInRejection.TICKET_NOT_VALID);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
        assertThat(ticketStatus(ticket)).isEqualTo("Cancelled");
        assertThat(audits()).isZero();
    }

    @Test
    void checkInCommittedFirstIsVisibleToALaterCancellationUnderTheSameLock() {
        var booking = booking("BK-S03-FIRST", "Confirmed", DAY_TRIP, STOP_A, 0, STOP_C, 2, "Đỗ Thị Lan", SHARED_PHONE);
        var ticket = ticket(booking, SEAT_B1, "TK-S03-FIRST-01", "Đỗ Thị Lan", "B1");

        checkIns.checkIn(DAY_TRIP, "TK-S03-FIRST-01", STOP_A, STAFF);
        String seenByCanceller = write(() -> {
            tripOperations.lockTrip(DAY_TRIP);
            return jdbc.queryForObject("select status from ticket where ticket_id = ? for update", String.class, ticket);
        });

        assertThat(seenByCanceller).isEqualTo("CheckedIn");
        assertThat(audits()).isEqualTo(1);
    }

    @Test
    void auditFailureRollsBackTheTicketUpdate() {
        var booking = booking("BK-S03-ROLLBACK", "Confirmed", DAY_TRIP, STOP_A, 0, STOP_C, 2, "Trịnh Văn Minh", SHARED_PHONE);
        var ticket = ticket(booking, SEAT_B2, "TK-S03-ROLLBACK-01", "Trịnh Văn Minh", "B2");
        jdbc.execute("""
                create or replace function staff_it_fail_audit() returns trigger language plpgsql as $$
                begin raise exception 'forced audit failure'; end $$
                """);
        jdbc.execute("""
                create trigger staff_it_fail_audit before insert on ticket_check_in_audit
                for each row execute function staff_it_fail_audit()
                """);

        assertThatThrownBy(() -> checkIns.checkIn(DAY_TRIP, "TK-S03-ROLLBACK-01", STOP_A, STAFF))
                .isInstanceOf(StaffRecordsUnavailableException.class);
        assertThat(ticketStatus(ticket)).isEqualTo("Valid");
        assertThat(jdbc.queryForObject("select checked_in_at from ticket where ticket_id = ?", OffsetDateTime.class,
                ticket)).isNull();
        assertThat(audits()).isZero();
    }

    @Test
    void departedTripRejectsFirstStopButAllowsIntermediateBoarding() {
        var first = booking("BK-S03-DEP-A", "Confirmed", DAY_TRIP, STOP_A, 0, STOP_C, 2, "Hoàng Văn Em", SHARED_PHONE);
        ticket(first, SEAT_A1, "TK-S03-DEP-A", "Hoàng Văn Em", "A1");
        var middle = booking("BK-S03-DEP-B", "Confirmed", DAY_TRIP, STOP_B, 1, STOP_C, 2, "Võ Thị Giang", SHARED_PHONE);
        ticket(middle, SEAT_B1, "TK-S03-DEP-B", "Võ Thị Giang", "B1");
        jdbc.update("update trip set status = 'Departed' where trip_id = ?", DAY_TRIP);

        assertThatThrownBy(() -> checkIns.validate(DAY_TRIP, "TK-S03-DEP-A"))
                .isInstanceOfSatisfying(CheckInRejectedException.class,
                        e -> assertThat(e.reason()).isEqualTo(CheckInRejection.FIRST_STOP_AFTER_DEPARTURE));
        assertThat(checkIns.checkIn(DAY_TRIP, "TK-S03-DEP-B", STOP_B, STAFF).ticketCode()).isEqualTo("TK-S03-DEP-B");
        assertThatThrownBy(() -> checkIns.validate(NIGHT_TRIP, "TK-S03-DEP-B"))
                .isInstanceOfSatisfying(CheckInRejectedException.class,
                        e -> assertThat(e.reason()).isEqualTo(CheckInRejection.WRONG_TRIP));
        assertThat(audits()).isEqualTo(1);
    }

    private UUID booking(String reference, String status, UUID trip, UUID from, int fromIndex, UUID to, int toIndex,
                         String contactName, String phone) {
        var id = UUID.randomUUID();
        var held = OffsetDateTime.ofInstant(NOW.minusSeconds(3600), ZoneOffset.UTC);
        jdbc.update("""
                insert into booking (booking_id, passenger_account_id, trip_id, from_stop_id, to_stop_id,
                    from_stop_index, to_stop_index, status, total_amount_vnd, hold_created_at, expires_at,
                    booking_reference, contact_name, contact_email, contact_phone, boarding_time, alighting_time)
                values (?, ?, ?, ?, ?, ?, ?, ?, 250000, ?, ?, ?, ?, 'passenger@example.invalid', ?,
                    (select planned_departure_time from trip_stop where trip_id = ? and stop_id = ?),
                    (select planned_arrival_time from trip_stop where trip_id = ? and stop_id = ?))
                """, id, PASSENGER, trip, from, to, fromIndex, toIndex, status, held, held.plusMinutes(10),
                reference, contactName, phone, trip, from, trip, to);
        return id;
    }

    private UUID ticket(UUID booking, UUID seat, String code, String traveller, String label) {
        var bookingSeat = UUID.randomUUID();
        var ticket = UUID.randomUUID();
        var trip = jdbc.queryForObject("select trip_id from booking where booking_id = ?", UUID.class, booking);
        jdbc.update("""
                insert into booking_seat (booking_seat_id, booking_id, physical_seat_id, traveller_name,
                    fare_amount_vnd, seat_label) values (?, ?, ?, ?, 250000, ?)
                """, bookingSeat, booking, seat, traveller, label);
        jdbc.update("""
                insert into ticket (ticket_id, booking_seat_id, booking_id, trip_id, physical_seat_id, ticket_code,
                    status, issued_at) values (?, ?, ?, ?, ?, ?, 'Valid', ?)
                """, ticket, bookingSeat, booking, trip, seat, code,
                OffsetDateTime.ofInstant(NOW.minusSeconds(1800), ZoneOffset.UTC));
        return ticket;
    }

    private void paid(UUID booking) {
        var attempt = UUID.randomUUID();
        var row = jdbc.queryForMap("select total_amount_vnd, expires_at from booking where booking_id = ?", booking);
        jdbc.update("""
                insert into payment_attempt (attempt_id, booking_id, passenger_account_id, request_key, reference,
                    ordinal, amount_vnd, status, created_at, expires_at, ip_address, next_query_at)
                values (?, ?, ?, ?, ?, 1, ?, 'Succeeded', ?, ?, '127.0.0.1', ?)
                """, attempt, booking, PASSENGER, UUID.randomUUID(), "PAY" + attempt.toString().substring(0, 8),
                row.get("total_amount_vnd"), OffsetDateTime.ofInstant(NOW.minusSeconds(3500), ZoneOffset.UTC),
                row.get("expires_at"), OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC));
        jdbc.update("""
                insert into payment_transaction (transaction_id, attempt_id, provider_transaction_id, amount_vnd,
                    paid_at, verified_at) values (?, ?, '310001', ?, ?, ?)
                """, UUID.randomUUID(), attempt, row.get("total_amount_vnd"),
                OffsetDateTime.ofInstant(NOW.minusSeconds(3400), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(NOW.minusSeconds(3400), ZoneOffset.UTC));
    }

    private String ticketStatus(UUID ticket) {
        return jdbc.queryForObject("select status from ticket where ticket_id = ?", String.class, ticket);
    }

    private int audits() {
        return jdbc.queryForObject("select count(*) from ticket_check_in_audit", Integer.class);
    }

    private <T> T readOnly(java.util.function.Supplier<T> work) {
        var template = new TransactionTemplate(transactions);
        template.setReadOnly(true);
        template.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        return template.execute(status -> work.get());
    }

    private <T> T write(java.util.function.Supplier<T> work) {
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
        throw new AssertionError("Check-in never waited for the Trip lock");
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

    private Session login() throws Exception {
        var bootstrap = get("/api/session/csrf", null);
        var cookie = cookie(bootstrap);
        var token = json.readTree(bootstrap.body()).path("token").asText();
        var login = client.send(request("/api/v1/auth/login", cookie).header("Content-Type", "application/json")
                .header("X-CSRF-TOKEN", token)
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(
                        Map.of("email", STAFF_EMAIL, "password", STAFF_PASSWORD)))).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(login.statusCode()).isEqualTo(200);
        assertThat(json.readTree(login.body()).path("role").asText()).isEqualTo("STAFF");
        var authenticated = cookie(login);
        var csrf = get("/api/session/csrf", authenticated);
        return new Session(authenticated, json.readTree(csrf.body()).path("token").asText());
    }

    private HttpResponse<String> get(String path, String cookie) throws Exception {
        return client.send(request(path, cookie).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, Session session, Map<String, String> body) throws Exception {
        return client.send(request(path, session.cookie()).header("Content-Type", "application/json")
                .header("X-CSRF-TOKEN", session.csrf())
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder request(String path, String cookie) {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        return cookie == null ? builder : builder.header("Cookie", cookie);
    }

    private static String cookie(HttpResponse<String> response) {
        return response.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
    }

    private record Session(String cookie, String csrf) {
    }
}
