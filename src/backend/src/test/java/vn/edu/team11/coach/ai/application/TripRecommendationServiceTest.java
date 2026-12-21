package vn.edu.team11.coach.ai.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import vn.edu.team11.coach.ai.domain.ConversationTurn;
import vn.edu.team11.coach.ai.domain.FallbackReason;
import vn.edu.team11.coach.ai.domain.InputSanitizer;
import vn.edu.team11.coach.ai.domain.TripCriteriaValidator;
import vn.edu.team11.coach.ai.infrastructure.InMemoryAiQuotaRepository;
import vn.edu.team11.coach.trip.contract.SellableTrip;
import vn.edu.team11.coach.trip.contract.TripQueryErrorCode;
import vn.edu.team11.coach.trip.contract.TripQueryException;
import vn.edu.team11.coach.trip.contract.TripQueryPort;
import vn.edu.team11.coach.trip.contract.TripSearchCatalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TripRecommendationServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-20T01:00:00Z");
    private static final UUID STOP_A = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID STOP_B = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID TRIP_1 = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

    private LlmGateway llmGateway;
    private TripQueryPort tripQueryPort;
    private InMemoryAiQuotaRepository quotaRepository;
    private TripRecommendationService service;

    @BeforeEach
    void setUp() {
        llmGateway = Mockito.mock(LlmGateway.class);
        tripQueryPort = Mockito.mock(TripQueryPort.class);
        quotaRepository = new InMemoryAiQuotaRepository();
        when(tripQueryPort.getSearchCatalog()).thenReturn(new TripSearchCatalog(
                List.of(
                        new TripSearchCatalog.Stop(STOP_A, "Demo Stop A"),
                        new TripSearchCatalog.Stop(STOP_B, "Demo Stop B")),
                List.of("Demo coach")));

        service = new TripRecommendationService(
                new AiRequestLimiter(quotaRepository, 5, 200),
                new InputSanitizer(),
                llmGateway,
                new TripRecommendationPromptBuilder(),
                new TripCriteriaDraftParser(new ObjectMapper()),
                new TripCriteriaValidator(),
                tripQueryPort,
                Duration.ofSeconds(10),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void returnsRealVerifiedTripsFromTripQueryPort() {
        when(llmGateway.generateText(any(), any(), any())).thenReturn(new LlmGenerationResult(
                """
                {
                  "language": "vi",
                  "intent": "RECOMMEND_TRIP",
                  "fromStopName": "Demo Stop A",
                  "toStopName": "Demo Stop B",
                  "boardingDate": "2026-11-20",
                  "earliestBoardingTime": "08:00",
                  "latestBoardingTime": "12:00",
                  "maxFareAmountVnd": 200000,
                  "vehicleType": "Demo coach",
                  "unsupportedCriteria": [],
                  "clarificationNote": null
                }
                """,
                "gemini-flash-lite-latest",
                "STOP",
                120L));
        SellableTrip realTrip = new SellableTrip(
                TRIP_1,
                "Tuyến A-B",
                STOP_A,
                "Demo Stop A",
                STOP_B,
                "Demo Stop B",
                Instant.parse("2026-11-20T02:00:00Z"),
                Instant.parse("2026-11-20T05:00:00Z"),
                "Demo coach",
                150_000L,
                Instant.parse("2026-11-20T01:30:00Z"));
        when(tripQueryPort.findSellableTrips(any(), eq(5))).thenReturn(List.of(realTrip));

        TripRecommendationOutcome outcome = service.recommend(
                "Tìm xe từ Demo Stop A đi Demo Stop B ngày 20/11/2026 dưới 200k",
                "session:test");

        assertThat(outcome).isInstanceOf(TripRecommendationOutcome.Success.class);
        var success = (TripRecommendationOutcome.Success) outcome;
        assertThat(success.reason()).isNull();
        assertThat(success.trips()).containsExactly(realTrip);
        assertThat(success.appliedCriteria().fromStopId()).isEqualTo(STOP_A);
        assertThat(success.appliedCriteria().toStopId()).isEqualTo(STOP_B);
    }

    @Test
    void returnsNoResultWithUcP04WhenNoRealTripMatches() {
        when(llmGateway.generateText(any(), any(), any())).thenReturn(new LlmGenerationResult(
                """
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"Demo Stop A","toStopName":"Demo Stop B","boardingDate":"2026-11-20","unsupportedCriteria":[]}
                """,
                "gemini-flash-lite-latest",
                "STOP",
                90L));
        when(tripQueryPort.findSellableTrips(any(), eq(5))).thenReturn(List.of());

        TripRecommendationOutcome outcome = service.recommend("Tìm xe từ Demo Stop A đi Demo Stop B hôm nay", "session:empty");

        assertThat(outcome).isInstanceOf(TripRecommendationOutcome.Success.class);
        var success = (TripRecommendationOutcome.Success) outcome;
        assertThat(success.reason()).isEqualTo(FallbackReason.NO_RESULT);
        assertThat(success.trips()).isEmpty();
        assertThat(success.suggestedUseCase()).isEqualTo("UC-P04");
    }

    @Test
    void rejectsPiiWithoutCallingGemini() {
        TripRecommendationOutcome outcome = service.recommend(
                "Tìm xe đi Đà Lạt ngày mai, liên hệ 0912345678",
                "session:pii");

        assertThat(outcome).isInstanceOf(TripRecommendationOutcome.Fallback.class);
        var fallback = (TripRecommendationOutcome.Fallback) outcome;
        assertThat(fallback.httpStatus()).isEqualTo(422);
        assertThat(fallback.code()).isEqualTo("AI_UNSAFE_INPUT");
        assertThat(fallback.reason()).isEqualTo(FallbackReason.UNSAFE_INPUT);
        verifyNoInteractions(llmGateway);
    }

    @Test
    void returns503TimeoutWhenProviderTimesOut() {
        when(llmGateway.generateText(any(), any(), any())).thenThrow(new AiProviderAccessException(
                AiAccessErrorCode.PROVIDER_TIMEOUT,
                "Timed out",
                null,
                "HTTP_TIMEOUT"));

        TripRecommendationOutcome outcome = service.recommend("Tìm xe từ Demo Stop A đi Demo Stop B hôm nay", "session:timeout");

        assertThat(outcome).isInstanceOf(TripRecommendationOutcome.Fallback.class);
        var fallback = (TripRecommendationOutcome.Fallback) outcome;
        assertThat(fallback.httpStatus()).isEqualTo(503);
        assertThat(fallback.code()).isEqualTo("AI_TIMEOUT");
        assertThat(fallback.reason()).isEqualTo(FallbackReason.TIMEOUT);
        assertThat(fallback.suggestedUseCase()).isEqualTo("UC-P04");
    }

    @Test
    void returns503UnavailableWhenTripEssentialDataIsIncomplete() {
        when(llmGateway.generateText(any(), any(), any())).thenReturn(new LlmGenerationResult(
                """
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"Demo Stop A","toStopName":"Demo Stop B","boardingDate":"2026-11-20","unsupportedCriteria":[]}
                """,
                "gemini-flash-lite-latest",
                "STOP",
                80L));
        when(tripQueryPort.findSellableTrips(any(), eq(5)))
                .thenThrow(new TripQueryException(TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE, "Missing fares"));

        TripRecommendationOutcome outcome = service.recommend("Tìm xe từ Demo Stop A đi Demo Stop B hôm nay", "session:incomplete");

        assertThat(outcome).isInstanceOf(TripRecommendationOutcome.Fallback.class);
        var fallback = (TripRecommendationOutcome.Fallback) outcome;
        assertThat(fallback.httpStatus()).isEqualTo(503);
        assertThat(fallback.code()).isEqualTo("AI_SERVICE_UNAVAILABLE");
        assertThat(fallback.reason()).isEqualTo(FallbackReason.SERVICE_UNAVAILABLE);
        assertThat(fallback.suggestedUseCase()).isEqualTo("UC-P04");
    }

    @Test
    void returns429WithRetryAfterWhenAppQuotaExceeded() {
        when(llmGateway.generateText(any(), any(), any())).thenReturn(new LlmGenerationResult(
                """
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"Demo Stop A","toStopName":"Demo Stop B","boardingDate":"2026-11-20","unsupportedCriteria":[]}
                """,
                "gemini-flash-lite-latest",
                "STOP",
                50L));
        when(tripQueryPort.findSellableTrips(any(), eq(5))).thenReturn(List.of());

        for (int i = 0; i < 5; i++) {
            assertThat(service.recommend("Tìm xe từ Demo Stop A đi Demo Stop B hôm nay", "session:burst"))
                    .isInstanceOf(TripRecommendationOutcome.Success.class);
        }

        TripRecommendationOutcome sixth = service.recommend("Tìm xe từ Demo Stop A đi Demo Stop B hôm nay", "session:burst");
        assertThat(sixth).isInstanceOf(TripRecommendationOutcome.Fallback.class);
        var fallback = (TripRecommendationOutcome.Fallback) sixth;
        assertThat(fallback.httpStatus()).isEqualTo(429);
        assertThat(fallback.code()).isEqualTo("AI_LIMIT_REACHED");
        assertThat(fallback.reason()).isEqualTo(FallbackReason.LIMIT_REACHED);
        assertThat(fallback.retryAfterSeconds()).isPositive();
    }

    @Test
    void returns503FallbackAndNeverDropsBudgetWhenGeminiReturnsMalformedMaxFare() {
        when(llmGateway.generateText(any(), any(), any())).thenReturn(new LlmGenerationResult(
                """
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"Demo Stop A","toStopName":"Demo Stop B","boardingDate":"2026-11-20","maxFareAmountVnd":"350k","unsupportedCriteria":[]}
                """,
                "gemini-flash-lite-latest",
                "STOP",
                70L));

        TripRecommendationOutcome outcome = service.recommend(
                "Tìm xe từ Demo Stop A đi Demo Stop B ngày 20/11/2026 dưới 350k",
                "session:bad-fare");

        assertThat(outcome).isInstanceOf(TripRecommendationOutcome.Fallback.class);
        var fallback = (TripRecommendationOutcome.Fallback) outcome;
        assertThat(fallback.httpStatus()).isEqualTo(503);
        assertThat(fallback.code()).isEqualTo("AI_SERVICE_UNAVAILABLE");
        verify(tripQueryPort, never()).findSellableTrips(any(), anyInt());
    }

    @Test
    void failsClosedAndNeverQueriesTripsWhenDraftMissingLanguageOrIntent() {
        when(llmGateway.generateText(any(), any(), any())).thenReturn(
                new LlmGenerationResult(
                        """
                        {"intent":"RECOMMEND_TRIP","fromStopName":"Demo Stop A","toStopName":"Demo Stop B","boardingDate":"2026-11-20"}
                        """,
                        "gemini-flash-lite-latest",
                        "STOP",
                        60L),
                new LlmGenerationResult(
                        """
                        {"language":"vi","fromStopName":"Demo Stop A","toStopName":"Demo Stop B","boardingDate":"2026-11-20"}
                        """,
                        "gemini-flash-lite-latest",
                        "STOP",
                        60L));

        TripRecommendationOutcome missingLang = service.recommend(
                "Tìm xe từ Demo Stop A đi Demo Stop B hôm nay", "session:missing-lang");
        assertThat(missingLang).isInstanceOf(TripRecommendationOutcome.Fallback.class);
        assertThat(((TripRecommendationOutcome.Fallback) missingLang).httpStatus()).isEqualTo(503);

        TripRecommendationOutcome missingIntent = service.recommend(
                "Tìm xe từ Demo Stop A đi Demo Stop B hôm nay", "session:missing-intent");
        assertThat(missingIntent).isInstanceOf(TripRecommendationOutcome.Fallback.class);
        assertThat(((TripRecommendationOutcome.Fallback) missingIntent).httpStatus()).isEqualTo(503);

        verify(tripQueryPort, never()).findSellableTrips(any(), anyInt());
    }

    @Test
    void returns503TimeoutWhenTripQueryExceedsTenSecondDeadline() {
        Clock slowTripQueryClock = Mockito.mock(Clock.class);
        // Calls: 1) now, 2) before catalog, 3) after catalog, 4) todayVietnam,
        //        5) after LLM, 6) before findSellableTrips, 7) after findSellableTrips (exceeds 10s).
        when(slowTripQueryClock.instant()).thenReturn(
                NOW,
                NOW.plusSeconds(1),
                NOW.plusSeconds(1),
                NOW.plusSeconds(1),
                NOW.plusSeconds(4),
                NOW.plusSeconds(4),
                NOW.plusSeconds(11));

        TripRecommendationService timedService = new TripRecommendationService(
                new AiRequestLimiter(quotaRepository, 5, 200),
                new InputSanitizer(),
                llmGateway,
                new TripRecommendationPromptBuilder(),
                new TripCriteriaDraftParser(new ObjectMapper()),
                new TripCriteriaValidator(),
                tripQueryPort,
                Duration.ofSeconds(10),
                slowTripQueryClock);

        when(llmGateway.generateText(any(), any(), any())).thenReturn(new LlmGenerationResult(
                """
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"Demo Stop A","toStopName":"Demo Stop B","boardingDate":"2026-11-20","unsupportedCriteria":[]}
                """,
                "gemini-flash-lite-latest",
                "STOP",
                2000L));
        SellableTrip realTrip = new SellableTrip(
                TRIP_1,
                "Tuyến A-B",
                STOP_A,
                "Demo Stop A",
                STOP_B,
                "Demo Stop B",
                Instant.parse("2026-11-20T02:00:00Z"),
                Instant.parse("2026-11-20T05:00:00Z"),
                "Demo coach",
                150_000L,
                Instant.parse("2026-11-20T01:30:00Z"));
        when(tripQueryPort.findSellableTrips(any(), eq(5))).thenReturn(List.of(realTrip));

        TripRecommendationOutcome outcome = timedService.recommend(
                "Tìm xe từ Demo Stop A đi Demo Stop B hôm nay", "session:slow-trip-query");

        assertThat(outcome).isInstanceOf(TripRecommendationOutcome.Fallback.class);
        var fallback = (TripRecommendationOutcome.Fallback) outcome;
        assertThat(fallback.httpStatus()).isEqualTo(503);
        assertThat(fallback.code()).isEqualTo("AI_TIMEOUT");
        assertThat(fallback.reason()).isEqualTo(FallbackReason.TIMEOUT);
        assertThat(fallback.suggestedUseCase()).isEqualTo("UC-P04");
    }

    @Test
    void enforcesRemainingDeadlineWithoutWaitingForBlockingTripQuery() throws Exception {
        TripRecommendationService realBudgetService = new TripRecommendationService(
                new AiRequestLimiter(quotaRepository, 5, 200),
                new InputSanitizer(),
                llmGateway,
                new TripRecommendationPromptBuilder(),
                new TripCriteriaDraftParser(new ObjectMapper()),
                new TripCriteriaValidator(),
                tripQueryPort,
                Duration.ofMillis(600),
                Clock.systemUTC());

        String futureDate = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(1).toString();
        when(llmGateway.generateText(any(), any(), any())).thenReturn(new LlmGenerationResult(
                """
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"Demo Stop A","toStopName":"Demo Stop B","boardingDate":"%s","unsupportedCriteria":[]}
                """.formatted(futureDate),
                "gemini-flash-lite-latest",
                "STOP",
                10L));

        CountDownLatch queryStarted = new CountDownLatch(1);
        CountDownLatch workerInterrupted = new CountDownLatch(1);
        CountDownLatch releaseQuery = new CountDownLatch(1);
        when(tripQueryPort.findSellableTrips(any(), eq(5))).thenAnswer(invocation -> {
            queryStarted.countDown();
            try {
                releaseQuery.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                workerInterrupted.countDown();
                Thread.currentThread().interrupt();
            }
            return List.of();
        });

        long startNanos = System.nanoTime();
        TripRecommendationOutcome outcome = realBudgetService.recommend(
                "Tìm xe từ Demo Stop A đi Demo Stop B ngày mai", "session:blocking-query");
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
        boolean interrupted = workerInterrupted.await(1, TimeUnit.SECONDS);
        releaseQuery.countDown();

        assertThat(outcome).isInstanceOf(TripRecommendationOutcome.Fallback.class);
        var fallback = (TripRecommendationOutcome.Fallback) outcome;
        assertThat(fallback.httpStatus()).isEqualTo(503);
        assertThat(fallback.code()).isEqualTo("AI_TIMEOUT");
        assertThat(fallback.reason()).isEqualTo(FallbackReason.TIMEOUT);
        assertThat(fallback.suggestedUseCase()).isEqualTo("UC-P04");
        assertThat(elapsedMillis).isLessThan(2_500L);
        assertThat(queryStarted.getCount()).isZero();
        assertThat(interrupted).isTrue();
    }

    @Test
    void returns503TimeoutWhenTripQueryThrowsExceptionAfterDeadlineExceeded() {
        Clock expiredOnErrorClock = Mockito.mock(Clock.class);
        // Calls: 1) now, 2) before catalog, 3) after catalog, 4) todayVietnam,
        //        5) after LLM, 6) before findSellableTrips, 7) on exception (past 10s deadline).
        when(expiredOnErrorClock.instant()).thenReturn(
                NOW,
                NOW.plusSeconds(1),
                NOW.plusSeconds(1),
                NOW.plusSeconds(1),
                NOW.plusSeconds(5),
                NOW.plusSeconds(5),
                NOW.plusSeconds(11));

        TripRecommendationService timedService = new TripRecommendationService(
                new AiRequestLimiter(quotaRepository, 5, 200),
                new InputSanitizer(),
                llmGateway,
                new TripRecommendationPromptBuilder(),
                new TripCriteriaDraftParser(new ObjectMapper()),
                new TripCriteriaValidator(),
                tripQueryPort,
                Duration.ofSeconds(10),
                expiredOnErrorClock);

        when(llmGateway.generateText(any(), any(), any())).thenReturn(new LlmGenerationResult(
                """
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"Demo Stop A","toStopName":"Demo Stop B","boardingDate":"2026-11-20","unsupportedCriteria":[]}
                """,
                "gemini-flash-lite-latest",
                "STOP",
                2000L));
        when(tripQueryPort.findSellableTrips(any(), eq(5)))
                .thenThrow(new TripQueryException(TripQueryErrorCode.TRIP_DATA_UNAVAILABLE, "DB read error after timeout"));

        TripRecommendationOutcome outcome = timedService.recommend(
                "Tìm xe từ Demo Stop A đi Demo Stop B hôm nay", "session:error-after-deadline");

        assertThat(outcome).isInstanceOf(TripRecommendationOutcome.Fallback.class);
        var fallback = (TripRecommendationOutcome.Fallback) outcome;
        assertThat(fallback.httpStatus()).isEqualTo(503);
        assertThat(fallback.code()).isEqualTo("AI_TIMEOUT");
        assertThat(fallback.reason()).isEqualTo(FallbackReason.TIMEOUT);
        assertThat(fallback.suggestedUseCase()).isEqualTo("UC-P04");
    }

    @Test
    void failsClosedAndNeverQueriesTripsWhenOptionalFiltersOrUnsupportedCriteriaMalformed() {
        when(llmGateway.generateText(any(), any(), any())).thenReturn(
                new LlmGenerationResult(
                        """
                        {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"Demo Stop A","toStopName":"Demo Stop B","boardingDate":"2026-11-20","earliestBoardingTime":8}
                        """,
                        "gemini-flash-lite-latest",
                        "STOP",
                        50L),
                new LlmGenerationResult(
                        """
                        {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"Demo Stop A","toStopName":"Demo Stop B","boardingDate":"2026-11-20","vehicleType":[]}
                        """,
                        "gemini-flash-lite-latest",
                        "STOP",
                        50L),
                new LlmGenerationResult(
                        """
                        {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"Demo Stop A","toStopName":"Demo Stop B","boardingDate":"2026-11-20","unsupportedCriteria":"wifi"}
                        """,
                        "gemini-flash-lite-latest",
                        "STOP",
                        50L));

        for (int i = 0; i < 3; i++) {
            TripRecommendationOutcome outcome = service.recommend(
                    "Tìm xe từ Demo Stop A đi Demo Stop B hôm nay", "session:malformed-" + i);
            assertThat(outcome).isInstanceOf(TripRecommendationOutcome.Fallback.class);
            var fallback = (TripRecommendationOutcome.Fallback) outcome;
            assertThat(fallback.httpStatus()).isEqualTo(503);
            assertThat(fallback.code()).isEqualTo("AI_SERVICE_UNAVAILABLE");
        }

        verify(tripQueryPort, never()).findSellableTrips(any(), anyInt());
    }

    @Test
    void sanitizesAndPassesMultiTurnHistoryToLlmGateway() {
        List<ConversationTurn> rawHistory = List.of(
                new ConversationTurn(ConversationTurn.Role.USER, "Mình muốn đi Demo Stop A tới Demo Stop B"),
                new ConversationTurn(ConversationTurn.Role.USER, "Liên hệ test@example.com nhé"),
                new ConversationTurn(ConversationTurn.Role.USER, "Booking BK-EXAMPLE-123"),
                new ConversationTurn(ConversationTurn.Role.MODEL, "Mã đặt chỗ: private"),
                new ConversationTurn(ConversationTurn.Role.MODEL, "Bạn muốn đi ngày nào?"));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ConversationTurn>> historyCaptor = ArgumentCaptor.forClass(List.class);
        when(llmGateway.generateText(any(), historyCaptor.capture(), any(), any())).thenReturn(
                new LlmGenerationResult(
                        """
                        {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"Demo Stop A","toStopName":"Demo Stop B","boardingDate":"2026-11-20","unsupportedCriteria":[]}
                        """,
                        "gemini-flash-lite-latest",
                        "STOP",
                        50L));
        when(tripQueryPort.findSellableTrips(any(), eq(5))).thenReturn(List.of());

        TripRecommendationOutcome outcome = service.recommend(
                "thời gian đi là ngày mai",
                rawHistory,
                "session:multi-turn-p11");

        assertThat(outcome).isInstanceOf(TripRecommendationOutcome.Success.class);
        assertThat(historyCaptor.getValue())
                .hasSize(2)
                .extracting(ConversationTurn::text)
                .containsExactly("Mình muốn đi Demo Stop A tới Demo Stop B", "Bạn muốn đi ngày nào?");
    }
}
