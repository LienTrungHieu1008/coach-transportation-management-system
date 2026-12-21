package vn.edu.team11.coach.booking.infrastructure;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.sql.DataSource;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.session.jdbc.JdbcIndexedSessionRepository;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import vn.edu.team11.coach.booking.application.BookingExpiryService;
import vn.edu.team11.coach.booking.application.BookingHoldService;
import vn.edu.team11.coach.booking.application.PaymentService;
import vn.edu.team11.coach.booking.contract.BookingInputs;
import vn.edu.team11.coach.booking.domain.BookingProblem;
import vn.edu.team11.coach.booking.domain.BookingSelection;
import vn.edu.team11.coach.trip.contract.TripStatus;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.flyway.schemas=booking_p09_test", "spring.flyway.default-schema=booking_p09_test",
        "spring.datasource.hikari.schema=booking_p09_test", "booking.expiry.cleanup.enabled=false",
        "booking.payment.recovery.enabled=false"
})
@AutoConfigureMockMvc
@Import({BookingHoldIT.Inputs.class, PaymentWorkflowIT.Inputs.class})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PaymentWorkflowIT {
    static final UUID PASSENGER = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa1");
    static final UUID OTHER = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa2");
    static final UUID TRIP = UUID.fromString("11111111-1111-4111-8111-111111111111");
    static final UUID A = UUID.fromString("22222222-2222-4222-8222-222222222222");
    static final UUID C = UUID.fromString("99999999-9999-4999-8999-999999999999");
    static final UUID SEAT = UUID.fromString("77777777-7777-4777-8777-777777777777");
    static final Instant NOW = Instant.parse("2026-11-19T00:08:00Z");
    static final String SECRET = "sandbox-payment-test-secret";
    static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    static final AtomicReference<String> QUERY_STATUS = new AtomicReference<>("00");
    static final AtomicReference<Runnable> STATUS_HOOK = new AtomicReference<>(() -> {});
    static final AtomicReference<Runnable> LOCK_HOOK = new AtomicReference<>(() -> {});
    static final AtomicReference<CountDownLatch> QUERY_ENTERED = new AtomicReference<>();
    static final AtomicReference<CountDownLatch> QUERY_RELEASE = new AtomicReference<>();
    static final HttpServer PROVIDER = provider();
    final AtomicReference<Instant> time = new AtomicReference<>(NOW);
    @LocalServerPort int port;
    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired BookingHoldService bookings;
    @Autowired PaymentService payments;
    @Autowired PaymentRepository repository;
    @Autowired vn.edu.team11.coach.booking.contract.BookingQueryPort ticketQueries;
    @Autowired BookingExpiryService expiry;
    @Autowired PlatformTransactionManager transactions;
    @Autowired BookingHoldIT.Hooks hooks;
    @Autowired JdbcIndexedSessionRepository sessions;
    @MockitoBean(name = "bookingClock") Clock clock;

    @AfterAll void close() { PROVIDER.stop(0); jdbc.execute("drop schema booking_p09_test cascade"); }
    @BeforeEach void seed() {
        jdbc.execute("truncate identity_account, route, stop, vehicle cascade");
        new ResourceDatabasePopulator(new ClassPathResource("fixtures/identity_accounts.sql"),
                new ClassPathResource("fixtures/trip_demo.sql")).execute(dataSource);
        time.set(NOW);
        STATUS_HOOK.set(() -> {});
        when(clock.instant()).thenAnswer(invocation -> time.get());
        hooks.fare.set(250000);
        hooks.afterLock = () -> {};
        QUERY_STATUS.set("00"); QUERY_ENTERED.set(null); QUERY_RELEASE.set(null); LOCK_HOOK.set(() -> {});
    }

    @Test void summaryKeepsSuccess() {
        UUID b = booking();
        assertThat(JSON.valueToTree(payments.status(PASSENGER, b)).get("paymentStatus")).isNotNull().isEqualTo(JSON.nullNode());
        var first = attempt(b);
        assertThat(JSON.valueToTree(payments.status(PASSENGER, b)).path("paymentStatus").asText()).isEqualTo("Pending");
        payments.ipn(callback(first.reference(), "10001", "99", "02", 500000));
        assertThat(payments.status(PASSENGER, b).paymentStatus()).isEqualTo("Failed");
        var second = attempt(b);
        payments.ipn(callback(second.reference(), "10002", "24", "02", 500000));
        assertThat(payments.status(PASSENGER, b).paymentStatus()).isEqualTo("Cancelled");
        var third = attempt(b);
        payments.ipn(callback(first.reference(), "10001", "00", "00", 500000));
        payments.ipn(callback(third.reference(), "10003", "99", "02", 500000));
        assertThat(JSON.valueToTree(payments.status(PASSENGER, b)).path("paymentStatus").asText()).isEqualTo("Succeeded");
        assertThat(count("ticket")).isEqualTo(2);
    }

    @Test void expiredResultIsUnknown() {
        UUID b = booking();
        var a = attempt(b);
        time.set(a.expiresAt());
        assertThat(JSON.valueToTree(payments.status(PASSENGER, b)).path("paymentStatus").asText()).isEqualTo("Unknown");
        assertThat(repository.attempt(a.attemptId()).status()).isEqualTo("Pending");
        assertThat(repository.booking(b, false).status()).isEqualTo("Pending");
        assertThat(count("ticket")).isZero();
    }

    @Test void ticketKeys() {
        var a = attempt(booking());
        payments.ipn(callback(a.reference(), "10001", "00", "00", 500000));
        assertThat(jdbc.queryForObject("select count(*) from ticket t join booking b using(booking_id) "
                + "join booking_seat s using(booking_seat_id) where t.trip_id=b.trip_id and t.physical_seat_id=s.physical_seat_id", Long.class)).isEqualTo(2);
        assertThatThrownBy(() -> jdbc.update("update ticket set trip_id=?", UUID.randomUUID()))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("update ticket set physical_seat_id=?", SEAT))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        var ticket = repository.tickets(repository.attempt(a.attemptId()).booking()).getFirst();
        jdbc.update("update ticket set ticket_code='TK-LEGACY1' where ticket_id=?", ticket.ticketId());
        assertThat(repository.ticketByCode("tk-legacy1").ticketId()).isEqualTo(ticket.ticketId());
    }

    @Test void auditKeys() {
        UUID b = booking();
        var a = attempt(b);
        payments.ipn(callback(a.reference(), "10001", "00", "00", 500000));
        var ticket = repository.tickets(b).getFirst();
        jdbc.update("update ticket set status='CheckedIn',checked_in_at=issued_at,checked_in_by_staff_id=? where ticket_id=?",
                PASSENGER, ticket.ticketId());
        String insert = """
                insert into ticket_check_in_audit(check_in_id,ticket_id,staff_account_id,checked_in_at,
                    booking_id,trip_id,boarding_stop_id)
                select ?,ticket_id,?,checked_in_at,?,?,? from ticket where ticket_id=?
                """;
        assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID(), PASSENGER, UUID.randomUUID(), TRIP, A, ticket.ticketId()))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID(), PASSENGER, b, UUID.randomUUID(), A, ticket.ticketId()))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID(), PASSENGER, b, TRIP, C, ticket.ticketId()))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID(), OTHER, b, TRIP, A, ticket.ticketId()))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        jdbc.update(insert, UUID.randomUUID(), PASSENGER, b, TRIP, A, ticket.ticketId());
        assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID(), PASSENGER, b, TRIP, A, ticket.ticketId()))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(count("ticket_check_in_audit")).isEqualTo(1);
    }

    @Test void summaryFailure() throws Exception {
        UUID b = booking();
        jdbc.execute("alter table payment_transaction rename to hidden_payment");
        try {
            mvc.perform(get("/api/v1/bookings/{id}/payment-status", b)
                    .with(user(PASSENGER.toString()).roles("PASSENGER")))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("PAYMENT_UNAVAILABLE"));
        } finally {
            jdbc.execute("alter table hidden_payment rename to payment_transaction");
        }
    }

    @Test void numericProviderIdVariantsAreOnePayment() {
        var a = attempt(booking());
        payments.ipn(callback(a.reference(), "000123", "00", "00", 500000));
        payments.ipn(callback(a.reference(), "123", "00", "00", 500000));
        assertThat(count("payment_transaction")).isEqualTo(1);
        assertThat(count("refund_request")).isZero();
        assertThat(count("ticket")).isEqualTo(2);
    }

    @Test void expiryWhileReadingTripDoesNotIssueTickets() {
        UUID b = booking();
        var a = attempt(b);
        STATUS_HOOK.set(() -> time.set(a.expiresAt()));
        payments.ipn(callback(a.reference(), "123", "00", "00", 500000));
        assertThat(count("ticket")).isZero();
        assertThat(count("refund_request")).isEqualTo(1);
    }

    @Test void frozenPaymentAccountAndAmountCannotDivergeFromBooking() {
        var a = attempt(booking());
        assertThatThrownBy(() -> jdbc.update("update payment_attempt set amount_vnd=1 where attempt_id=?", a.attemptId()))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("update payment_attempt set passenger_account_id=? where attempt_id=?", OTHER, a.attemptId()))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    @Test void checkedInTicketRequiresStaffAndTime() {
        var a = attempt(booking());
        payments.ipn(callback(a.reference(), "123", "00", "00", 500000));
        assertThatThrownBy(() -> jdbc.update("update ticket set status='CheckedIn'"))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    @Test void expiredQueryWorkerCannotClearNewClaim() {
        var a = attempt(booking());
        var tx = new TransactionTemplate(transactions);
        var old = tx.execute(t -> repository.claimQueries(NOW.plusSeconds(30), NOW.plusSeconds(40), 1)).getFirst();
        var fresh = tx.execute(t -> repository.claimQueries(NOW.plusSeconds(41), NOW.plusSeconds(90), 1)).getFirst();
        repository.queried(old, NOW.plusSeconds(100), true);
        assertThat(jdbc.queryForObject("select claim_token from payment_attempt where attempt_id=?", UUID.class, a.attemptId()))
                .isEqualTo(fresh.token());
        assertThat(jdbc.queryForObject("select result_unknown from payment_attempt where attempt_id=?", Boolean.class, a.attemptId())).isFalse();
        repository.queried(fresh, NOW.plusSeconds(110), true);
        repository.queried(old, NOW.plusSeconds(120), false);
        assertThat(jdbc.queryForObject("select result_unknown from payment_attempt where attempt_id=?", Boolean.class, a.attemptId())).isTrue();
        assertThat(jdbc.queryForObject("select claim_token from payment_attempt where attempt_id=?", UUID.class, a.attemptId())).isNull();
    }

    @Test void failingInboxBacksOffAndStaleWorkerCannotClearNewClaim() {
        var a = attempt(booking());
        UUID id = repository.receive(a.attemptId(), "broken", "invalid-json", NOW);
        var tx = new TransactionTemplate(transactions);
        var old = tx.execute(t -> repository.claimInbox(NOW, NOW.plusSeconds(1), 1)).getFirst();
        var fresh = tx.execute(t -> repository.claimInbox(NOW.plusSeconds(2), NOW.plusSeconds(60), 1)).getFirst();
        repository.finishInbox(old, NOW, "APPLY_FAILED");
        assertThat(jdbc.queryForObject("select claim_token from payment_inbox where inbox_id=?", UUID.class, id)).isEqualTo(fresh.token());
        repository.finishInbox(fresh, NOW.plusSeconds(30), "APPLY_FAILED");
        UUID next = repository.receive(a.attemptId(), "next", "{}", NOW.plusSeconds(3));
        var due = tx.execute(t -> repository.claimInbox(NOW.plusSeconds(4), NOW.plusSeconds(60), 1));
        assertThat(due).extracting(PaymentRepository.InboxClaim::id).containsExactly(next);
        assertThat(jdbc.queryForObject("select retry_count from payment_inbox where inbox_id=?", Integer.class, id)).isEqualTo(1);
    }

    @Test void ticketLookupIsCaseInsensitiveAndValidCannotKeepCheckInDetails() {
        var a = attempt(booking());
        payments.ipn(callback(a.reference(), "123", "00", "00", 500000));
        var ticket = repository.tickets(repository.attempt(a.attemptId()).booking()).getFirst();
        assertThat(repository.ticketByCode(ticket.ticketCode().toLowerCase(java.util.Locale.ROOT))).isEqualTo(ticket);
        assertThatThrownBy(() -> jdbc.update("update ticket set checked_in_at=issued_at,checked_in_by_staff_id=? where ticket_id=?", PASSENGER, ticket.ticketId()))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    @Test void ticketCountsIncludeCheckedInExcludeCancelledAndRequireCallerTransaction() {
        var a = attempt(booking());
        payments.ipn(callback(a.reference(), "123", "00", "00", 500000));
        UUID ticket = jdbc.queryForObject("select ticket_id from ticket order by ticket_id limit 1", UUID.class);
        jdbc.update("update ticket set status='CheckedIn',checked_in_at=issued_at,checked_in_by_staff_id=? where ticket_id=?", PASSENGER, ticket);
        var tx = new TransactionTemplate(transactions);
        tx.setReadOnly(true);
        UUID noTickets = UUID.randomUUID();
        var counts = tx.execute(t -> ticketQueries.getTicketCountsByTripIds(List.of(TRIP, noTickets)));
        assertThat(counts.get(TRIP)).isEqualTo(new vn.edu.team11.coach.booking.contract.TripTicketCounts(2, 1));
        assertThat(counts.get(noTickets)).isEqualTo(new vn.edu.team11.coach.booking.contract.TripTicketCounts(0, 0));
        jdbc.update("update ticket set status='Cancelled' where ticket_id<>?", ticket);
        var after = tx.execute(t -> ticketQueries.getTicketCountsByTripIds(List.of(TRIP)));
        assertThat(after.get(TRIP)).isEqualTo(new vn.edu.team11.coach.booking.contract.TripTicketCounts(1, 1));
        assertThatThrownBy(() -> ticketQueries.getTicketCountsByTripIds(List.of(TRIP)))
                .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
        new TransactionTemplate(transactions).executeWithoutResult(t -> {
            jdbc.execute("alter table ticket rename to ticket_unavailable");
            assertThatThrownBy(() -> ticketQueries.getTicketCountsByTripIds(List.of(TRIP)))
                    .isInstanceOf(vn.edu.team11.coach.booking.contract.BookingTicketRetrievalException.class);
            t.setRollbackOnly();
        });
    }

    @Test void refundObligationsGrowToTargetWithoutOverwritingCompletedHistory() {
        UUID b = booking();
        var a = attempt(b);
        payments.ipn(callback(a.reference(), "123", "00", "00", 500000));
        UUID source = jdbc.queryForObject("select transaction_id from payment_transaction", UUID.class);
        var tx = new TransactionTemplate(transactions);
        tx.executeWithoutResult(t -> {
            repository.booking(b, true);
            repository.review(repository.attempt(a.attemptId()), source, 450000L, "PASSENGER_CANCELLATION", NOW);
        });
        jdbc.update("update refund_request set status='Completed'");
        tx.executeWithoutResult(t -> {
            repository.booking(b, true);
            repository.review(repository.attempt(a.attemptId()), source, 500000L, "FULL_REPAYMENT", NOW);
        });
        assertThat(jdbc.queryForObject("select sum(requested_amount_vnd) from refund_request", Long.class)).isEqualTo(500000);
        assertThat(count("refund_request")).isEqualTo(2);
        assertThat(jdbc.queryForObject("select requested_amount_vnd from refund_request where status='Completed'", Long.class)).isEqualTo(450000);
    }

    @Test void refundCannotExceedVerifiedMoney() {
        UUID b = booking();
        var a = attempt(b);
        payments.ipn(callback(a.reference(), "123", "00", "00", 500000));
        UUID source = jdbc.queryForObject("select transaction_id from payment_transaction", UUID.class);
        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(t -> {
            repository.booking(b, true);
            repository.review(repository.attempt(a.attemptId()), source, 500001L, "INVALID_REPAYMENT", NOW);
        })).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class).hasMessage("Refund exceeds verified payment");
        assertThat(count("refund_request")).isZero();
    }

    UUID booking() {
        var ids = jdbc.queryForList("select physical_seat_id from physical_seat order by physical_seat_id limit 2", UUID.class);
        var selection = new BookingSelection(TRIP, A, C, ids.stream().map(id -> new BookingSelection.Seat(id, "Passenger")).toList());
        return bookings.create(PASSENGER, selection, 500000, UUID.randomUUID()).booking().bookingId();
    }
    PaymentService.AttemptView attempt(UUID booking) { return payments.create(PASSENGER, booking, UUID.randomUUID(), "127.0.0.1"); }
    String path(UUID booking) { return "/api/v1/bookings/" + booking; }
    long count(String table) { return jdbc.queryForObject("select count(*) from " + table, Long.class); }

    @Test void realHttpSessionCreatesAttemptAndPublicIpnConfirmsWithoutCookie() throws Exception {
        UUID booking = booking();
        String sessionId = loginSession(sessions);
        String cookie = "SESSION=" + Base64.getEncoder().encodeToString(sessionId.getBytes(StandardCharsets.UTF_8));
        var http = HttpClient.newHttpClient();
        var csrf = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/session/csrf"))
                .header("Cookie", cookie).GET().build(), HttpResponse.BodyHandlers.ofString());
        var token = JSON.readTree(csrf.body());
        String key = UUID.randomUUID().toString();
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path(booking) + "/payment-attempts"))
                .header("Cookie", cookie).header(token.get("headerName").asText(), token.get("token").asText())
                .header("Idempotency-Key", key).POST(HttpRequest.BodyPublishers.noBody()).build();
        var created = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(created.statusCode()).isEqualTo(201);
        var body = JSON.readTree(created.body());
        String reference = body.get("reference").asText();
        assertThat(body.get("checkoutUrl").asText()).startsWith("https://sandbox.vnpayment.vn/");
        sessions.deleteById(sessionId);
        String query = encoded(callback(reference, "10001", "00", "00", 500000));
        var callback = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/payments/vnpay/ipn?" + query)).GET().build();
        var received = http.send(callback, HttpResponse.BodyHandlers.ofString());
        assertThat(JSON.readTree(received.body()).get("RspCode").asText()).isEqualTo("00");
        assertThat(JSON.readTree(http.send(callback, HttpResponse.BodyHandlers.ofString()).body()).get("RspCode").asText()).isEqualTo("02");
        assertThat(count("ticket")).isEqualTo(2);
        assertThat(payments.status(PASSENGER, booking).bookingStatus()).isEqualTo("Confirmed");
        assertThat(http.send(request, HttpResponse.BodyHandlers.ofString()).statusCode()).isIn(401,403);
    }

    @Test void retryAfterLostResponseKeepsAttemptReferenceUrlAndExpiry() {
        UUID b = booking(), key = UUID.randomUUID();
        var first = payments.create(PASSENGER,b,key,"127.0.0.1");
        time.set(NOW.plusSeconds(10));
        var retry = payments.create(PASSENGER,b,key,"192.0.2.1");
        assertThat(retry.created()).isFalse();
        assertThat(retry.attemptId()).isEqualTo(first.attemptId());
        assertThat(retry.checkoutUrl()).isEqualTo(first.checkoutUrl());
        assertThat(retry.expiresAt()).isEqualTo(first.expiresAt());
        assertThat(count("payment_attempt")).isEqualTo(1);
    }

    @Test void pendingBlocksNewAttemptsAndThreeTerminalAttemptsExhaustLimit() {
        UUID b = booking();
        for (int ordinal=1; ordinal<=3; ordinal++) {
            var a = attempt(b);
            assertThat(a.attemptOrdinal()).isEqualTo(ordinal);
            code(() -> attempt(b), "PAYMENT_PENDING");
            payments.ipn(callback(a.reference(), "0", "24", "02", 500000));
        }
        code(() -> attempt(b), "PAYMENT_ATTEMPTS_EXHAUSTED");
        assertThat(count("ticket")).isZero();
    }

    @Test void keyCannotBeReusedForAnotherBookingAndOwnershipDoesNotLeak() {
        UUID b = booking(), key = UUID.randomUUID();
        payments.create(PASSENGER,b,key,"127.0.0.1");
        jdbc.update("update seat_allocation set released_at = now() where booking_id = ?",b);
        UUID other = booking();
        code(() -> payments.create(PASSENGER,other,key,"127.0.0.1"),"IDEMPOTENCY_CONFLICT");
        code(() -> payments.status(OTHER,b),"BOOKING_NOT_FOUND");
        code(() -> payments.status(OTHER,UUID.randomUUID()),"BOOKING_NOT_FOUND");
        assertThat(count("payment_attempt")).isEqualTo(1);
    }

    @ParameterizedTest @ValueSource(longs = {599,600,601})
    void expiryBoundaryUsesProcessingTimeEvenWhenProviderPaidEarlier(long seconds) {
        UUID b = booking(); var a = attempt(b);
        time.set(NOW.plusSeconds(seconds));
        payments.ipn(callback(a.reference(),"20001","00","00",500000));
        var state = payments.status(PASSENGER,b);
        assertThat(state.attempts().getFirst().status()).isEqualTo("Succeeded");
        if (seconds < 600) {
            assertThat(state.bookingStatus()).isEqualTo("Confirmed"); assertThat(state.tickets()).hasSize(2);
        } else {
            assertThat(state.bookingStatus()).isEqualTo("Pending"); assertThat(state.tickets()).isEmpty();
            assertThat(state.refunds()).singleElement().satisfies(r -> assertThat(r.requestedAmountVnd()).isEqualTo(500000));
        }
    }

    @Test void existingHoldCanStartPaymentAfterSalesCutoff() {
        var departure = jdbc.queryForObject(
                "select planned_departure_time from trip_stop where trip_id=? and stop_id=?",
                java.time.OffsetDateTime.class, TRIP, A).toInstant();
        var cutoff = departure.minusSeconds(30 * 60);
        time.set(cutoff.minusSeconds(30));
        UUID b = booking();
        time.set(cutoff.plusSeconds(1));
        // Inactive vehicles block new sale, without invalidating a previously accepted hold.
        jdbc.update("update vehicle set is_active=false where vehicle_id=(select vehicle_id from trip where trip_id=?)", TRIP);
        assertThat(attempt(b).attemptId()).isNotNull();
        assertThat(count("payment_attempt")).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Departed", "Completed", "Cancelled"})
    void tripNoLongerScheduledCannotStartPayment(String status) {
        UUID bookingId = booking();
        jdbc.update("update trip set status=? where trip_id=?", status, TRIP);

        code(() -> attempt(bookingId), "BOOKING_NOT_PAYABLE");
        assertThat(count("payment_attempt")).isZero();
        assertThat(count("ticket")).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Departed", "Completed"})
    void paymentReceivedAfterTripLeavesScheduledIsRecordedWithoutTickets(String status) {
        UUID bookingId = booking();
        var payment = attempt(bookingId);
        jdbc.update("update trip set status=? where trip_id=?", status, TRIP);

        var notification = callback(payment.reference(), "20003", "00", "00", 500000);
        payments.ipn(notification);
        payments.ipn(notification);

        assertThat(count("payment_transaction")).isEqualTo(1);
        assertThat(count("reconciliation_case")).isEqualTo(1);
        assertThat(count("refund_request")).isEqualTo(1);
        assertThat(count("ticket")).isZero();
        assertThat(jdbc.queryForObject("select status from booking where booking_id=?", String.class, bookingId))
                .isNotEqualTo("Confirmed");
    }

    @Test void expiredCancelledReleasedAndCancelledTripNeverIssueTickets() {
        for (String scenario : List.of("expired", "cancelled", "released", "trip")) {
            seed(); UUID b = booking(); var a = attempt(b);
            switch (scenario) {
                case "expired" -> {time.set(NOW.plusSeconds(600)); expiry.expireDueBookings();}
                case "cancelled" -> jdbc.update("update booking set status='Cancelled' where booking_id=?",b);
                case "released" -> jdbc.update("update seat_allocation set released_at=now() where booking_id=?",b);
                case "trip" -> jdbc.update("update trip set status='Cancelled' where trip_id=?",TRIP);
            }
            payments.ipn(callback(a.reference(),"20002","00","00",500000));
            payments.ipn(callback(a.reference(),"20002","00","00",500000));
            assertThat(count("ticket")).isZero(); assertThat(count("payment_transaction")).isEqualTo(1);
            assertThat(count("refund_request")).isEqualTo(1);
        }
    }

    @Test void extraSuccessAndOldFailurePreserveTicketsAndCreateOneRepayment() {
        UUID b=booking(); var a=attempt(b);
        payments.ipn(callback(a.reference(),"30001","00","00",500000));
        payments.ipn(callback(a.reference(),"30002","00","00",500000));
        payments.ipn(callback(a.reference(),"30002","00","00",500000));
        payments.ipn(callback(a.reference(),"0","99","02",500000));
        assertThat(count("ticket")).isEqualTo(2); assertThat(count("payment_transaction")).isEqualTo(2);
        assertThat(count("refund_request")).isEqualTo(1);
        assertThat(payments.status(PASSENGER,b).attempts().getFirst().status()).isEqualTo("Succeeded");
    }

    @Test void invalidSignatureDoesNotMutateAndSignedAmountMismatchIsFlagged() throws Exception {
        UUID b=booking();var a=attempt(b);
        var forged=callback(a.reference(),"40001","00","00",500000);forged.set("vnp_SecureHash","0".repeat(128));
        mvc.perform(get("/api/v1/payments/vnpay/ipn").params(forged)).andExpect(status().isOk()).andExpect(jsonPath("$.RspCode").value("97"));
        assertThat(count("payment_inbox")).isZero();assertThat(count("reconciliation_case")).isZero();
        mvc.perform(get("/api/v1/payments/vnpay/ipn").params(callback(a.reference(),"40001","00","00",500001)))
                .andExpect(jsonPath("$.RspCode").value("04"));
        assertThat(count("reconciliation_case")).isEqualTo(1);assertThat(count("ticket")).isZero();
        assertThat(count("payment_transaction")).isZero();
    }

    @Test void returnNeverWritesAndUnknownReferenceHasProviderEnvelope() throws Exception {
        UUID b=booking();var a=attempt(b);
        String lookup = "/api/v1/payments/" + a.reference() + "/booking";
        mvc.perform(get(lookup).with(user(PASSENGER.toString()).roles("PASSENGER")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.bookingId").value(b.toString()));
        mvc.perform(get(lookup).with(user(UUID.randomUUID().toString()).roles("PASSENGER")))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/payments/vnpay/return").params(callback(a.reference(),"50001","00","00",500000)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.status").value("CHECK_PAYMENT_STATUS"));
        assertThat(count("ticket")).isZero();assertThat(count("payment_inbox")).isZero();
        mvc.perform(get("/api/v1/payments/vnpay/ipn").params(callback("UNKNOWN","50001","00","00",500000)))
                .andExpect(jsonPath("$.RspCode").value("01"));
    }

    @Test void ticketWriteFailureRollsBackMoneyAndConfirmationButInboxSurvivesForRecovery() {
        UUID b=booking();var a=attempt(b);
        jdbc.execute("alter table ticket add constraint force_payment_failure check (false)");
        try {
            assertThatThrownBy(() -> payments.ipn(callback(a.reference(),"60001","00","00",500000)))
                    .isInstanceOf(org.springframework.dao.DataAccessException.class);
            assertThat(count("payment_inbox")).isEqualTo(1);assertThat(count("payment_transaction")).isZero();
            assertThat(payments.status(PASSENGER,b).bookingStatus()).isEqualTo("Pending");
        } finally {jdbc.execute("alter table ticket drop constraint force_payment_failure");}
        recover();
        assertThat(count("ticket")).isEqualTo(2);assertThat(count("payment_transaction")).isEqualTo(1);
    }

    @Test void concurrentCallbacksAndConcurrentCreateAreIdempotent() throws Exception {
        UUID b=booking(), key=UUID.randomUUID();
        try(var pool=Executors.newFixedThreadPool(2)) {
            var start=new CountDownLatch(1);
            var one=pool.submit(() -> {await(start);return payments.create(PASSENGER,b,key,"127.0.0.1");});
            var two=pool.submit(() -> {await(start);return payments.create(PASSENGER,b,key,"127.0.0.1");});start.countDown();
            var a=one.get(10,TimeUnit.SECONDS);assertThat(two.get(10,TimeUnit.SECONDS).attemptId()).isEqualTo(a.attemptId());
            var gate=new CountDownLatch(1);
            var first=pool.submit(() -> {await(gate);return payments.ipn(callback(a.reference(),"70001","00","00",500000));});
            var second=pool.submit(() -> {await(gate);return payments.ipn(callback(a.reference(),"70001","00","00",500000));});gate.countDown();
            assertThat(List.of(first.get(10,TimeUnit.SECONDS),second.get(10,TimeUnit.SECONDS))).containsExactlyInAnyOrder("00","02");
        }
        assertThat(count("payment_attempt")).isEqualTo(1);assertThat(count("ticket")).isEqualTo(2);
    }

    @Test void missingIpnIsRecoveredThroughRealHttpQueryAndRacesSafelyWithIpn() throws Exception {
        UUID b=booking();var a=attempt(b);payments.requestReconciliation(PASSENGER,b);
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        QUERY_ENTERED.set(entered);QUERY_RELEASE.set(release);
        try(var pool=Executors.newSingleThreadExecutor()) {
            var worker=pool.submit(this::recover);
            assertThat(entered.await(10,TimeUnit.SECONDS)).isTrue();
            payments.ipn(callback(a.reference(),"90001","00","00",500000));
            release.countDown();worker.get(10,TimeUnit.SECONDS);
        } finally {release.countDown();}
        assertThat(count("payment_transaction")).isEqualTo(1);assertThat(count("ticket")).isEqualTo(2);
    }

    @Test void providerTimeoutMalformedSignatureAndUnknownStayPendingAndNeverPermitParallelRetry() {
        for(String outcome:List.of("http-error","invalid-signature","unknown","not-found","wrong-amount","wrong-reference","malformed")) {
            seed();UUID b=booking();attempt(b);payments.requestReconciliation(PASSENGER,b);QUERY_STATUS.set(outcome);recover();
            assertThat(payments.status(PASSENGER,b).attempts().getFirst().status()).isEqualTo("Pending");
            assertThat(payments.status(PASSENGER,b).paymentStatus()).isEqualTo("Unknown");
            code(() -> attempt(b),"PAYMENT_PENDING");assertThat(count("ticket")).isZero();
        }
        time.set(NOW.plus(Duration.ofHours(25)));payments.requestReconciliation(PASSENGER,repository.byReference(
                jdbc.queryForObject("select reference from payment_attempt",String.class)).booking());recover();
        assertThat(count("reconciliation_case")).isEqualTo(1);
    }

    @Test void expiryWhileQueryIsInFlightDoesNotDependOnBrowserSession() throws Exception {
        UUID b=booking();attempt(b);payments.requestReconciliation(PASSENGER,b);
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);QUERY_ENTERED.set(entered);QUERY_RELEASE.set(release);
        try(var pool=Executors.newSingleThreadExecutor()) {
            var worker=pool.submit(this::recover);assertThat(entered.await(10,TimeUnit.SECONDS)).isTrue();
            time.set(NOW.plusSeconds(600));expiry.expireDueBookings();release.countDown();worker.get(10,TimeUnit.SECONDS);
        } finally {release.countDown();}
        assertThat(payments.status(PASSENGER,b).bookingStatus()).isEqualTo("Expired");
        assertThat(count("ticket")).isZero();assertThat(count("refund_request")).isEqualTo(1);
    }

    @Test void timeoutAndTwoRecoveryWorkersDoNotProduceParallelAttemptsOrDropMoney() throws Exception {
        UUID b = booking();
        attempt(b);
        payments.requestReconciliation(PASSENGER, b);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        QUERY_ENTERED.set(entered);
        QUERY_RELEASE.set(release);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var worker = pool.submit(this::recover);
            assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue();
            pool.submit(this::recover).get(5, TimeUnit.SECONDS);
            worker.get(5, TimeUnit.SECONDS);
            assertThat(payments.status(PASSENGER, b).attempts().getFirst().status()).isEqualTo("Pending");
            code(() -> attempt(b), "PAYMENT_PENDING");
            release.countDown();
        } finally { release.countDown(); }
        var a = repository.attempts(b).getFirst();
        payments.ipn(callback(a.reference(), "90001", "00", "00", 500000));
        assertThat(count("payment_transaction")).isEqualTo(1);
        assertThat(count("ticket")).isEqualTo(2);
    }

    @Test void backendFailureBeforeApplyingRetainsInboxAndReturnsRetryableProviderCode() throws Exception {
        UUID b = booking();
        var a = attempt(b);
        LOCK_HOOK.set(() -> { throw new IllegalStateException("Simulated process interruption"); });
        mvc.perform(get("/api/v1/payments/vnpay/ipn").params(callback(a.reference(), "80001", "00", "00", 500000)))
                .andExpect(jsonPath("$.RspCode").value("99"));
        assertThat(count("payment_inbox")).isEqualTo(1);
        assertThat(count("ticket")).isZero();
        LOCK_HOOK.set(() -> {});
        recover();
        assertThat(count("ticket")).isEqualTo(2);
    }

    @Test void expiryWhileWaitingForTripLockIsRecheckedAfterLock() {
        UUID b = booking();
        var a = attempt(b);
        LOCK_HOOK.set(() -> time.set(NOW.plusSeconds(600)));
        payments.ipn(callback(a.reference(), "80002", "00", "00", 500000));
        assertThat(count("ticket")).isZero();
        assertThat(count("refund_request")).isEqualTo(1);
    }

    @Test void conflictingSeatAndExpiredAttemptRetryNeverRecreateHolds() {
        UUID b = booking();
        UUID key = UUID.randomUUID();
        var a = payments.create(PASSENGER, b, key, "127.0.0.1");
        jdbc.update("update seat_allocation set released_at=now() where booking_id=?", b);
        UUID replacement = booking();
        payments.ipn(callback(a.reference(), "80003", "00", "00", 500000));
        assertThat(count("ticket")).isZero();
        assertThat(count("refund_request")).isEqualTo(1);
        assertThat(payments.status(PASSENGER, replacement).bookingStatus()).isEqualTo("Pending");
        time.set(NOW.plusSeconds(601));
        assertThat(payments.create(PASSENGER, b, key, "127.0.0.1").checkoutUrl()).isNull();
        assertThat(count("payment_attempt")).isEqualTo(1);
    }

    @Test void databaseConstraintsRejectSecondPendingAndDuplicateTicketOrProviderTransaction() {
        UUID b = booking();
        var a = attempt(b);
        assertThatThrownBy(() -> jdbc.update("""
                insert into payment_attempt(attempt_id,booking_id,passenger_account_id,request_key,reference,
                    ordinal,amount_vnd,status,created_at,expires_at,ip_address,next_query_at)
                select ?, booking_id, passenger_account_id, ?, ?, 2, amount_vnd, status,created_at,expires_at,ip_address,next_query_at
                from payment_attempt where attempt_id=?
                """, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID().toString(), a.attemptId()))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        payments.ipn(callback(a.reference(), "80004", "00", "00", 500000));
        assertThatThrownBy(() -> jdbc.update("""
                insert into ticket(ticket_id,booking_seat_id,ticket_code,status,issued_at)
                select ?,booking_seat_id,?,'Valid',issued_at from ticket limit 1
                """, UUID.randomUUID(), UUID.randomUUID().toString()))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("""
                insert into payment_transaction(transaction_id,attempt_id,provider_transaction_id,amount_vnd,paid_at,verified_at)
                select ?,attempt_id,provider_transaction_id,amount_vnd,paid_at,verified_at from payment_transaction limit 1
                """, UUID.randomUUID()))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    @Test void twoDifferentKeysCompetingForPaymentProduceOnlyOnePendingAttempt() throws Exception {
        UUID b = booking();
        var gate = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<String> create = () -> {
                await(gate);
                try { attempt(b); return "CREATED"; }
                catch (BookingProblem failure) { return failure.code(); }
            };
            var first = pool.submit(create);
            var second = pool.submit(create);
            gate.countDown();
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("CREATED", "PAYMENT_PENDING");
        }
        assertThat(count("payment_attempt")).isEqualTo(1);
    }

    @Test void apiStatusDoesNotExposeContactKeyIpAndReplayAfterConfirmationHasNoCheckoutUrl() throws Exception {
        UUID b = booking();
        UUID key = UUID.randomUUID();
        var a = payments.create(PASSENGER, b, key, "127.0.0.1");
        payments.ipn(callback(a.reference(), "81001", "00", "00", 500000));
        mvc.perform(get(path(b) + "/payment-status").with(user(PASSENGER.toString()).roles("PASSENGER")))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.bookingStatus").value("Confirmed"))
                .andExpect(jsonPath("$.tickets.length()").value(2))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("huy@example.invalid"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(key.toString()))))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("127.0.0.1"))));
        mvc.perform(post(path(b) + "/payment-attempts").with(user(PASSENGER.toString()).roles("PASSENGER")).with(csrf())
                        .header("Idempotency-Key", key))
                .andExpect(status().isOk()).andExpect(jsonPath("$.checkoutUrl").isEmpty());
    }

    @Test void inactiveVehicleDoesNotInvalidateExistingHoldAndMissingConfigurationFailsClosed() {
        UUID b = booking();
        jdbc.update("update vehicle set is_active=false where vehicle_id=(select vehicle_id from trip where trip_id=?)", TRIP);
        var a = attempt(b);
        payments.ipn(callback(a.reference(), "81002", "00", "00", 500000));
        assertThat(payments.status(PASSENGER, b).bookingStatus()).isEqualTo("Confirmed");
        var disabled = new VnpayGateway(VnpayGatewayTests.properties(false, ""));
        assertThatThrownBy(disabled::requireAvailable).isInstanceOf(VnpayGateway.UnavailableException.class);
        assertThat(count("ticket")).isEqualTo(2);
    }

    @Test void retryAfterTripCancellationKeepsAttemptButDoesNotReturnCheckoutUrl() {
        UUID b = booking();
        UUID key = UUID.randomUUID();
        var first = payments.create(PASSENGER, b, key, "127.0.0.1");
        jdbc.update("update trip set status='Cancelled' where trip_id=?", TRIP);
        var replay = payments.create(PASSENGER, b, key, "127.0.0.1");
        assertThat(replay.attemptId()).isEqualTo(first.attemptId());
        assertThat(replay.checkoutUrl()).isNull();
        assertThat(count("payment_attempt")).isEqualTo(1);
    }

    @Test void authenticatedButMalformedProviderDataIsRecordedForReviewWithoutIssuingTickets() throws Exception {
        UUID b = booking();
        var a = attempt(b);
        var notification = callback(a.reference(), "82001", "00", "00", 500000);
        notification.set("vnp_PayDate", "20261119079900");
        var fields = new TreeMap<>(notification.toSingleValueMap());
        fields.remove("vnp_SecureHash");
        notification.set("vnp_SecureHash", sign(encodedMap(fields)));
        mvc.perform(get("/api/v1/payments/vnpay/ipn").params(notification))
                .andExpect(jsonPath("$.RspCode").value("97"));
        assertThat(count("reconciliation_case")).isEqualTo(1);
        assertThat(count("ticket")).isZero();
        assertThat(count("payment_transaction")).isZero();
    }

    @Test void checkoutWithNoRemainingProviderSecondReturnsBusinessErrorWithoutConsumingAttempt() {
        time.set(NOW.plusMillis(500));
        UUID b = booking();
        time.set(NOW.plusSeconds(600).plusMillis(100));
        code(() -> attempt(b), "BOOKING_NOT_PAYABLE");
        assertThat(count("payment_attempt")).isZero();
    }

    @Test void apiValidationOwnershipAndSecurityFiltersProtectBrowserRoutes() throws Exception {
        UUID b=booking();String path=path(b)+"/payment-attempts";
        mvc.perform(post(path)).andExpect(status().isForbidden());
        mvc.perform(post(path).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(post(path).with(user(PASSENGER.toString()).roles("STAFF")).with(csrf())).andExpect(status().isForbidden());
        for(String key:List.of("bad", "")) mvc.perform(post(path).with(user(PASSENGER.toString()).roles("PASSENGER"))
                .with(csrf()).header("Idempotency-Key",key)).andExpect(status().isBadRequest());
        mvc.perform(post(path).with(user(PASSENGER.toString()).roles("PASSENGER")).with(csrf())
                .header("Idempotency-Key",UUID.randomUUID(),UUID.randomUUID())).andExpect(status().isBadRequest());
        mvc.perform(post(path).with(user(PASSENGER.toString()).roles("PASSENGER")).with(csrf())
                .header("Idempotency-Key",UUID.randomUUID()).contentType("application/json").content("{\"amount\":1}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get(path(b)+"/payment-status").with(user(OTHER.toString()).roles("PASSENGER")))
                .andExpect(status().isNotFound()).andExpect(header().string("Cache-Control","no-store"));
        mvc.perform(post(path(b)+"/payment-reconciliation").with(user(PASSENGER.toString()).roles("PASSENGER")).with(csrf()))
                .andExpect(status().isAccepted());
        mvc.perform(get("/api/v1/payments/vnpay/ipn/private")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/payments/vnpay/ipn").with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/payments/vnpay/return/private")).andExpect(status().isUnauthorized());
        mvc.perform(get(path(b) + "/payment-status")).andExpect(status().isUnauthorized());
    }

    private static <T extends org.springframework.session.Session> String loginSession(org.springframework.session.SessionRepository<T> repository) {
        T session = repository.createSession();
        session.setAttribute("SPRING_SECURITY_CONTEXT", new SecurityContextImpl(new UsernamePasswordAuthenticationToken(
                PASSENGER.toString(), null, List.of(new SimpleGrantedAuthority("ROLE_PASSENGER")))));
        repository.save(session);
        return session.getId();
    }

    void recover() {payments.recover(20,Duration.ofSeconds(1),Duration.ofMinutes(5),Duration.ofHours(24),Duration.ofHours(1));}
    static void code(Runnable action,String code) {assertThatThrownBy(action::run).isInstanceOfSatisfying(BookingProblem.class,e -> assertThat(e.code()).isEqualTo(code));}
    static void await(CountDownLatch latch) {try {if(!latch.await(10,TimeUnit.SECONDS))throw new IllegalStateException("Barrier timed out");}
        catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}}

    static MultiValueMap<String,String> callback(String ref,String transaction,String response,String status,long amount) {
        var map=new TreeMap<String,String>(Map.of("vnp_TmnCode","TESTCODE","vnp_TxnRef",ref,"vnp_Amount",Long.toString(amount*100),
                "vnp_ResponseCode",response,"vnp_TransactionStatus",status,"vnp_TransactionNo",transaction,"vnp_PayDate","20261119070800"));
        map.put("vnp_SecureHash",sign(encodedMap(map)));
        var query=new LinkedMultiValueMap<String,String>();map.forEach(query::set);return query;
    }
    static String encoded(MultiValueMap<String,String> query) {return encodedMap(query.toSingleValueMap());}
    static String encodedMap(Map<String,String> map) {return map.entrySet().stream().map(e -> URLEncoder.encode(e.getKey(),StandardCharsets.UTF_8)+"="+
            URLEncoder.encode(e.getValue(),StandardCharsets.UTF_8)).collect(Collectors.joining("&"));}
    static String sign(String body) {try {var mac=Mac.getInstance("HmacSHA512");mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8),"HmacSHA512"));
        return HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
    static final String[] QUERY_REQUEST_KEYS={"vnp_RequestId","vnp_Version","vnp_Command","vnp_TmnCode","vnp_TxnRef","vnp_TransactionDate","vnp_CreateDate","vnp_IpAddr","vnp_OrderInfo"};
    static final String[] QUERY_RESPONSE_KEYS={"vnp_ResponseId","vnp_Command","vnp_ResponseCode","vnp_Message","vnp_TmnCode","vnp_TxnRef","vnp_Amount","vnp_BankCode","vnp_PayDate","vnp_TransactionNo","vnp_TransactionType","vnp_TransactionStatus","vnp_OrderInfo","vnp_PromotionCode","vnp_PromotionAmount"};
    static String joined(Map<String,String> map,String[] keys) {return java.util.Arrays.stream(keys).map(k -> map.getOrDefault(k,"")).collect(Collectors.joining("|"));}
    static HttpServer provider() {
        try {
            var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
            server.createContext("/query",exchange -> {
                try {
                    var input=JSON.readValue(exchange.getRequestBody(),new com.fasterxml.jackson.core.type.TypeReference<Map<String,String>>(){});
                    if(!sign(joined(input,QUERY_REQUEST_KEYS)).equals(input.get("vnp_SecureHash")))throw new IllegalStateException("Invalid query request signature");
                    if(QUERY_ENTERED.get()!=null) {QUERY_ENTERED.get().countDown();await(QUERY_RELEASE.get());}
                    if(QUERY_STATUS.get().equals("http-error")){exchange.sendResponseHeaders(503,-1);return;}
                    if (QUERY_STATUS.get().equals("malformed")) {
                        byte[] invalid = "{invalid".getBytes(StandardCharsets.UTF_8);
                        exchange.sendResponseHeaders(200, invalid.length);
                        exchange.getResponseBody().write(invalid);
                        return;
                    }
                    var output=new TreeMap<String,String>();output.put("vnp_ResponseId","query-response");output.put("vnp_Command","querydr");
                    output.put("vnp_ResponseCode",QUERY_STATUS.get().equals("not-found")?"91":"00");output.put("vnp_Message","Success");output.put("vnp_TmnCode","TESTCODE");
                    output.put("vnp_TxnRef",QUERY_STATUS.get().equals("wrong-reference")?"UNKNOWN":input.get("vnp_TxnRef"));output.put("vnp_Amount",QUERY_STATUS.get().equals("wrong-amount")?"1":"50000000");output.put("vnp_PayDate","20261119070800");
                    output.put("vnp_TransactionNo","90001");output.put("vnp_TransactionType","01");
                    output.put("vnp_TransactionStatus",QUERY_STATUS.get().equals("unknown")?"01":"00");output.put("vnp_OrderInfo","Payment");
                    output.put("vnp_SecureHash",QUERY_STATUS.get().equals("invalid-signature")?"0".repeat(128):sign(joined(output,QUERY_RESPONSE_KEYS)));
                    byte[] bytes=JSON.writeValueAsBytes(output);exchange.getResponseHeaders().set("Content-Type","application/json");
                    exchange.sendResponseHeaders(200,bytes.length);exchange.getResponseBody().write(bytes);
                } finally {exchange.close();}
            });server.start();return server;
        }catch(java.io.IOException e){throw new IllegalStateException(e);}
    }

    @TestConfiguration static class Inputs {
        @Bean @Primary VnpayGateway testGateway() {
            var p=mock(VnpayProperties.class);
            when(p.configured()).thenReturn(true);when(p.tmnCode()).thenReturn("TESTCODE");when(p.hashSecret()).thenReturn(SECRET);
            when(p.paymentUrl()).thenReturn(URI.create("https://sandbox.vnpayment.vn/paymentv2/vpcpay.html"));
            when(p.returnUrl()).thenReturn(URI.create("https://merchant.example/return"));when(p.timeout()).thenReturn(Duration.ofSeconds(1));
            when(p.queryUrl()).thenReturn(URI.create("http://127.0.0.1:"+PROVIDER.getAddress().getPort()+"/query"));return new VnpayGateway(p);
        }
        @Bean @Primary BookingInputs.PaymentTrips paymentTrips(TripBookingInputsAdapter adapter) {
            return new BookingInputs.PaymentTrips() {
                public void lockForPayment(UUID trip) {
                    adapter.lockForPayment(trip);
                    LOCK_HOOK.get().run();
                }
                public TripStatus paymentStatus(UUID trip) {STATUS_HOOK.get().run(); return adapter.paymentStatus(trip);}
            };
        }
    }
}
