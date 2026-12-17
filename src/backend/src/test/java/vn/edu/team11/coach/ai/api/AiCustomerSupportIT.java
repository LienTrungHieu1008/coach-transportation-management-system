package vn.edu.team11.coach.ai.api;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.team11.coach.ai.application.AiAccessErrorCode;
import vn.edu.team11.coach.ai.application.AiProviderAccessException;
import vn.edu.team11.coach.ai.application.LlmGateway;
import vn.edu.team11.coach.ai.application.LlmGenerationResult;
import vn.edu.team11.coach.ai.infrastructure.InMemoryAiQuotaRepository;
import vn.edu.team11.coach.booking.application.BookingHoldService;
import vn.edu.team11.coach.booking.domain.BookingSelection;
import vn.edu.team11.coach.trip.TripSearchTestData;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.flyway.schemas=ai_p12_test",
        "spring.flyway.default-schema=ai_p12_test",
        "spring.datasource.hikari.schema=ai_p12_test",
        "booking.expiry.cleanup.enabled=false",
        "booking.payment.recovery.enabled=false"
})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AiCustomerSupportIT {
    private static final UUID PASSENGER_A_ID = UUID.fromString("a1111111-1111-4111-8111-111111111111");
    private static final UUID PASSENGER_B_ID = UUID.fromString("b2222222-2222-4222-8222-222222222222");
    private static final UUID STAFF_ID = UUID.fromString("c3333333-3333-4333-8333-333333333333");
    private static final String PASSWORD = "p12-test-password";
    private static final String PASSWORD_HASH = new BCryptPasswordEncoder(4).encode(PASSWORD);
    private static final Instant FIXED_NOW = TripSearchTestData.NOW;

    @Autowired private DataSource dataSource;
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private InMemoryAiQuotaRepository quotaRepository;
    @Autowired private BookingHoldService bookingHoldService;
    @Autowired private PlatformTransactionManager transactions;

    @MockitoBean private LlmGateway llmGateway;
    @MockitoBean(name = "aiClock") private Clock aiClock;
    @MockitoBean(name = "tripSearchClock") private Clock tripSearchClock;
    @MockitoBean(name = "bookingClock") private Clock bookingClock;
    @MockitoBean(name = "loginClock") private Clock loginClock;

    @BeforeEach
    void setUp() {
        quotaRepository.reset();
        when(aiClock.instant()).thenReturn(FIXED_NOW);
        when(tripSearchClock.instant()).thenReturn(FIXED_NOW);
        when(bookingClock.instant()).thenReturn(FIXED_NOW);
        when(loginClock.instant()).thenReturn(FIXED_NOW);

        jdbc.execute("TRUNCATE spring_session, identity_account, route, stop, vehicle CASCADE");
        new ResourceDatabasePopulator(new ClassPathResource("fixtures/trip_demo.sql")).execute(dataSource);

        seedAccount(PASSENGER_A_ID, "p12.owner.a@example.invalid", "Hành khách A", "PASSENGER");
        seedAccount(PASSENGER_B_ID, "p12.other.b@example.invalid", "Hành khách B", "PASSENGER");
        seedAccount(STAFF_ID, "p12.staff@example.invalid", "Nhân viên C", "STAFF");
    }

    @AfterAll
    void tearDownSchema() {
        jdbc.execute("DROP SCHEMA ai_p12_test CASCADE");
    }

    @Test
    void rejectsRequestWithoutCsrfToken() throws Exception {
        mvc.perform(post("/api/v1/ai/support")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("message", "Chính sách giữ ghế?"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
    }

    @Test
    void publicVietnameseFaqQuestionSucceedsWithApprovedBundleWithoutLogin() throws Exception {
        when(llmGateway.generateText(anyString(), any(), any()))
                .thenReturn(new LlmGenerationResult(
                        "{\"language\":\"vi\",\"category\":\"GENERAL_POLICY\",\"topic\":\"seat_hold\"}",
                        "gemini-flash-lite-latest",
                        "STOP",
                        120L));

        mvc.perform(post("/api/v1/ai/support")
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("message", "Thời gian giữ ghế là bao lâu?"))))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("Success"))
                .andExpect(jsonPath("$.sourceType").value("FAQ_APPROVED"))
                .andExpect(jsonPath("$.topic").value("seat_hold"))
                .andExpect(jsonPath("$.answer").value(org.hamcrest.Matchers.containsString("10 phút")));
    }

    @Test
    void publicTripFactQuestionA8ReadsVerifiedPostgresTrip() throws Exception {
        mvc.perform(post("/api/v1/ai/support")
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "message", "Xem thông tin chuyến xe này",
                                "tripId", TripSearchTestData.DAY.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Success"))
                .andExpect(jsonPath("$.sourceType").value("TRIP_QUERY_PORT"))
                .andExpect(jsonPath("$.sourceRef").value(TripSearchTestData.DAY.toString()))
                .andExpect(jsonPath("$.publicTripFacts.tripId").value(TripSearchTestData.DAY.toString()))
                .andExpect(jsonPath("$.publicTripFacts.stops.length()").value(3))
                .andExpect(jsonPath("$.publicTripFacts.fares.length()").value(2));

        verify(llmGateway, never()).generateText(anyString(), any(), any());
    }

    @Test
    void realBookingQueryPortAdapterEnforcesOwnerOtherUserAndUnpaidPendingCases() throws Exception {
        // Seed 2 real bookings owned by Passenger A in PostgreSQL:
        // 1) Confirmed booking with Succeeded payment + Valid ticket
        BookingHoldService.Creation confirmedCreated = createRealBooking(PASSENGER_A_ID, 1);
        confirmRealBooking(confirmedCreated.booking().bookingId());
        String confirmedRef = confirmedCreated.booking().bookingReference();

        // 2) Unpaid Pending booking with no payment attempt (paymentStatus == null, ticketStatus == null)
        BookingHoldService.Creation pendingCreated = createRealBooking(PASSENGER_A_ID, 1);
        String pendingRef = pendingCreated.booking().bookingReference();

        // 1. Unauthenticated guest -> A4 401 LOGIN_REQUIRED
        mvc.perform(post("/api/v1/ai/support")
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "message", "Xem đặt chỗ của tôi",
                                "bookingReference", confirmedRef))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AI_LOGIN_REQUIRED"))
                .andExpect(jsonPath("$.reason").value("LOGIN_REQUIRED"))
                .andExpect(jsonPath("$.suggestedUseCase").value("UC-P02"));

        // 2. Owner Passenger A logs in via real P02 -> sees Confirmed + Succeeded + Valid ticket
        SessionAndCsrf ownerSession = loginAs("p12.owner.a@example.invalid");

        mvc.perform(post("/api/v1/ai/support")
                        .cookie(ownerSession.cookie())
                        .header("X-CSRF-TOKEN", ownerSession.csrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "message", "Kiểm tra đặt chỗ của tôi",
                                "bookingReference", confirmedRef))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Success"))
                .andExpect(jsonPath("$.sourceType").value("BOOKING_QUERY_PORT"))
                .andExpect(jsonPath("$.sourceRef").value(confirmedRef))
                .andExpect(jsonPath("$.bookingFacts.bookingStatus").value("Confirmed"))
                .andExpect(jsonPath("$.bookingFacts.paymentStatus").value("Succeeded"))
                .andExpect(jsonPath("$.bookingFacts.seats[0].ticketStatus").value("Valid"))
                .andExpect(jsonPath("$.bookingFacts.refundStatuses[0]").value("NotRequired"))
                .andExpect(jsonPath("$.bookingFacts.reconciliationStatuses[0]").value("NotRequired"));

        // 3. Owner Passenger A views newly held unpaid Pending booking (embedded in message) -> paymentStatus null, "Chưa có giao dịch"
        mvc.perform(post("/api/v1/ai/support")
                        .cookie(ownerSession.cookie())
                        .header("X-CSRF-TOKEN", ownerSession.csrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "message", "Kiểm tra đơn mới giữ ghế " + pendingRef))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Success"))
                .andExpect(jsonPath("$.sourceType").value("BOOKING_QUERY_PORT"))
                .andExpect(jsonPath("$.sourceRef").value(pendingRef))
                .andExpect(jsonPath("$.bookingFacts.bookingStatus").value("Pending"))
                .andExpect(jsonPath("$.bookingFacts.paymentStatus").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.bookingFacts.seats[0].ticketStatus").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.answer").value(org.hamcrest.Matchers.containsString("Chưa có giao dịch")));

        // 4. Another Passenger B logs in via real P02 -> asking Owner A's booking gets SAME 404 as non-existent booking
        SessionAndCsrf otherSession = loginAs("p12.other.b@example.invalid");

        mvc.perform(post("/api/v1/ai/support")
                        .cookie(otherSession.cookie())
                        .header("X-CSRF-TOKEN", otherSession.csrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "message", "Kiểm tra đặt chỗ này giúp tôi",
                                "bookingReference", confirmedRef))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("AI_BOOKING_INACCESSIBLE"))
                .andExpect(jsonPath("$.reason").value("BOOKING_INACCESSIBLE"))
                .andExpect(jsonPath("$.bookingFacts").doesNotExist());

        mvc.perform(post("/api/v1/ai/support")
                        .cookie(otherSession.cookie())
                        .header("X-CSRF-TOKEN", otherSession.csrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "message", "Kiểm tra đặt chỗ không tồn tại",
                                "bookingReference", "BK-NON-EXISTENT-999"))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("AI_BOOKING_INACCESSIBLE"))
                .andExpect(jsonPath("$.reason").value("BOOKING_INACCESSIBLE"))
                .andExpect(jsonPath("$.bookingFacts").doesNotExist());

        // 5. Staff logs in via real P02 -> 403 ACCESS_DENIED
        SessionAndCsrf staffSession = loginAs("p12.staff@example.invalid");

        mvc.perform(post("/api/v1/ai/support")
                        .cookie(staffSession.cookie())
                        .header("X-CSRF-TOKEN", staffSession.csrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "message", "Xem đặt chỗ này",
                                "bookingReference", confirmedRef))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        // Ensure Gemini was NEVER called with any private Booking data!
        verify(llmGateway, never()).generateText(anyString(), any(), any());
    }

    @Test
    void providerErrorAndPiiRejectionReturnExpectedFallbacks() throws Exception {
        mvc.perform(post("/api/v1/ai/support")
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("message", "Gửi về user@example.com"))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("AI_UNSAFE_INPUT"))
                .andExpect(jsonPath("$.reason").value("UNSAFE_INPUT"));

        when(llmGateway.generateText(anyString(), any(), any()))
                .thenThrow(new AiProviderAccessException(
                        AiAccessErrorCode.PROVIDER_UNAVAILABLE,
                        "Upstream 503",
                        503,
                        "UNAVAILABLE"));

        mvc.perform(post("/api/v1/ai/support")
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("message", "Chính sách hoàn tiền thế nào?"))))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("AI_SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.status").value("Fallback"))
                .andExpect(jsonPath("$.reason").value("SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.suggestedUseCase").value("UC-P04"));
    }

    @Test
    void sharedQuotaCountsThreeP11AndTwoP12RequestsThenReturns429OnSixth() throws Exception {
        SessionAndCsrf ownerSession = loginAs("p12.owner.a@example.invalid");

        // Stub P11 (RECOMMEND_TRIP) and P12 (GENERAL_POLICY) responses so all 5 pass quota cleanly
        String p11Json = "{\"language\":\"vi\",\"intent\":\"RECOMMEND_TRIP\",\"fromStopName\":\"Demo Stop A\",\"toStopName\":\"Demo Stop C\",\"boardingDate\":\"2026-11-20\"}";
        when(llmGateway.generateText(anyString(), any(), any()))
                .thenReturn(new LlmGenerationResult(p11Json, "gemini-flash-lite-latest", "STOP", 100L))
                .thenReturn(new LlmGenerationResult(p11Json, "gemini-flash-lite-latest", "STOP", 100L))
                .thenReturn(new LlmGenerationResult(p11Json, "gemini-flash-lite-latest", "STOP", 100L))
                .thenReturn(new LlmGenerationResult(
                        "{\"language\":\"vi\",\"category\":\"GENERAL_POLICY\",\"topic\":\"seat_hold\"}",
                        "gemini-flash-lite-latest",
                        "STOP",
                        100L))
                .thenReturn(new LlmGenerationResult(
                        "{\"language\":\"vi\",\"category\":\"GENERAL_POLICY\",\"topic\":\"payment\"}",
                        "gemini-flash-lite-latest",
                        "STOP",
                        100L));

        // 3 requests to P11 (/api/v1/ai/trip-recommendations)
        for (int i = 0; i < 3; i++) {
            mvc.perform(post("/api/v1/ai/trip-recommendations")
                            .cookie(ownerSession.cookie())
                            .header("X-CSRF-TOKEN", ownerSession.csrfToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(Map.of("message", "Gợi ý chuyến đi ngày 20/11/2026"))))
                    .andExpect(status().isOk());
        }

        // 2 requests to P12 (/api/v1/ai/support) -> total 5 requests in 1-minute window
        for (int i = 0; i < 2; i++) {
            mvc.perform(post("/api/v1/ai/support")
                            .cookie(ownerSession.cookie())
                            .header("X-CSRF-TOKEN", ownerSession.csrfToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(Map.of("message", "Chính sách giữ ghế và thanh toán?"))))
                    .andExpect(status().isOk());
        }

        // 6th request within the same 1-minute window -> 429 AI_LIMIT_REACHED
        mvc.perform(post("/api/v1/ai/support")
                        .cookie(ownerSession.cookie())
                        .header("X-CSRF-TOKEN", ownerSession.csrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("message", "Hỏi thêm lượt thứ 6"))))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.code").value("AI_LIMIT_REACHED"))
                .andExpect(jsonPath("$.reason").value("LIMIT_REACHED"))
                .andExpect(jsonPath("$.retryAfterSeconds").isNumber());
    }

    private BookingHoldService.Creation createRealBooking(UUID accountId, int seatCount) {
        List<UUID> seats = jdbc.queryForList(
                "SELECT physical_seat_id FROM physical_seat WHERE physical_seat_id NOT IN (SELECT physical_seat_id FROM booking_seat) ORDER BY physical_seat_id LIMIT ?",
                UUID.class,
                seatCount);
        assertThat(seats).hasSize(seatCount);
        var selection = new BookingSelection(
                TripSearchTestData.DAY,
                TripSearchTestData.A,
                TripSearchTestData.C,
                seats.stream().map(id -> new BookingSelection.Seat(id, "Hành khách " + id)).toList());
        return bookingHoldService.create(accountId, selection, seatCount * 250_000L, UUID.randomUUID());
    }

    private void confirmRealBooking(UUID bookingId) {
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            UUID attemptId = UUID.randomUUID();
            UUID txId = UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO payment_attempt(attempt_id, booking_id, passenger_account_id, request_key, reference, ordinal,
                        amount_vnd, status, created_at, expires_at, ip_address, next_query_at)
                    SELECT ?, booking_id, passenger_account_id, ?, ?, 1, total_amount_vnd, 'Succeeded', hold_created_at, expires_at, '127.0.0.1', hold_created_at
                    FROM booking WHERE booking_id = ?
                    """, attemptId, UUID.randomUUID(), attemptId.toString(), bookingId);
            jdbc.update("""
                    INSERT INTO payment_transaction(transaction_id, attempt_id, provider_transaction_id, amount_vnd, paid_at, verified_at)
                    SELECT ?, attempt_id, '123456789', amount_vnd, created_at, created_at FROM payment_attempt WHERE attempt_id = ?
                    """, txId, attemptId);
            jdbc.update("UPDATE booking SET status = 'Confirmed', fulfilled_by_transaction_id = ? WHERE booking_id = ?", txId, bookingId);
            jdbc.update("UPDATE seat_allocation SET kind = 'Confirmed', expires_at = NULL WHERE booking_id = ?", bookingId);
            for (UUID bookingSeatId : jdbc.queryForList("SELECT booking_seat_id FROM booking_seat WHERE booking_id = ?", UUID.class, bookingId)) {
                UUID ticketId = UUID.randomUUID();
                jdbc.update("""
                        INSERT INTO ticket(ticket_id, booking_seat_id, ticket_code, status, issued_at, booking_id, trip_id, physical_seat_id)
                        SELECT ?, s.booking_seat_id, ?, 'Valid', b.hold_created_at, b.booking_id, b.trip_id, s.physical_seat_id
                        FROM booking_seat s JOIN booking b USING(booking_id) WHERE s.booking_seat_id = ?
                        """, ticketId, "TK-" + ticketId.toString().replace("-", "").toUpperCase(), bookingSeatId);
            }
        });
    }

    private void seedAccount(UUID id, String email, String fullName, String role) {
        jdbc.update("""
                INSERT INTO identity_account (account_id, email, password_hash, full_name, phone, role, status)
                VALUES (?, ?, ?, ?, '0000000000', ?, 'ACTIVE')
                """, id, email, PASSWORD_HASH, fullName, role);
    }

    private SessionAndCsrf loginAs(String email) throws Exception {
        SessionAndCsrf guest = fetchCsrf(null);

        MvcResult loginResult = mvc.perform(post("/api/v1/auth/login")
                        .cookie(guest.cookie())
                        .header("X-CSRF-TOKEN", guest.csrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD))))
                .andExpect(status().isOk())
                .andReturn();

        Cookie authCookie = extractSessionCookie(loginResult);
        assertThat(authCookie).isNotNull();
        return fetchCsrf(authCookie);
    }

    private SessionAndCsrf fetchCsrf(Cookie existingCookie) throws Exception {
        var req = get("/api/session/csrf");
        if (existingCookie != null) {
            req.cookie(existingCookie);
        }
        MvcResult result = mvc.perform(req)
                .andExpect(status().isOk())
                .andReturn();
        String token = json.readTree(result.getResponse().getContentAsString()).path("token").asText();
        assertThat(token).isNotBlank();
        Cookie nextCookie = extractSessionCookie(result);
        Cookie effective = nextCookie != null ? nextCookie : existingCookie;
        assertThat(effective).isNotNull();
        return new SessionAndCsrf(effective, token);
    }

    private static Cookie extractSessionCookie(MvcResult result) {
        Cookie direct = result.getResponse().getCookie("SESSION");
        if (direct != null) {
            return direct;
        }
        for (String header : result.getResponse().getHeaders("Set-Cookie")) {
            String firstPart = header.split(";", 2)[0].trim();
            int eq = firstPart.indexOf('=');
            if (eq > 0 && "SESSION".equals(firstPart.substring(0, eq).trim())) {
                return new Cookie("SESSION", firstPart.substring(eq + 1).trim());
            }
        }
        return null;
    }

    private record SessionAndCsrf(Cookie cookie, String csrfToken) {
    }
}
