package vn.edu.team11.coach.ai.api;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import vn.edu.team11.coach.ai.application.AiAccessErrorCode;
import vn.edu.team11.coach.ai.application.AiProviderAccessException;
import vn.edu.team11.coach.ai.application.LlmGateway;
import vn.edu.team11.coach.ai.application.LlmGenerationResult;
import vn.edu.team11.coach.ai.application.OwnedBookingFactsReader;
import vn.edu.team11.coach.ai.application.OwnedBookingFactsReader.BookingAccessException;
import vn.edu.team11.coach.ai.application.OwnedBookingFactsReader.OwnedBookingFacts;
import vn.edu.team11.coach.ai.application.OwnedBookingFactsReader.SeatTicketFact;
import vn.edu.team11.coach.ai.domain.RequesterContext;
import vn.edu.team11.coach.ai.infrastructure.InMemoryAiQuotaRepository;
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

@SpringBootTest
@AutoConfigureMockMvc
@Sql(scripts = "/fixtures/trip_demo.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
@Sql(scripts = "/fixtures/trip_snapshot_cleanup.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class AiCustomerSupportIT {
    private static final UUID PASSENGER_A_ID = UUID.fromString("a1111111-1111-4111-8111-111111111111");
    private static final UUID PASSENGER_B_ID = UUID.fromString("b2222222-2222-4222-8222-222222222222");
    private static final UUID STAFF_ID = UUID.fromString("c3333333-3333-4333-8333-333333333333");
    private static final String PASSWORD = "p12-test-password";
    private static final String PASSWORD_HASH = new BCryptPasswordEncoder(4).encode(PASSWORD);
    private static final Instant FIXED_NOW = TripSearchTestData.NOW;
    private static final String OWNED_BOOKING_REF = "BK-P12-OWNER-A";
    private static final String PENDING_BOOKING_REF = "BK-P12-PENDING-A";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private InMemoryAiQuotaRepository quotaRepository;

    @MockitoBean private LlmGateway llmGateway;
    @MockitoBean private OwnedBookingFactsReader ownedBookingFactsReader;
    @MockitoBean(name = "aiClock") private Clock aiClock;
    @MockitoBean(name = "tripSearchClock") private Clock tripSearchClock;
    @MockitoBean(name = "loginClock") private Clock loginClock;

    @BeforeEach
    void setUp() {
        quotaRepository.reset();
        when(aiClock.instant()).thenReturn(FIXED_NOW);
        when(tripSearchClock.instant()).thenReturn(FIXED_NOW);
        when(loginClock.instant()).thenReturn(FIXED_NOW);

        seedAccount(PASSENGER_A_ID, "p12.owner.a@example.invalid", "Hành khách A", "PASSENGER");
        seedAccount(PASSENGER_B_ID, "p12.other.b@example.invalid", "Hành khách B", "PASSENGER");
        seedAccount(STAFF_ID, "p12.staff@example.invalid", "Nhân viên C", "STAFF");

        when(ownedBookingFactsReader.getOwnedBookingFacts(anyString(), any(RequesterContext.class)))
                .thenAnswer(invocation -> {
                    String ref = invocation.getArgument(0);
                    RequesterContext ctx = invocation.getArgument(1);
                    if (ctx == null || !ctx.authenticated()) {
                        throw new BookingAccessException(BookingAccessException.Reason.LOGIN_REQUIRED, "Login required");
                    }
                    if (!ctx.isAuthenticatedPassenger()) {
                        throw new BookingAccessException(BookingAccessException.Reason.ACCESS_DENIED, "Passenger only");
                    }
                    if (OWNED_BOOKING_REF.equals(ref) && PASSENGER_A_ID.equals(ctx.accountId())) {
                        return new OwnedBookingFacts(
                                OWNED_BOOKING_REF,
                                "Demo Route",
                                "Demo Stop A",
                                "Demo Stop C",
                                OffsetDateTime.of(2026, 11, 20, 9, 0, 0, 0, ZoneOffset.ofHours(7)),
                                OffsetDateTime.of(2026, 11, 20, 14, 0, 0, 0, ZoneOffset.ofHours(7)),
                                "Confirmed",
                                "Succeeded",
                                List.of("NotRequired"),
                                List.of("NotRequired"),
                                List.of(
                                        new SeatTicketFact("A1", "Valid"),
                                        new SeatTicketFact("A2", "CheckedIn")));
                    }
                    if (PENDING_BOOKING_REF.equals(ref) && PASSENGER_A_ID.equals(ctx.accountId())) {
                        return new OwnedBookingFacts(
                                PENDING_BOOKING_REF,
                                "Demo Route",
                                "Demo Stop A",
                                "Demo Stop C",
                                OffsetDateTime.of(2026, 11, 20, 9, 0, 0, 0, ZoneOffset.ofHours(7)),
                                OffsetDateTime.of(2026, 11, 20, 14, 0, 0, 0, ZoneOffset.ofHours(7)),
                                "Pending",
                                null,
                                List.of(),
                                List.of(),
                                List.of(new SeatTicketFact("B1", null)));
                    }
                    throw new BookingAccessException(
                            BookingAccessException.Reason.BOOKING_INACCESSIBLE,
                            "Booking not owned or missing");
                });
    }

    @AfterEach
    void tearDown() {
        jdbc.update("DELETE FROM spring_session WHERE principal_name IN (?, ?, ?)",
                PASSENGER_A_ID.toString(), PASSENGER_B_ID.toString(), STAFF_ID.toString());
        jdbc.update("DELETE FROM identity_account WHERE account_id IN (?, ?, ?)",
                PASSENGER_A_ID, PASSENGER_B_ID, STAFF_ID);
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
    void publicVietnameseFaqQuestionSucceedsWithoutLogin() throws Exception {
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
    void bookingBranchRequiresLoginThenAllowsOwnerAndBlocksOtherPassengerAndStaff() throws Exception {
        // 1. Unauthenticated guest -> A4 401 LOGIN_REQUIRED
        mvc.perform(post("/api/v1/ai/support")
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "message", "Xem đặt chỗ của tôi",
                                "bookingReference", OWNED_BOOKING_REF))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AI_LOGIN_REQUIRED"))
                .andExpect(jsonPath("$.reason").value("LOGIN_REQUIRED"))
                .andExpect(jsonPath("$.suggestedUseCase").value("UC-P02"));

        // 2. Owner Passenger A logs in via real P02 /api/v1/auth/login -> A9 200 Success
        SessionAndCsrf ownerSession = loginAs("p12.owner.a@example.invalid");

        mvc.perform(post("/api/v1/ai/support")
                        .cookie(ownerSession.cookie())
                        .header("X-CSRF-TOKEN", ownerSession.csrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "message", "Kiểm tra đặt chỗ của tôi",
                                "bookingReference", OWNED_BOOKING_REF))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Success"))
                .andExpect(jsonPath("$.sourceType").value("BOOKING_QUERY_PORT"))
                .andExpect(jsonPath("$.sourceRef").value(OWNED_BOOKING_REF))
                .andExpect(jsonPath("$.bookingFacts.bookingStatus").value("Confirmed"))
                .andExpect(jsonPath("$.bookingFacts.paymentStatus").value("Succeeded"))
                .andExpect(jsonPath("$.bookingFacts.seats[0].seatLabel").value("A1"))
                .andExpect(jsonPath("$.bookingFacts.seats[0].ticketStatus").value("Valid"))
                .andExpect(jsonPath("$.bookingFacts.seats[1].ticketStatus").value("CheckedIn"))
                .andExpect(jsonPath("$.bookingFacts.refundStatuses[0]").value("NotRequired"))
                .andExpect(jsonPath("$.bookingFacts.reconciliationStatuses[0]").value("NotRequired"));

        // 2b. Owner Passenger A asks about newly held Pending booking with null paymentStatus & ticketStatus
        mvc.perform(post("/api/v1/ai/support")
                        .cookie(ownerSession.cookie())
                        .header("X-CSRF-TOKEN", ownerSession.csrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "message", "Kiểm tra đặt chỗ " + PENDING_BOOKING_REF + " mới giữ ghế"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Success"))
                .andExpect(jsonPath("$.sourceType").value("BOOKING_QUERY_PORT"))
                .andExpect(jsonPath("$.sourceRef").value(PENDING_BOOKING_REF))
                .andExpect(jsonPath("$.bookingFacts.bookingStatus").value("Pending"))
                .andExpect(jsonPath("$.bookingFacts.paymentStatus").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.bookingFacts.seats[0].seatLabel").value("B1"))
                .andExpect(jsonPath("$.bookingFacts.seats[0].ticketStatus").value(org.hamcrest.Matchers.nullValue()));

        // 3. Another Passenger B logs in via real P02 and asks about Passenger A's booking -> A5 404 BLOCKED
        SessionAndCsrf otherSession = loginAs("p12.other.b@example.invalid");

        mvc.perform(post("/api/v1/ai/support")
                        .cookie(otherSession.cookie())
                        .header("X-CSRF-TOKEN", otherSession.csrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "message", "Kiểm tra đặt chỗ này giúp tôi",
                                "bookingReference", OWNED_BOOKING_REF))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("AI_BOOKING_INACCESSIBLE"))
                .andExpect(jsonPath("$.reason").value("BOOKING_INACCESSIBLE"))
                .andExpect(jsonPath("$.bookingFacts").doesNotExist());

        // 4. Staff logs in via real P02 and asks personal booking branch -> BR-P12-01 403 BLOCKED
        SessionAndCsrf staffSession = loginAs("p12.staff@example.invalid");

        mvc.perform(post("/api/v1/ai/support")
                        .cookie(staffSession.cookie())
                        .header("X-CSRF-TOKEN", staffSession.csrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "message", "Xem đặt chỗ này",
                                "bookingReference", OWNED_BOOKING_REF))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        // Ensure Gemini was NEVER called with any private Booking data!
        verify(llmGateway, never()).generateText(anyString(), any(), any());
    }

    @Test
    void providerErrorAndPiiRejectionReturnExpectedFallbacks() throws Exception {
        // PII email rejected with 422 before calling Gemini
        mvc.perform(post("/api/v1/ai/support")
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("message", "Gửi về user@example.com"))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("AI_UNSAFE_INPUT"))
                .andExpect(jsonPath("$.reason").value("UNSAFE_INPUT"));

        // Provider unavailable -> 503 Fallback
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
