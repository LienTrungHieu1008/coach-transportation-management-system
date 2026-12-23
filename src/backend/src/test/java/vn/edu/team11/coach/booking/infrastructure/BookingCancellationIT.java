package vn.edu.team11.coach.booking.infrastructure;

import java.net.URI;
import java.net.InetSocketAddress;
import com.sun.net.httpserver.HttpServer;
import java.util.concurrent.atomic.AtomicInteger;
import com.fasterxml.jackson.core.type.TypeReference;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.LinkedMultiValueMap;

import vn.edu.team11.coach.booking.application.BookingCancellationService;
import vn.edu.team11.coach.booking.application.BookingExpiryService;
import vn.edu.team11.coach.booking.application.BookingHoldService;
import vn.edu.team11.coach.booking.application.PaymentService;
import vn.edu.team11.coach.booking.contract.BookingInputs;
import vn.edu.team11.coach.booking.contract.BookingOperationsPort;
import vn.edu.team11.coach.booking.contract.BookingQueryPort;
import vn.edu.team11.coach.booking.domain.BookingProblem;
import vn.edu.team11.coach.booking.domain.BookingSelection;
import vn.edu.team11.coach.booking.domain.BookingStatus;
import vn.edu.team11.coach.trip.application.A03Failure;
import vn.edu.team11.coach.trip.application.A03ManagementService;
import vn.edu.team11.coach.trip.contract.BookingTripGuardPort;
import vn.edu.team11.coach.trip.contract.TripOperationsPort;
import vn.edu.team11.coach.trip.contract.TripStatus;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.flyway.schemas=booking_p10_test","spring.flyway.default-schema=booking_p10_test",
        "spring.datasource.hikari.schema=booking_p10_test","booking.expiry.cleanup.enabled=false","booking.payment.recovery.enabled=false"})
@AutoConfigureMockMvc
@Import({BookingHoldIT.Inputs.class,BookingCancellationIT.Inputs.class})
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BookingCancellationIT {
    static final UUID PAX=UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa1");
    static final UUID OTHER=UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa2");
    static final UUID STAFF=UUID.fromString("ca110000-0000-4000-8000-000000000001");
    static final UUID TRIP=UUID.fromString("11111111-1111-4111-8111-111111111111");
    static final UUID A=UUID.fromString("22222222-2222-4222-8222-222222222222");
    static final UUID B=UUID.fromString("33333333-3333-4333-8333-333333333333");
    static final UUID C=UUID.fromString("99999999-9999-4999-8999-999999999999");
    static final Instant NOW=Instant.parse("2026-11-19T00:08:00Z");
    static final String SECRET="p10-synthetic-signing-secret";
    final AtomicReference<Instant> time=new AtomicReference<>(NOW);
    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired BookingHoldService holds;
    @Autowired PaymentService payments;
    @Autowired BookingCancellationService cancellations;
    @Autowired BookingOperationsPort operations;
    @Autowired BookingExpiryService expiry;
    @Autowired A03ManagementService tripManagement;
    @Autowired BookingTripGuardPort tripGuard;
    @Autowired TripOperationsPort tripOperations;
    @Autowired BookingQueryPort counts;
    @Autowired PlatformTransactionManager transactions;
    @Autowired BookingHoldIT.Hooks hooks;
    @Autowired TestTrips trips;
    @Autowired ObjectProvider<BookingInputs.CancellationTrips> cancellationTrips;
    @MockitoBean(name="bookingClock") Clock clock;

    @AfterAll void close() { jdbc.execute("drop schema booking_p10_test cascade"); }
    @BeforeEach void seed() {
        jdbc.execute("truncate identity_account,route,stop,vehicle cascade");
        new ResourceDatabasePopulator(new ClassPathResource("fixtures/identity_accounts.sql"),new ClassPathResource("fixtures/trip_demo.sql")).execute(dataSource);
        jdbc.update("insert into identity_account values (?,?,?,?,?,?,?)",STAFF,"staff@example.invalid","!DISABLED_TEST","Test Staff","0000000002","STAFF","DISABLED");
        time.set(NOW);when(clock.instant()).thenAnswer(i -> time.get());hooks.fare.set(250000);
        hooks.afterLock=() -> {};trips.afterLock=() -> {};trips.afterFacts=() -> {};trips.afterPaymentStatus=() -> {};
    }
    UUID booking(int seatCount,long fare,UUID from) {
        hooks.fare.set(fare);
        var seats=jdbc.queryForList("select p.physical_seat_id from physical_seat p where not exists(select 1 from booking_seat s where s.physical_seat_id=p.physical_seat_id) order by p.physical_seat_id limit ?",UUID.class,seatCount);
        var selection=new BookingSelection(TRIP,from,C,seats.stream().map(id -> new BookingSelection.Seat(id,"Test Passenger")).toList());
        return holds.create(PAX,selection,Math.multiplyExact(seatCount,fare),UUID.randomUUID()).booking().bookingId();
    }
    UUID booking() { return booking(2,150000,A); }
    PaymentService.AttemptView attempt(UUID b) { return payments.create(PAX,b,UUID.randomUUID(),"127.0.0.1"); }
    void pay(UUID b) { notify(attempt(b),Long.toString(10000L+Integer.toUnsignedLong(b.hashCode()))); }
    void notify(PaymentService.AttemptView a,String transaction) {
        var values=new TreeMap<String,String>(Map.of("vnp_TmnCode","TESTCODE","vnp_TxnRef",a.reference(),"vnp_Amount",Long.toString(a.amountVnd()*100),
                "vnp_ResponseCode","00","vnp_TransactionStatus","00","vnp_TransactionNo",transaction,"vnp_PayDate","20261119070800"));
        try {
            String encoded=values.entrySet().stream().map(e -> URLEncoder.encode(e.getKey(),StandardCharsets.UTF_8)+"="+URLEncoder.encode(e.getValue(),StandardCharsets.UTF_8)).collect(Collectors.joining("&"));
            var mac=Mac.getInstance("HmacSHA512");mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8),"HmacSHA512"));
            values.put("vnp_SecureHash",HexFormat.of().formatHex(mac.doFinal(encoded.getBytes(StandardCharsets.UTF_8))));
        } catch(java.security.GeneralSecurityException failure) { throw new IllegalStateException(failure); }
        var query=new LinkedMultiValueMap<String,String>();values.forEach(query::set);payments.ipn(query);
    }
    BookingCancellationService.Confirmation confirmation(BookingCancellationService.Preview q) {
        return new BookingCancellationService.Confirmation(true,q.bookingStatus(),q.refundAmountVnd(),q.cancellationChargeVnd());
    }
    BookingCancellationService.Result cancel(UUID b) { return cancellations.cancel(PAX,b,confirmation(cancellations.preview(PAX,b))); }
    long count(String table) { return jdbc.queryForObject("select count(*) from "+table,Long.class); }
    void code(Runnable r,String expected) { assertThatThrownBy(r::run).isInstanceOfSatisfying(BookingProblem.class,e -> assertThat(e.code()).isEqualTo(expected)); }
    BookingOperationsPort.OperatorRequester staff() { return new BookingOperationsPort.OperatorRequester(STAFF,"STAFF",true); }
    BookingOperationsPort.OperatorCancellationResult operator() {
        return new TransactionTemplate(transactions).execute(tx -> {
            trips.lockForPayment(TRIP);
            jdbc.update("update trip set status='Cancelled' where trip_id=?",TRIP);
            return operations.cancelForOperatorTripCancellation(TRIP,"Service cancelled",staff());
        });
    }

    @Test void adminOverviewCountsVerifiedMoneyOnceAcrossTicketsAndReconciliationCases() throws Exception {
        String path = "/api/v1/admin/bookings/overview";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                .user(PAX.toString()).roles("PASSENGER"))).andExpect(status().isForbidden());
        var admin = org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                .user(STAFF.toString()).roles("ADMINISTRATOR");
        mvc.perform(get(path).with(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingCount").value(0))
                .andExpect(jsonPath("$.verifiedPaymentAmountVnd").value(0));

        UUID paid = booking();
        pay(paid);
        for (String reason : List.of("TEST_REVIEW_ONE", "TEST_REVIEW_TWO")) {
            jdbc.update("""
                    insert into reconciliation_case(reconciliation_id, attempt_id, source_transaction_id,
                        reason, status, created_at)
                    select ?, attempt_id, transaction_id, ?, 'ReviewRequired', verified_at
                    from payment_transaction
                    """, UUID.randomUUID(), reason);
        }
        UUID unverified = booking(1, 100000, A);
        attempt(unverified);
        jdbc.update("""
                insert into reconciliation_case(reconciliation_id, attempt_id, reason, status, created_at)
                select ?, attempt_id, 'TEST_NO_TRANSACTION', 'ReviewRequired', created_at
                from payment_attempt where booking_id = ?
                """, UUID.randomUUID(), unverified);
        mvc.perform(get(path).with(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingCount").value(2))
                .andExpect(jsonPath("$.ticketCounts.valid").value(2))
                .andExpect(jsonPath("$.ticketCounts.checkedIn").value(0))
                .andExpect(jsonPath("$.ticketCounts.cancelled").value(0))
                .andExpect(jsonPath("$.verifiedPaymentAmountVnd").value(300000))
                .andExpect(jsonPath("$.transactionsRequiringReconciliation").value(1));

        mvc.perform(get("/api/v1/admin/bookings/" + paid).with(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reconciliation.length()").value(2));
        mvc.perform(get("/api/v1/admin/bookings/" + unverified).with(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reconciliation.length()").value(1))
                .andExpect(jsonPath("$.reconciliation[0].reason").value("TEST_NO_TRANSACTION"))
                .andExpect(jsonPath("$.reconciliation[0].transactionId").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test void adminCanFilterBookingsAndReadTheirLifecycleDetails() throws Exception {
        String path = "/api/v1/admin/bookings";
        UUID id = booking();
        pay(id);
        var admin = org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                .user(STAFF.toString()).roles("ADMINISTRATOR");
        var passenger = org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                .user(PAX.toString()).roles("PASSENGER");
        String reference = jdbc.queryForObject("select booking_reference from booking where booking_id=?", String.class, id);
        UUID route = jdbc.queryForObject("select route_id from trip where trip_id=?", UUID.class, TRIP);
        String day = jdbc.queryForObject("""
                select (boarding_time at time zone 'Asia/Ho_Chi_Minh')::date::text from booking where booking_id=?
                """, String.class, id);

        mvc.perform(get(path).with(passenger)).andExpect(status().isForbidden());
        mvc.perform(get(path + "/" + id).with(passenger)).andExpect(status().isForbidden());
        mvc.perform(get(path).with(admin)
                .param("reference", "  " + reference.toLowerCase(java.util.Locale.ROOT) + "  ")
                .param("routeId", route.toString()).param("tripId", TRIP.toString())
                .param("travelDate", day).param("bookingStatus", "Confirmed").param("paymentStatus", "Succeeded"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].reference").value(reference))
                .andExpect(jsonPath("$.items[0].routeName").isString());
        mvc.perform(get(path).with(admin).param("travelDate", "2026-02-30")).andExpect(status().isBadRequest());
        mvc.perform(get(path).with(admin).param("paymentStatus", "BadStatus")).andExpect(status().isBadRequest());
        mvc.perform(get(path).with(admin).param("reference", "MISSING"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get(path + "/" + UUID.randomUUID()).with(admin)).andExpect(status().isNotFound());

        cancel(id);
        mvc.perform(get(path + "/" + id).with(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.booking.status").value("Cancelled"))
                .andExpect(jsonPath("$.seats.length()").value(2))
                .andExpect(jsonPath("$.seats[0].ticketStatus").value("Cancelled"))
                .andExpect(jsonPath("$.payments[0].verifiedAmountVnd").value(300000))
                .andExpect(jsonPath("$.reconciliation").isEmpty())
                .andExpect(jsonPath("$.refunds[0].requestedAmountVnd").value(270000));
    }

    @Test void adminSeesCancelledBookingTicketsAndFullRefundAfterStaffCancelsTrip() throws Exception {
        UUID id = booking();
        pay(id);
        cancelTrip("Staff stopped service", UUID.randomUUID())
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("Cancelled"));

        mvc.perform(get("/api/v1/admin/bookings/" + id).with(
                org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                        .user(STAFF.toString()).roles("ADMINISTRATOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.booking.status").value("Cancelled"))
                .andExpect(jsonPath("$.seats.length()").value(2))
                .andExpect(jsonPath("$.seats[0].ticketStatus").value("Cancelled"))
                .andExpect(jsonPath("$.seats[1].ticketStatus").value("Cancelled"))
                .andExpect(jsonPath("$.refunds.length()").value(1))
                .andExpect(jsonPath("$.refunds[0].status").value("Pending"))
                .andExpect(jsonPath("$.refunds[0].reason").value("OPERATOR_CANCELLATION"))
                .andExpect(jsonPath("$.refunds[0].requestedAmountVnd").value(300000));
    }

    @Test void adminUsesTheSamePendingAndUnknownRulesInFiltersAndDetails() throws Exception {
        time.set(NOW.minusSeconds(60));
        UUID expired = booking(1, 100000, A);
        attempt(expired);
        time.set(NOW);
        UUID pending = booking(1, 100000, A);
        UUID unknown = booking(1, 100000, A);
        attempt(pending);
        attempt(unknown);
        jdbc.update("update payment_attempt set result_unknown=true where booking_id=?", unknown);
        time.set(jdbc.queryForObject("select expires_at from payment_attempt where booking_id=?",
                OffsetDateTime.class, expired).toInstant());

        String path = "/api/v1/admin/bookings";
        var admin = org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                .user(STAFF.toString()).roles("ADMINISTRATOR");
        mvc.perform(get(path).param("paymentStatus", "Pending").with(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].bookingId", org.hamcrest.Matchers.contains(pending.toString())));
        mvc.perform(get(path).param("paymentStatus", "Unknown").with(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].bookingId",
                        org.hamcrest.Matchers.containsInAnyOrder(expired.toString(), unknown.toString())));
        for (UUID id : List.of(pending, expired, unknown)) {
            mvc.perform(get(path + "/" + id).with(admin))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.payments[0].status").value(id.equals(pending) ? "Pending" : "Unknown"));
        }
    }

    @Test void adminReadsPaymentTimestampsAndActualRefundAmounts() throws Exception {
        UUID id = booking();
        var pending = attempt(id);
        String path = "/api/v1/admin/bookings/" + id;
        var admin = org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                .user(STAFF.toString()).roles("ADMINISTRATOR");
        mvc.perform(get(path).with(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.payments[0].paidAt").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.payments[0].verifiedAt").value(org.hamcrest.Matchers.nullValue()));

        Instant verified = NOW.plusSeconds(60);
        time.set(verified);
        notify(pending, "10001");
        var payment = json.readTree(mvc.perform(get(path).with(admin)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).path("payments").get(0);
        assertThat(Instant.parse(payment.path("paidAt").asText())).isEqualTo(NOW);
        assertThat(Instant.parse(payment.path("verifiedAt").asText())).isEqualTo(verified);

        cancelTrip("Staff stopped service", UUID.randomUUID()).andExpect(status().isOk());
        String transaction = payment.path("transactionId").asText();
        for (String refundStatus : List.of("Pending", "Completed", "Failed")) {
            jdbc.update("update refund_request set status=? where booking_id=?", refundStatus, id);
            mvc.perform(get(path).with(admin)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.refunds[0].status").value(refundStatus))
                    .andExpect(jsonPath("$.refunds[0].transactionId").value(transaction))
                    .andExpect(jsonPath("$.refunds[0].requestedAmountVnd").value(300000))
                    .andExpect(jsonPath("$.refunds[0].completedAmountVnd")
                            .value(refundStatus.equals("Completed") ? 300000 : 0));
        }
    }

    @Test void previewDoesNotWriteAndPendingCancellationIsWholeBookingAndIdempotent() {
        UUID b=booking();
        var q=cancellations.preview(PAX,b);
        assertThat(q.eligible()).isTrue();assertThat(q.seats()).hasSize(2);assertThat(q.refundAmountVnd()).isZero();
        assertThat(count("booking_cancellation")).isZero();assertThat(jdbc.queryForObject("select count(*) from seat_allocation where released_at is null",Long.class)).isEqualTo(2);
        var first=cancellations.cancel(PAX,b,confirmation(q));
        assertThat(first.refundStatus()).isEqualTo("NotRequired");assertThat(first.source()).isEqualTo("Passenger");
        assertThat(cancellations.cancel(PAX,b,confirmation(q))).isEqualTo(first);
        assertThat(jdbc.queryForObject("select count(*) from seat_allocation where released_at is null",Long.class)).isZero();
        assertThat(count("refund_request")).isZero();assertThat(count("booking_cancellation")).isEqualTo(1);
    }
    @Test void a03ReadsRealBookingProtectionAndRejectsDeletingReferencedTrip() {
        UUID bookingId = booking();
        var tx = new TransactionTemplate(transactions);
        Instant expiresAt = jdbc.queryForObject(
                "select expires_at from seat_allocation where booking_id=? limit 1",
                OffsetDateTime.class, bookingId).toInstant();

        tx.executeWithoutResult(status -> {
            tripOperations.lockTrip(TRIP);
            assertThat(tripGuard.getProtectedAllocations(TRIP, expiresAt.minusSeconds(1)))
                    .isEqualTo(new BookingTripGuardPort.ProtectedAllocationFacts(true, true, 0, 1));
            assertThat(tripGuard.getProtectedAllocations(TRIP, expiresAt))
                    .isEqualTo(new BookingTripGuardPort.ProtectedAllocationFacts(true, false, 0, 0));
        });

        pay(bookingId);
        tx.executeWithoutResult(status -> {
            tripOperations.lockTrip(TRIP);
            assertThat(tripGuard.getProtectedAllocations(TRIP, expiresAt))
                    .isEqualTo(new BookingTripGuardPort.ProtectedAllocationFacts(true, true, 1, 0));
        });
        assertThatThrownBy(() -> tripManagement.deleteTrip(TRIP))
                .isInstanceOf(A03Failure.class).extracting("code").isEqualTo("TRIP_HAS_BOOKING_HISTORY");
        assertThat(jdbc.queryForObject("select count(*) from trip where trip_id=?", Long.class, TRIP))
                .isEqualTo(1);
    }

    @Test void confirmedCancellationRefundsFareAndRemovesTicketsFromS01Counts() {
        UUID b=booking();pay(b);
        var result=cancel(b);
        assertThat(result.refundAmountVnd()).isEqualTo(270000);assertThat(result.cancellationChargeVnd()).isEqualTo(30000);
        assertThat(result.refundStatus()).isEqualTo("Pending");
        assertThat(result.refunds().getFirst().processing()).isEqualTo("Manual");
        assertThat(jdbc.queryForList("select status from ticket",String.class)).containsOnly("Cancelled");
        var tx=new TransactionTemplate(transactions);tx.setReadOnly(true);
        var actual=tx.execute(t -> counts.getTicketCountsByTripIds(List.of(TRIP)));
        assertThat(actual.get(TRIP).confirmedIssuedTicketCount()).isZero();
    }
    @ParameterizedTest
    @ValueSource(strings = {"00", "06", "09", "BAD_AMOUNT", "BAD_SIGNATURE", "DROPPED_RESPONSE", "TIMEOUT"})
    void refundDispatchVerifiesProviderAndNeverResends(String scenario) throws Exception {
        UUID b = booking();
        pay(b);
        var repository = new PaymentRepository(jdbc);
        var tx = new TransactionTemplate(transactions);
        var service = new BookingCancellationService(new BookingRepository(jdbc), repository, cancellationTrips, clock, tripOperations, true);
        var quote = cancellations.preview(PAX, b);
        var cancelled = tx.execute(status -> service.cancel(PAX, b, confirmation(quote)));
        assertThat(cancelled.refunds().getFirst().processing()).isEqualTo("Queued");
        var requests = new AtomicInteger();
        var releaseResponse = new CountDownLatch(1);
        var received = new AtomicReference<Map<String, String>>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/refund", exchange -> {
            try (exchange) {
                received.set(json.readValue(exchange.getRequestBody(), new TypeReference<Map<String, String>>() {}));
                requests.incrementAndGet();
                if ("TIMEOUT".equals(scenario)) await(releaseResponse);
                if ("DROPPED_RESPONSE".equals(scenario) || "TIMEOUT".equals(scenario)) return;
                byte[] body = json.writeValueAsBytes(refundResponse(received.get(), scenario));
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        try {
            var config = new PaymentConfiguration.Refund(false,
                    URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/refund"), "127.0.0.1", Duration.ofSeconds(2));
            var properties = mock(VnpayProperties.class);
            when(properties.configured()).thenReturn(true);
            var gateway = new Inputs().cancellationGateway();
            try (var workers = Executors.newFixedThreadPool(2)) {
                var gate = new CountDownLatch(1);
                var first = workers.submit(() -> { await(gate); new PaymentConfiguration.RefundJob(repository, gateway, properties, config, tx, clock).run(); });
                var second = workers.submit(() -> { await(gate); new PaymentConfiguration.RefundJob(repository, gateway, properties, config, tx, clock).run(); });
                gate.countDown();
                first.get(10, TimeUnit.SECONDS);
                second.get(10, TimeUnit.SECONDS);
            }
            new PaymentConfiguration.RefundJob(repository, gateway, properties, config, tx, clock).run();
            assertThat(requests.get()).isEqualTo(1);
            assertThat(received.get()).containsEntry("vnp_Amount", "27000000").containsEntry("vnp_TransactionType", "03")
                    .containsEntry("vnp_RequestId", cancelled.refunds().getFirst().refundId().toString().replace("-", ""));
            var result = repository.refunds(b).getFirst();
            assertThat(result.status()).isEqualTo(switch (scenario) {
                case "00" -> "Completed";
                case "09" -> "Failed";
                default -> "Pending";
            });
            if ("00".equals(scenario)) assertThat(result.verifiedAt()).isEqualTo(NOW);
            else assertThat(result.verifiedAt()).isNull();
        } finally {
            releaseResponse.countDown();
            server.stop(0);
        }
    }

    private Map<String, String> refundResponse(Map<String, String> request, String scenario) {
        var reply = new java.util.HashMap<>(request);
        reply.put("vnp_ResponseId", "R123");
        reply.put("vnp_ResponseCode", "00");
        reply.put("vnp_Message", "Refund response");
        reply.put("vnp_BankCode", "NCB");
        reply.put("vnp_PayDate", "20261119070800");
        reply.put("vnp_TransactionNo", "123456");
        reply.put("vnp_TransactionStatus", scenario.matches("[0-9]{2}") ? scenario : "00");
        if ("BAD_AMOUNT".equals(scenario)) reply.put("vnp_Amount", "1");
        String signed = java.util.stream.Stream.of("vnp_ResponseId", "vnp_Command", "vnp_ResponseCode", "vnp_Message",
                "vnp_TmnCode", "vnp_TxnRef", "vnp_Amount", "vnp_BankCode", "vnp_PayDate", "vnp_TransactionNo",
                "vnp_TransactionType", "vnp_TransactionStatus", "vnp_OrderInfo").map(reply::get).collect(Collectors.joining("|"));
        try {
            var mac = Mac.getInstance("HmacSHA512");
            mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
            reply.put("vnp_SecureHash", "BAD_SIGNATURE".equals(scenario) ? "bad"
                    : HexFormat.of().formatHex(mac.doFinal(signed.getBytes(StandardCharsets.UTF_8))));
            return reply;
        } catch (java.security.GeneralSecurityException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    @Test void wholeFareIsRoundedOnceAndExtraMoneyIsNotFare() {
        UUID b=booking(3,33335,A);var a=attempt(b);notify(a,"10001");notify(a,"10002");
        var q=cancellations.preview(PAX,b);
        assertThat(q.paidFareAmountVnd()).isEqualTo(100005);assertThat(q.refundAmountVnd()).isEqualTo(90005);
        var result=cancellations.cancel(PAX,b,confirmation(q));
        assertThat(result.refunds()).hasSize(2);
        assertThat(jdbc.queryForObject("select sum(requested_amount_vnd) from refund_request",Long.class)).isEqualTo(190010);
        assertThat(jdbc.queryForObject("select count(*) from (select source_transaction_id from refund_request group by source_transaction_id having sum(requested_amount_vnd)>100005) x",Long.class)).isZero();
    }
    @ParameterizedTest @ValueSource(longs={-1,0,1})
    void selectedStopTwelveHourBoundary(long offset) {
        UUID b=booking(1,300000,B);pay(b);
        Instant boarding=jdbc.queryForObject("select planned_departure_time from trip_stop where trip_id=? and stop_id=?",OffsetDateTime.class,TRIP,B).toInstant();
        time.set(boarding.minusSeconds(43200).plusSeconds(offset));
        var q=cancellations.preview(PAX,b);
        assertThat(q.eligible()).isEqualTo(offset<=0);
        if(offset<=0) assertThat(cancel(b).bookingStatus()).isEqualTo(BookingStatus.Cancelled);
        else code(() -> cancellations.cancel(PAX,b,confirmation(q)),"CANCELLATION_NOT_ALLOWED");
    }
    @Test void eligibilityIsRecheckedAfterFactsReadAndVehicleInactiveDoesNotBlockCancellation() {
        UUID b=booking();pay(b);
        jdbc.update("update vehicle set is_active=false");
        assertThat(cancellations.preview(PAX,b).eligible()).isTrue();
        var q=cancellations.preview(PAX,b);
        trips.afterFacts=() -> time.set(q.boardingTime().minusSeconds(43199));
        code(() -> cancellations.cancel(PAX,b,confirmation(q)),"CANCELLATION_NOT_ALLOWED");
        assertThat(count("booking_cancellation")).isZero();
    }
    @Test void logicalExpiryRejectsCancellationWithoutRunningCleanup() {
        UUID b=booking();var q=cancellations.preview(PAX,b);time.set(NOW.plusSeconds(600));
        assertThat(cancellations.preview(PAX,b).reasonCodes()).contains("BOOKING_EXPIRED");
        code(() -> cancellations.cancel(PAX,b,confirmation(q)),"CANCELLATION_NOT_ALLOWED");
        assertThat(jdbc.queryForObject("select status from booking where booking_id=?",String.class,b)).isEqualTo("Pending");
        assertThat(count("booking_cancellation")).isZero();
    }
    @Test void paymentBetweenPreviewAndConfirmationRequiresNewConsent() {
        UUID b=booking();var q=cancellations.preview(PAX,b);pay(b);
        code(() -> cancellations.cancel(PAX,b,confirmation(q)),"CANCELLATION_PREVIEW_CHANGED");
        assertThat(count("booking_cancellation")).isZero();assertThat(count("refund_request")).isZero();
        assertThat(cancel(b).refundAmountVnd()).isEqualTo(270000);
    }
    @Test void unknownPaymentSurvivesCancellationAndLateSuccessGetsFullRepayment() {
        UUID b=booking();var a=attempt(b);cancel(b);notify(a,"10001");notify(a,"10001");
        var result=cancel(b);
        assertThat(result.refundAmountVnd()).isZero();assertThat(result.refunds()).hasSize(1);
        assertThat(result.refunds().getFirst().requestedAmountVnd()).isEqualTo(300000);assertThat(count("ticket")).isZero();
    }
    @Test void checkedInOrUnverifiedFareCannotBeCancelled() {
        UUID b=booking();pay(b);UUID ticket=jdbc.queryForObject("select ticket_id from ticket limit 1",UUID.class);
        jdbc.update("update ticket set status='CheckedIn',checked_in_at=issued_at,checked_in_by_staff_id=? where ticket_id=?",STAFF,ticket);
        var q=cancellations.preview(PAX,b);assertThat(q.reasonCodes()).contains("TICKET_ALREADY_CHECKED_IN");
        code(() -> cancellations.cancel(PAX,b,confirmation(q)),"CANCELLATION_NOT_ALLOWED");
        jdbc.update("update booking set fulfilled_by_transaction_id=null where booking_id=?",b);
        code(() -> cancellations.preview(PAX,b),"CANCELLATION_UNAVAILABLE");
    }
    @ParameterizedTest @ValueSource(strings={"refund_request","booking_cancellation"})
    void cancellationFailureRollsBackAllWrites(String table) {
        UUID b=booking();pay(b);var q=cancellations.preview(PAX,b);
        jdbc.execute("alter table "+table+" add constraint injected_failure check(false)");
        try { assertThatThrownBy(() -> cancellations.cancel(PAX,b,confirmation(q))).isInstanceOf(org.springframework.dao.DataAccessException.class); }
        finally { jdbc.execute("alter table "+table+" drop constraint injected_failure"); }
        assertThat(jdbc.queryForObject("select status from booking where booking_id=?",String.class,b)).isEqualTo("Confirmed");
        assertThat(jdbc.queryForObject("select count(*) from seat_allocation where released_at is null",Long.class)).isEqualTo(2);
        assertThat(jdbc.queryForList("select status from ticket",String.class)).containsOnly("Valid");
        assertThat(count("booking_cancellation")).isZero();assertThat(count("refund_request")).isZero();
    }
    @Test void simultaneousCancellationCreatesOneRecordAndRefund() throws Exception {
        UUID b=booking();pay(b);var q=cancellations.preview(PAX,b);var gate=new CountDownLatch(1);
        try(var workers=Executors.newFixedThreadPool(2)) {
            Callable<BookingCancellationService.Result> action=() -> { await(gate);return cancellations.cancel(PAX,b,confirmation(q)); };
            var first=workers.submit(action);var second=workers.submit(action);gate.countDown();
            assertThat(first.get(10,TimeUnit.SECONDS).cancellationId()).isEqualTo(second.get(10,TimeUnit.SECONDS).cancellationId());
        }
        assertThat(count("booking_cancellation")).isEqualTo(1);assertThat(count("refund_request")).isEqualTo(1);
    }
    private org.springframework.test.web.servlet.ResultActions cancelTrip(String reason, UUID operationId) throws Exception {
        return mvc.perform(patch("/api/v1/staff/trips/{tripId}/status", TRIP)
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                        .user(STAFF.toString()).roles("STAFF"))
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf())
                .contentType("application/json")
                .content(json.writeValueAsString(Map.of("reviewedStatus", "Scheduled", "nextStatus", "Cancelled",
                        "cancellationReason", reason, "operationId", operationId))));
    }

    @Test void operatorCancellationKeepsCheckInAuditAndDoesNotUpgradePriorPassengerCancellation() throws Exception {
        UUID previous=booking(1,100000,A);pay(previous);cancel(previous);
        UUID paid=booking(1,200000,A);pay(paid);UUID pending=booking(1,300000,A);var late=attempt(pending);
        UUID ticket=jdbc.queryForObject("select t.ticket_id from ticket t join booking_seat s using(booking_seat_id) where s.booking_id=?",UUID.class,paid);
        jdbc.update("update ticket set status='CheckedIn',checked_in_at=issued_at,checked_in_by_staff_id=? where ticket_id=?",STAFF,ticket);
        jdbc.update("insert into ticket_check_in_audit(check_in_id,ticket_id,staff_account_id,checked_in_at,booking_id,trip_id,boarding_stop_id) select ?,t.ticket_id,t.checked_in_by_staff_id,t.checked_in_at,t.booking_id,t.trip_id,b.from_stop_id from ticket t join booking b using(booking_id) where t.ticket_id=?",UUID.randomUUID(),ticket);
        var audit=jdbc.queryForList("select * from ticket_check_in_audit");
        UUID operationId = UUID.randomUUID();
        cancelTrip("  ", operationId).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CANCELLATION_REASON_REQUIRED"));
        cancelTrip("  Service cancelled  ", operationId).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("Cancelled"));
        cancelTrip("Service cancelled", operationId).andExpect(status().isOk());
        cancelTrip("Different reason", operationId).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OPERATION_CONFLICT"));
        assertThat(count("trip_status_history")).isEqualTo(1);
        cancelTrip("Service cancelled", UUID.randomUUID()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STATUS_CHANGED"));
        assertThat(jdbc.queryForObject("select cancellation_reason from trip_status_history where trip_id=?", String.class, TRIP))
                .isEqualTo("Service cancelled");
        assertThat(jdbc.queryForObject("select status from ticket where ticket_id=?", String.class, ticket)).isEqualTo("Cancelled");
        assertThat(jdbc.queryForList("select * from ticket_check_in_audit")).isEqualTo(audit);
        assertThat(jdbc.queryForObject("select requested_amount_vnd from refund_request where booking_id=?",Long.class,previous)).isEqualTo(90000);
        assertThat(jdbc.queryForObject("select requested_amount_vnd from refund_request where booking_id=?",Long.class,paid)).isEqualTo(200000);
        assertThat(count("booking_cancellation")).isEqualTo(3);
        notify(late,"98765");notify(late,"98765");
        assertThat(jdbc.queryForObject("select requested_amount_vnd from refund_request where booking_id=?",Long.class,pending)).isEqualTo(300000);
        assertThat(count("refund_request")).isEqualTo(3);
    }
    @Test void operatorHookRejectsMissingTransactionWrongRoleAndWrongTripState() {
        assertThatThrownBy(() -> operations.cancelForOperatorTripCancellation(TRIP,"Reason",staff()))
                .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
        var tx=new TransactionTemplate(transactions);
        code(() -> tx.execute(t -> operations.cancelForOperatorTripCancellation(TRIP,"Reason",new BookingOperationsPort.OperatorRequester(PAX,"PASSENGER",true))),"ACCESS_DENIED");
        code(() -> tx.execute(t -> operations.cancelForOperatorTripCancellation(TRIP,"Reason",staff())),"CANCELLATION_NOT_ALLOWED");
        tx.setReadOnly(true);
        assertThatThrownBy(() -> tx.execute(t -> operations.cancelForOperatorTripCancellation(TRIP,"Reason",staff())))
                .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
    }
    @Test void failureInOperatorHookRollsBackTripAndAllBookings() throws Exception {
        UUID first=booking(1,100000,A);pay(first);UUID second=booking(1,200000,A);pay(second);
        jdbc.execute("alter table refund_request add constraint injected_failure check(requested_amount_vnd<>200000)");
        try { cancelTrip("Service cancelled", UUID.randomUUID()).andExpect(status().isServiceUnavailable()); }
        finally { jdbc.execute("alter table refund_request drop constraint injected_failure"); }
        assertThat(jdbc.queryForObject("select status from trip where trip_id=?",String.class,TRIP)).isEqualTo("Scheduled");
        assertThat(count("trip_status_history")).isZero();
        assertThat(jdbc.queryForList("select status from booking",String.class)).containsOnly("Confirmed");
        assertThat(count("booking_cancellation")).isZero();assertThat(count("refund_request")).isZero();
        assertThat(jdbc.queryForList("select status from ticket",String.class)).containsOnly("Valid");
    }
    @Test void httpSecurityOwnershipStrictParsingAndNoStore() throws Exception {
        UUID b=booking();String path="/api/v1/bookings/"+b;
        mvc.perform(post(path+"/cancellation-preview")).andExpect(status().isForbidden());
        mvc.perform(post(path+"/cancellation-preview").with(csrf())).andExpect(status().isUnauthorized());
        for(String role:List.of("STAFF","ADMINISTRATOR"))
            mvc.perform(post(path+"/cancellation-preview").with(user(STAFF.toString()).roles(role)).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post(path+"/cancellation-preview").with(user(OTHER.toString()).roles("PASSENGER")).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/bookings/"+UUID.randomUUID()+"/cancellation-preview").with(user(PAX.toString()).roles("PASSENGER")).with(csrf())).andExpect(status().isNotFound());
        for(String body:List.of("[]","{} {}","{\"accountId\":\"x\"}","{\"confirmed\":true,\"confirmed\":false}"))
            mvc.perform(post(path+"/cancel").contentType("application/json").content(body).with(user(PAX.toString()).roles("PASSENGER")).with(csrf()))
                    .andExpect(status().isBadRequest()).andExpect(header().string("Cache-Control","no-store"));
        mvc.perform(post(path+"/cancellation-preview").contentType("application/json").content("{ }")
                .with(user(PAX.toString()).roles("PASSENGER")).with(csrf())).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
        var q=cancellations.preview(PAX,b);
        mvc.perform(post(path+"/cancel").contentType("application/json").content(json.writeValueAsString(confirmation(q)))
                .with(user(PAX.toString()).roles("PASSENGER")).with(csrf())).andExpect(status().isOk()).andExpect(jsonPath("bookingStatus").value("Cancelled"));
        assertThat(count("booking_cancellation")).isEqualTo(1);
    }

    @Test void cancellationWinsAgainstIpnAndVerifiedMoneyIsRepaidOnce() throws Exception {
        UUID b=booking();var a=attempt(b);var q=cancellations.preview(PAX,b);
        var locked=new CountDownLatch(1);var release=new CountDownLatch(1);var callbackStarted=new CountDownLatch(1);
        trips.afterLock=() -> {locked.countDown();await(release);};
        try(var workers=Executors.newFixedThreadPool(2)) {
            var cancelling=workers.submit(() -> cancellations.cancel(PAX,b,confirmation(q)));await(locked);
            var callback=workers.submit(() -> {callbackStarted.countDown();notify(a,"12345");});await(callbackStarted);
            release.countDown();assertThat(cancelling.get(10,TimeUnit.SECONDS).bookingStatus()).isEqualTo(BookingStatus.Cancelled);
            callback.get(10,TimeUnit.SECONDS);
        } finally { release.countDown(); }
        assertThat(count("ticket")).isZero();assertThat(count("refund_request")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select requested_amount_vnd from refund_request",Long.class)).isEqualTo(300000);
    }
    @Test void ipnWinsAgainstStalePendingCancellationWithoutChargingUnexpectedFee() throws Exception {
        UUID b=booking();var a=attempt(b);var q=cancellations.preview(PAX,b);
        var locked=new CountDownLatch(1);var release=new CountDownLatch(1);var cancelStarted=new CountDownLatch(1);
        trips.afterPaymentStatus=() -> {locked.countDown();await(release);};
        try(var workers=Executors.newFixedThreadPool(2)) {
            var payment=workers.submit(() -> notify(a,"12345"));await(locked);
            var cancellation=workers.submit(() -> {cancelStarted.countDown();code(() -> cancellations.cancel(PAX,b,confirmation(q)),"CANCELLATION_PREVIEW_CHANGED");});
            await(cancelStarted);release.countDown();payment.get(10,TimeUnit.SECONDS);cancellation.get(10,TimeUnit.SECONDS);
        } finally { release.countDown(); }
        assertThat(count("ticket")).isEqualTo(2);assertThat(count("booking_cancellation")).isZero();assertThat(count("refund_request")).isZero();
    }
    @Test void peerCheckInWinsThenCancellationRechecksLockedTicket() throws Exception {
        UUID b=booking();pay(b);var q=cancellations.preview(PAX,b);
        var locked=new CountDownLatch(1);var release=new CountDownLatch(1);var cancelStarted=new CountDownLatch(1);
        try(var workers=Executors.newFixedThreadPool(2)) {
            var checkIn=workers.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(tx -> {
                trips.lockForPayment(TRIP);jdbc.queryForObject("select booking_id from booking where booking_id=? for update",UUID.class,b);
                UUID ticket=jdbc.queryForObject("select t.ticket_id from ticket t join booking_seat s using(booking_seat_id) where s.booking_id=? order by t.ticket_id limit 1 for update of t",UUID.class,b);
                jdbc.update("update ticket set status='CheckedIn',checked_in_at=issued_at,checked_in_by_staff_id=? where ticket_id=?",STAFF,ticket);
                jdbc.update("insert into ticket_check_in_audit(check_in_id,ticket_id,staff_account_id,checked_in_at,booking_id,trip_id,boarding_stop_id) select ?,t.ticket_id,t.checked_in_by_staff_id,t.checked_in_at,t.booking_id,t.trip_id,b.from_stop_id from ticket t join booking b using(booking_id) where t.ticket_id=?",UUID.randomUUID(),ticket);
                locked.countDown();await(release);
            }));await(locked);
            var cancellation=workers.submit(() -> {cancelStarted.countDown();code(() -> cancellations.cancel(PAX,b,confirmation(q)),"CANCELLATION_NOT_ALLOWED");});
            await(cancelStarted);release.countDown();checkIn.get(10,TimeUnit.SECONDS);cancellation.get(10,TimeUnit.SECONDS);
        } finally {release.countDown();}
        assertThat(count("ticket_check_in_audit")).isEqualTo(1);assertThat(count("booking_cancellation")).isZero();
    }
    @Test void cancellationWinsThenPeerCheckInRejectsWithoutAudit() throws Exception {
        UUID b=booking();pay(b);var q=cancellations.preview(PAX,b);
        var locked=new CountDownLatch(1);var release=new CountDownLatch(1);var checkInStarted=new CountDownLatch(1);
        trips.afterLock=() -> {locked.countDown();await(release);};
        try(var workers=Executors.newFixedThreadPool(2)) {
            var cancellation=workers.submit(() -> cancellations.cancel(PAX,b,confirmation(q)));await(locked);
            var checkIn=workers.submit(() -> {checkInStarted.countDown();return new TransactionTemplate(transactions).execute(tx -> {
                trips.lockForPayment(TRIP);
                String status=jdbc.queryForObject("select status from booking where booking_id=? for update",String.class,b);
                return status.equals("Confirmed");
            });});
            await(checkInStarted);release.countDown();cancellation.get(10,TimeUnit.SECONDS);
            assertThat(checkIn.get(10,TimeUnit.SECONDS)).isFalse();
        } finally {release.countDown();}
        assertThat(count("ticket_check_in_audit")).isZero();assertThat(jdbc.queryForList("select status from ticket",String.class)).containsOnly("Cancelled");
    }
    @Test void cleanupWinsThenCancellationReadsExpiredBooking() throws Exception {
        UUID b=booking();var q=cancellations.preview(PAX,b);time.set(NOW.plusSeconds(600));
        var changed=new CountDownLatch(1);var release=new CountDownLatch(1);var cancelStarted=new CountDownLatch(1);
        try(var workers=Executors.newFixedThreadPool(2)) {
            var cleanup=workers.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(tx -> {
                assertThat(expiry.expireDueBookings()).isEqualTo(1);changed.countDown();await(release);
            }));await(changed);
            var cancellation=workers.submit(() -> {cancelStarted.countDown();code(() -> cancellations.cancel(PAX,b,confirmation(q)),"CANCELLATION_PREVIEW_CHANGED");});
            await(cancelStarted);release.countDown();cleanup.get(10,TimeUnit.SECONDS);cancellation.get(10,TimeUnit.SECONDS);
        } finally {release.countDown();}
        assertThat(count("booking_cancellation")).isZero();assertThat(jdbc.queryForObject("select status from booking where booking_id=?",String.class,b)).isEqualTo("Expired");
    }

    @Test void operatorWinsAgainstPassengerCancellationWithoutDuplicateRefund() throws Exception {
        UUID b=booking();pay(b);var q=cancellations.preview(PAX,b);
        var locked=new CountDownLatch(1);var release=new CountDownLatch(1);var passengerStarted=new CountDownLatch(1);
        trips.afterLock=() -> {locked.countDown();await(release);};
        try(var workers=Executors.newFixedThreadPool(2)) {
            var operator=workers.submit(this::operator);await(locked);
            var passenger=workers.submit(() -> {passengerStarted.countDown();return cancellations.cancel(PAX,b,confirmation(q));});
            await(passengerStarted);release.countDown();assertThat(operator.get(10,TimeUnit.SECONDS).bookingsCancelled()).isEqualTo(1);
            assertThat(passenger.get(10,TimeUnit.SECONDS).source()).isEqualTo("Operator");
        } finally {release.countDown();}
        assertThat(count("refund_request")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select requested_amount_vnd from refund_request",Long.class)).isEqualTo(300000);
    }
    @Test void passengerWinsAgainstOperatorCancellationKeepsOriginalPolicy() throws Exception {
        UUID b=booking();pay(b);var q=cancellations.preview(PAX,b);
        var locked=new CountDownLatch(1);var release=new CountDownLatch(1);var operatorStarted=new CountDownLatch(1);
        trips.afterLock=() -> {locked.countDown();await(release);};
        try(var workers=Executors.newFixedThreadPool(2)) {
            var passenger=workers.submit(() -> cancellations.cancel(PAX,b,confirmation(q)));await(locked);
            var operator=workers.submit(() -> {operatorStarted.countDown();return operator();});
            await(operatorStarted);release.countDown();assertThat(passenger.get(10,TimeUnit.SECONDS).source()).isEqualTo("Passenger");
            assertThat(operator.get(10,TimeUnit.SECONDS).bookingsCancelled()).isZero();
        } finally {release.countDown();}
        assertThat(count("refund_request")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select requested_amount_vnd from refund_request",Long.class)).isEqualTo(270000);
    }

    static void await(CountDownLatch latch) {
        try { if(!latch.await(10,TimeUnit.SECONDS))throw new IllegalStateException("Test synchronization timed out"); }
        catch(InterruptedException failure) { Thread.currentThread().interrupt();throw new IllegalStateException(failure); }
    }
    static class TestTrips implements BookingInputs.PaymentTrips,BookingInputs.CancellationTrips {
        final TripBookingInputsAdapter adapter;
        volatile Runnable afterLock=() -> {};
        volatile Runnable afterFacts=() -> {};
        volatile Runnable afterPaymentStatus=() -> {};
        TestTrips(TripBookingInputsAdapter adapter) { this.adapter=adapter; }
        public void lockForPayment(UUID id) {
            adapter.lockForPayment(id);
        }
        public void lockForCancellation(UUID id) { adapter.lockForCancellation(id);afterLock.run(); }
        public TripStatus paymentStatus(UUID id) { afterPaymentStatus.run();return adapter.paymentStatus(id); }
        public TripStatus status(UUID id) { return adapter.status(id); }
        public BookingInputs.CancellationFacts getCancellationFacts(UUID id,UUID stop) {
            var facts = adapter.getCancellationFacts(id, stop);
            afterFacts.run();
            return facts;
        }
    }
    @TestConfiguration static class Inputs {
        @Bean @Primary TestTrips cancellationTrips(TripBookingInputsAdapter adapter) { return new TestTrips(adapter); }
        @Bean @Primary VnpayGateway cancellationGateway() {
            var p=mock(VnpayProperties.class);when(p.configured()).thenReturn(true);when(p.tmnCode()).thenReturn("TESTCODE");when(p.hashSecret()).thenReturn(SECRET);
            when(p.paymentUrl()).thenReturn(URI.create("https://sandbox.vnpayment.vn/paymentv2/vpcpay.html"));
            when(p.returnUrl()).thenReturn(URI.create("https://merchant.example/return"));when(p.timeout()).thenReturn(Duration.ofSeconds(1));
            return new VnpayGateway(p);
        }
    }
}
