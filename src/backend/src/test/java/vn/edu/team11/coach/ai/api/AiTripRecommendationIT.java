package vn.edu.team11.coach.ai.api;

import java.time.Clock;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import vn.edu.team11.coach.ai.application.AiAccessErrorCode;
import vn.edu.team11.coach.ai.application.AiProviderAccessException;
import vn.edu.team11.coach.ai.application.LlmGateway;
import vn.edu.team11.coach.ai.application.LlmGenerationResult;
import vn.edu.team11.coach.ai.infrastructure.InMemoryAiQuotaRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static vn.edu.team11.coach.trip.TripSearchTestData.A;
import static vn.edu.team11.coach.trip.TripSearchTestData.B;
import static vn.edu.team11.coach.trip.TripSearchTestData.C;
import static vn.edu.team11.coach.trip.TripSearchTestData.CUTOFF;
import static vn.edu.team11.coach.trip.TripSearchTestData.DAY;
import static vn.edu.team11.coach.trip.TripSearchTestData.NIGHT;
import static vn.edu.team11.coach.trip.TripSearchTestData.NOW;

@SpringBootTest
@AutoConfigureMockMvc
@Sql(scripts = "/fixtures/trip_demo.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class AiTripRecommendationIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private InMemoryAiQuotaRepository quotaRepository;

    @MockitoBean(name = "tripSearchClock")
    private Clock tripSearchClock;

    @MockitoBean(name = "tripDetailsClock")
    private Clock tripDetailsClock;

    @MockitoBean(name = "aiClock")
    private Clock aiClock;

    @MockitoBean
    private LlmGateway llmGateway;

    @BeforeEach
    void setUp() {
        quotaRepository.reset();
        when(tripSearchClock.instant()).thenReturn(NOW);
        when(tripDetailsClock.instant()).thenReturn(NOW);
        when(aiClock.instant()).thenReturn(NOW);
    }

    @AfterEach
    void tearDown() {
        jdbcTemplate.execute(
                "TRUNCATE TABLE leg_fare, trip_stop, trip, schedule, physical_seat, vehicle, route_stop, stop, route CASCADE");
    }

    private CsrfSession startAnonymousSession() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/session/csrf"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        Cookie sessionCookie = result.getResponse().getCookie("SESSION");
        assertThat(sessionCookie).isNotNull();
        return new CsrfSession(sessionCookie, json.path("headerName").asText(), json.path("token").asText());
    }

    @Test
    void recommendsRealTripsFromPostgresAndCanOpenP05TripDetails() throws Exception {
        when(llmGateway.generateText(any(), any(), any())).thenReturn(new LlmGenerationResult(
                """
                {
                  "language": "vi",
                  "intent": "RECOMMEND_TRIP",
                  "fromStopName": "Demo Stop A",
                  "toStopName": "Demo Stop C",
                  "boardingDate": "2026-11-20",
                  "earliestBoardingTime": "08:00",
                  "latestBoardingTime": "12:00",
                  "maxFareAmountVnd": 300000,
                  "vehicleType": "Demo coach",
                  "unsupportedCriteria": [],
                  "clarificationNote": null
                }
                """,
                "gemini-flash-lite-latest",
                "STOP",
                140L));

        CsrfSession csrf = startAnonymousSession();
        MvcResult recResult = mockMvc.perform(post("/api/v1/ai/trip-recommendations")
                        .cookie(csrf.sessionCookie())
                        .header(csrf.headerName(), csrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", "Tìm xe Demo coach từ Demo Stop A đi Demo Stop C ngày 20/11/2026 buổi sáng dưới 300k"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Success"))
                .andExpect(jsonPath("$.sourceType").value("TRIP_QUERY_PORT"))
                .andExpect(jsonPath("$.trips.length()").value(1))
                .andExpect(jsonPath("$.trips[0].tripId").value(DAY.toString()))
                .andExpect(jsonPath("$.trips[0].fareAmountVnd").value(250000))
                .andExpect(jsonPath("$.trips[0].fromStopId").value(A.toString()))
                .andExpect(jsonPath("$.trips[0].toStopId").value(C.toString()))
                .andReturn();

        JsonNode body = objectMapper.readTree(recResult.getResponse().getContentAsString());
        String tripId = body.path("trips").get(0).path("tripId").asText();
        String fromStopId = body.path("trips").get(0).path("fromStopId").asText();
        String toStopId = body.path("trips").get(0).path("toStopId").asText();

        // Verify the recommended Trip opens directly in P05 Trip Details with matching segment fare.
        mockMvc.perform(get("/api/v1/trips/" + tripId)
                        .param("fromStopId", fromStopId)
                        .param("toStopId", toStopId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tripId").value(DAY.toString()))
                .andExpect(jsonPath("$.selectedSegment.fareAmountVnd").value(250000))
                .andExpect(jsonPath("$.bookingEligibility.allowed").value(true));
    }

    @Test
    void asksClarificationWhenRequiredCriteriaMissing() throws Exception {
        when(llmGateway.generateText(any(), any(), any())).thenReturn(new LlmGenerationResult(
                """
                {
                  "language": "vi",
                  "intent": "RECOMMEND_TRIP",
                  "fromStopName": "Demo Stop A",
                  "toStopName": null,
                  "boardingDate": null,
                  "unsupportedCriteria": []
                }
                """,
                "gemini-flash-lite-latest",
                "STOP",
                100L));

        CsrfSession csrf = startAnonymousSession();
        mockMvc.perform(post("/api/v1/ai/trip-recommendations")
                        .cookie(csrf.sessionCookie())
                        .header(csrf.headerName(), csrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "Tìm xe đi từ Demo Stop A"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Clarification"))
                .andExpect(jsonPath("$.reason").value("INVALID_CRITERIA"))
                .andExpect(jsonPath("$.understoodCriteria.fromStopName").value("Demo Stop A"))
                .andExpect(jsonPath("$.missingFields[0]").value("toStop"))
                .andExpect(jsonPath("$.missingFields[1]").value("boardingDate"))
                .andExpect(jsonPath("$.trips").isEmpty())
                .andExpect(jsonPath("$.suggestedUseCase").value("UC-P04"));
    }

    @Test
    void returns503FallbackWhenProviderDoesNotRespond() throws Exception {
        when(llmGateway.generateText(any(), any(), any())).thenThrow(new AiProviderAccessException(
                AiAccessErrorCode.PROVIDER_TIMEOUT,
                "Gemini timed out",
                null,
                "HTTP_TIMEOUT"));

        CsrfSession csrf = startAnonymousSession();
        mockMvc.perform(post("/api/v1/ai/trip-recommendations")
                        .cookie(csrf.sessionCookie())
                        .header(csrf.headerName(), csrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "Tìm xe từ Demo Stop A đi Demo Stop C ngày 20/11/2026"))))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("AI_TIMEOUT"))
                .andExpect(jsonPath("$.status").value("Fallback"))
                .andExpect(jsonPath("$.reason").value("TIMEOUT"))
                .andExpect(jsonPath("$.suggestedUseCase").value("UC-P04"))
                .andExpect(jsonPath("$.fieldErrors").isEmpty())
                .andExpect(jsonPath("$.retryAfterSeconds").doesNotExist());
    }

    @Test
    void returns503FallbackWhenAllCandidateTripsHaveIncompleteEssentialData() throws Exception {
        jdbcTemplate.update("DELETE FROM leg_fare WHERE trip_id IN (?, ?) AND from_stop_id = ?", DAY, NIGHT, B);
        when(llmGateway.generateText(any(), any(), any())).thenReturn(new LlmGenerationResult(
                """
                {
                  "language": "vi",
                  "intent": "RECOMMEND_TRIP",
                  "fromStopName": "Demo Stop A",
                  "toStopName": "Demo Stop C",
                  "boardingDate": "2026-11-20",
                  "unsupportedCriteria": []
                }
                """,
                "gemini-flash-lite-latest",
                "STOP",
                95L));

        CsrfSession csrf = startAnonymousSession();
        mockMvc.perform(post("/api/v1/ai/trip-recommendations")
                        .cookie(csrf.sessionCookie())
                        .header(csrf.headerName(), csrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "Tìm xe từ Demo Stop A đi Demo Stop C ngày 20/11/2026"))))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("AI_SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.status").value("Fallback"))
                .andExpect(jsonPath("$.reason").value("SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.suggestedUseCase").value("UC-P04"));
    }

    @Test
    void returns429WithRetryAfterWhenPerMinuteQuotaExceeded() throws Exception {
        when(llmGateway.generateText(any(), any(), any())).thenReturn(new LlmGenerationResult(
                """
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"Demo Stop A","toStopName":"Demo Stop B","boardingDate":"2026-11-20","unsupportedCriteria":[]}
                """,
                "gemini-flash-lite-latest",
                "STOP",
                60L));

        CsrfSession csrf = startAnonymousSession();
        String payload = objectMapper.writeValueAsString(Map.of("message", "Tìm xe từ Demo Stop A đi Demo Stop B ngày 20/11/2026"));

        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/v1/ai/trip-recommendations")
                            .cookie(csrf.sessionCookie())
                            .header(csrf.headerName(), csrf.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payload))
                    .andExpect(status().isOk());
        }

        MvcResult limited = mockMvc.perform(post("/api/v1/ai/trip-recommendations")
                        .cookie(csrf.sessionCookie())
                        .header(csrf.headerName(), csrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.code").value("AI_LIMIT_REACHED"))
                .andExpect(jsonPath("$.status").value("Fallback"))
                .andExpect(jsonPath("$.reason").value("LIMIT_REACHED"))
                .andExpect(jsonPath("$.suggestedUseCase").value("UC-P04"))
                .andExpect(jsonPath("$.retryAfterSeconds").isNumber())
                .andReturn();

        assertThat(Long.parseLong(limited.getResponse().getHeader("Retry-After"))).isPositive();
    }

    @Test
    void excludesClosedTripsAtBookingCutoffFromRecommendations() throws Exception {
        when(tripSearchClock.instant()).thenReturn(CUTOFF);
        when(tripDetailsClock.instant()).thenReturn(CUTOFF);
        when(aiClock.instant()).thenReturn(CUTOFF);

        // At exact cutoff for DAY (01:30Z), DAY must be excluded while NIGHT remains sellable.
        when(llmGateway.generateText(any(), any(), any())).thenReturn(new LlmGenerationResult(
                """
                {
                  "language": "vi",
                  "intent": "RECOMMEND_TRIP",
                  "fromStopName": "Demo Stop A",
                  "toStopName": "Demo Stop C",
                  "boardingDate": "2026-11-20",
                  "unsupportedCriteria": []
                }
                """,
                "gemini-flash-lite-latest",
                "STOP",
                80L));

        CsrfSession csrf = startAnonymousSession();
        mockMvc.perform(post("/api/v1/ai/trip-recommendations")
                        .cookie(csrf.sessionCookie())
                        .header(csrf.headerName(), csrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", "Tìm xe từ Demo Stop A đi Demo Stop C ngày 20/11/2026"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Success"))
                .andExpect(jsonPath("$.trips.length()").value(1))
                .andExpect(jsonPath("$.trips[0].tripId").value(NIGHT.toString()));

        // When filtering to the morning window where only closed DAY would match, return NO_RESULT.
        when(llmGateway.generateText(any(), any(), any())).thenReturn(new LlmGenerationResult(
                """
                {
                  "language": "vi",
                  "intent": "RECOMMEND_TRIP",
                  "fromStopName": "Demo Stop A",
                  "toStopName": "Demo Stop C",
                  "boardingDate": "2026-11-20",
                  "earliestBoardingTime": "08:00",
                  "latestBoardingTime": "12:00",
                  "unsupportedCriteria": []
                }
                """,
                "gemini-flash-lite-latest",
                "STOP",
                80L));

        mockMvc.perform(post("/api/v1/ai/trip-recommendations")
                        .cookie(csrf.sessionCookie())
                        .header(csrf.headerName(), csrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", "Tìm xe buổi sáng từ Demo Stop A đi Demo Stop C ngày 20/11/2026"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Success"))
                .andExpect(jsonPath("$.reason").value("NO_RESULT"))
                .andExpect(jsonPath("$.trips").isEmpty())
                .andExpect(jsonPath("$.suggestedUseCase").value("UC-P04"));
    }

    private record CsrfSession(Cookie sessionCookie, String headerName, String token) {
    }
}
