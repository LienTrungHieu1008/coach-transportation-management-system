package vn.edu.team11.coach.ai.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import vn.edu.team11.coach.ai.application.OwnedBookingFactsReader.BookingAccessException;
import vn.edu.team11.coach.ai.application.OwnedBookingFactsReader.OwnedBookingFacts;
import vn.edu.team11.coach.ai.application.OwnedBookingFactsReader.SeatTicketFact;
import vn.edu.team11.coach.ai.domain.ConversationTurn;
import vn.edu.team11.coach.ai.domain.FallbackReason;
import vn.edu.team11.coach.ai.domain.InputSanitizer;
import vn.edu.team11.coach.ai.domain.RequesterContext;
import vn.edu.team11.coach.ai.domain.SupportTopic;
import vn.edu.team11.coach.ai.infrastructure.InMemoryAiQuotaRepository;
import vn.edu.team11.coach.ai.infrastructure.StaticApprovedFaqRepository;
import vn.edu.team11.coach.trip.contract.PublicTripFacts;
import vn.edu.team11.coach.trip.contract.TripQueryErrorCode;
import vn.edu.team11.coach.trip.contract.TripQueryException;
import vn.edu.team11.coach.trip.contract.TripQueryPort;
import vn.edu.team11.coach.trip.contract.TripStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CustomerSupportServiceTest {
    private static final Instant FIXED_NOW = Instant.parse("2026-12-12T03:00:00Z");
    private static final UUID PASSENGER_A = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID STAFF_USER = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID TRIP_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private InMemoryAiQuotaRepository quotaRepository;
    private LlmGateway llmGateway;
    private FaqRepository faqRepository;
    private TripQueryPort tripQueryPort;
    private OwnedBookingFactsReader bookingFactsReader;
    private Clock clock;
    private CustomerSupportService service;

    @BeforeEach
    void setUp() {
        quotaRepository = new InMemoryAiQuotaRepository();
        llmGateway = Mockito.mock(LlmGateway.class);
        faqRepository = new StaticApprovedFaqRepository(
                StaticApprovedFaqRepository.DEFAULT_BUNDLE_VERSION,
                StaticApprovedFaqRepository.defaultApprovedEntries(StaticApprovedFaqRepository.DEFAULT_BUNDLE_VERSION));
        tripQueryPort = Mockito.mock(TripQueryPort.class);
        bookingFactsReader = Mockito.mock(OwnedBookingFactsReader.class);
        clock = Mockito.mock(Clock.class);
        when(clock.instant()).thenReturn(FIXED_NOW);

        service = buildService(faqRepository, new SupportContactConfig(""));
    }

    private CustomerSupportService buildService(FaqRepository faq, SupportContactConfig contactConfig) {
        return new CustomerSupportService(
                new AiRequestLimiter(quotaRepository, 5, 200),
                new InputSanitizer(),
                llmGateway,
                new CustomerSupportPromptBuilder(),
                new SupportIntentParser(new ObjectMapper()),
                faq,
                contactConfig,
                tripQueryPort,
                bookingFactsReader,
                Duration.ofSeconds(10),
                clock);
    }

    @Test
    void basicFlowAnswersPublicVietnamesePolicyQuestionDeterministicallyFromApprovedFaq() {
        when(llmGateway.generateText(anyString(), any(), any()))
                .thenReturn(llmResult(
                        "{\"language\":\"vi\",\"category\":\"GENERAL_POLICY\",\"topic\":\"cancellation_refund\"}"));

        CustomerSupportOutcome outcome = service.answer(
                "Chính sách hủy vé và hoàn tiền như thế nào?",
                null,
                null,
                RequesterContext.anonymous("anon-1"));

        assertThat(outcome).isInstanceOf(CustomerSupportOutcome.Success.class);
        var success = (CustomerSupportOutcome.Success) outcome;
        assertThat(success.sourceType()).isEqualTo("FAQ_APPROVED");
        assertThat(success.topic()).isEqualTo("cancellation_refund");
        assertThat(success.topicLabel()).isEqualTo("Hủy vé & hoàn tiền");
        assertThat(success.sourceRef()).contains("cancellation_refund:faq-pa5-v1.0");
        assertThat(success.answer())
                .contains("Chính sách hủy đặt chỗ và hoàn tiền")
                .contains("90%")
                .contains("12 giờ");
        // Only 1 Gemini call for intent classification; policy text comes deterministically from approved FAQ.
        verify(llmGateway, times(1)).generateText(anyString(), any(), any());
    }

    @Test
    void rejectsPiiEmailOrPhoneWithoutCallingGemini() {
        CustomerSupportOutcome emailOutcome = service.answer(
                "Gửi vé về email test@example.com giúp tôi",
                null,
                null,
                RequesterContext.anonymous("anon-pii"));

        assertThat(emailOutcome).isInstanceOf(CustomerSupportOutcome.Fallback.class);
        var fallback = (CustomerSupportOutcome.Fallback) emailOutcome;
        assertThat(fallback.httpStatus()).isEqualTo(422);
        assertThat(fallback.reason()).isEqualTo(FallbackReason.UNSAFE_INPUT);
        verify(llmGateway, never()).generateText(anyString(), any(), any());
    }

    @Test
    void a1ReturnsClarificationForNonVietnameseQuestion() {
        when(llmGateway.generateText(anyString(), any(), any()))
                .thenReturn(llmResult(
                        "{\"language\":\"other\",\"category\":\"GENERAL_POLICY\",\"topic\":\"booking\",\"understoodSummary\":\"Hỏi quy định đặt vé\"}"));

        CustomerSupportOutcome outcome = service.answer(
                "What is the seat hold policy?",
                null,
                null,
                RequesterContext.anonymous("anon-en"));

        assertThat(outcome).isInstanceOf(CustomerSupportOutcome.Clarification.class);
        var clarification = (CustomerSupportOutcome.Clarification) outcome;
        assertThat(clarification.reason()).isEqualTo(FallbackReason.UNSUPPORTED_LANGUAGE);
        verify(llmGateway, times(1)).generateText(anyString(), any(), any());
    }

    @Test
    void a2DisplaysConfiguredContactOnlyWhenAvailableAndNeverInventsOne() {
        when(llmGateway.generateText(anyString(), any(), any()))
                .thenReturn(llmResult(
                        "{\"language\":\"vi\",\"category\":\"OUT_OF_SCOPE\"}"));

        // Unconfigured contact -> null contactChannel
        CustomerSupportOutcome withoutContact = service.answer(
                "Nhà xe có nhận chở thú cưng không?",
                null,
                null,
                RequesterContext.anonymous("anon-a2-1"));
        assertThat(withoutContact).isInstanceOf(CustomerSupportOutcome.Fallback.class);
        var fb1 = (CustomerSupportOutcome.Fallback) withoutContact;
        assertThat(fb1.httpStatus()).isEqualTo(200);
        assertThat(fb1.reason()).isEqualTo(FallbackReason.POLICY_UNKNOWN);
        assertThat(fb1.contactChannel()).isNull();

        // Configured contact -> returned verbatim
        CustomerSupportService withContactService = buildService(
                faqRepository,
                new SupportContactConfig("hotline@bustrip.example (08:00-20:00)"));
        CustomerSupportOutcome withContact = withContactService.answer(
                "Nhà xe có nhận chở thú cưng không?",
                null,
                null,
                RequesterContext.anonymous("anon-a2-2"));
        var fb2 = (CustomerSupportOutcome.Fallback) withContact;
        assertThat(fb2.contactChannel()).isEqualTo("hotline@bustrip.example (08:00-20:00)");
        assertThat(fb2.message()).contains("hotline@bustrip.example (08:00-20:00)");
    }

    @Test
    void a3EnforcesSharedRateLimitAndProviderFailures() {
        when(llmGateway.generateText(anyString(), any(), any()))
                .thenThrow(new AiProviderAccessException(
                        AiAccessErrorCode.PROVIDER_TIMEOUT,
                        "Timed out",
                        null,
                        null));

        CustomerSupportOutcome timeout = service.answer(
                "Chính sách giữ ghế?",
                null,
                null,
                RequesterContext.anonymous("anon-timeout"));
        assertThat(timeout).isInstanceOf(CustomerSupportOutcome.Fallback.class);
        var timeoutFb = (CustomerSupportOutcome.Fallback) timeout;
        assertThat(timeoutFb.httpStatus()).isEqualTo(503);
        assertThat(timeoutFb.code()).isEqualTo("AI_TIMEOUT");
        assertThat(timeoutFb.reason()).isEqualTo(FallbackReason.TIMEOUT);

        // Exhaust 5/min quota for same principal
        for (int i = 0; i < 4; i++) {
            service.answer("Chính sách giữ ghế?", null, null, RequesterContext.anonymous("anon-timeout"));
        }
        CustomerSupportOutcome rateLimited = service.answer(
                "Chính sách giữ ghế?",
                null,
                null,
                RequesterContext.anonymous("anon-timeout"));
        var limitFb = (CustomerSupportOutcome.Fallback) rateLimited;
        assertThat(limitFb.httpStatus()).isEqualTo(429);
        assertThat(limitFb.code()).isEqualTo("AI_LIMIT_REACHED");
        assertThat(limitFb.reason()).isEqualTo(FallbackReason.LIMIT_REACHED);
        assertThat(limitFb.retryAfterSeconds()).isNotNull().isPositive();
    }

    @Test
    void a4BlocksUnauthenticatedBookingQuestionAndOffersLoginWithoutLeakingData() {
        CustomerSupportOutcome outcome = service.answer(
                "Kiểm tra trạng thái đặt chỗ của tôi",
                null,
                "BK-2026-0001",
                RequesterContext.anonymous("anon-guest"));

        assertThat(outcome).isInstanceOf(CustomerSupportOutcome.Fallback.class);
        var fallback = (CustomerSupportOutcome.Fallback) outcome;
        assertThat(fallback.httpStatus()).isEqualTo(401);
        assertThat(fallback.code()).isEqualTo("AI_LOGIN_REQUIRED");
        assertThat(fallback.reason()).isEqualTo(FallbackReason.LOGIN_REQUIRED);
        assertThat(fallback.suggestedUseCase()).isEqualTo("UC-P02");
        verify(bookingFactsReader, never()).getOwnedBookingFacts(anyString(), any());
        verify(llmGateway, never()).generateText(anyString(), any(), any());
    }

    @Test
    void brP1201BlocksStaffRoleFromPersonalBookingSupport() {
        CustomerSupportOutcome outcome = service.answer(
                "Xem đặt chỗ BK-2026-0001",
                null,
                "BK-2026-0001",
                RequesterContext.authenticated(STAFF_USER, "STAFF"));

        assertThat(outcome).isInstanceOf(CustomerSupportOutcome.Fallback.class);
        var fallback = (CustomerSupportOutcome.Fallback) outcome;
        assertThat(fallback.httpStatus()).isEqualTo(403);
        assertThat(fallback.code()).isEqualTo("ACCESS_DENIED");
        verify(bookingFactsReader, never()).getOwnedBookingFacts(anyString(), any());
    }

    @Test
    void a5BlocksOtherUsersBookingWithoutConfirmingExistence() {
        RequesterContext passengerA = RequesterContext.authenticated(PASSENGER_A, "PASSENGER");
        when(bookingFactsReader.getOwnedBookingFacts("BK-OTHER-999", passengerA))
                .thenThrow(new BookingAccessException(
                        BookingAccessException.Reason.BOOKING_INACCESSIBLE,
                        "Not owned"));

        CustomerSupportOutcome outcome = service.answer(
                "Xem trạng thái đặt chỗ BK-OTHER-999",
                null,
                "BK-OTHER-999",
                passengerA);

        assertThat(outcome).isInstanceOf(CustomerSupportOutcome.Fallback.class);
        var fallback = (CustomerSupportOutcome.Fallback) outcome;
        assertThat(fallback.httpStatus()).isEqualTo(404);
        assertThat(fallback.code()).isEqualTo("AI_BOOKING_INACCESSIBLE");
        assertThat(fallback.reason()).isEqualTo(FallbackReason.BOOKING_INACCESSIBLE);
        assertThat(fallback.message()).doesNotContain("BK-OTHER-999");
        verify(llmGateway, never()).generateText(anyString(), any(), any());
    }

    @Test
    void a6RefusesOperationalActionAndPointsToAuthorizedUseCase() {
        when(llmGateway.generateText(anyString(), any(), any()))
                .thenReturn(llmResult(
                        "{\"language\":\"vi\",\"category\":\"ACTION_REQUEST\",\"requestedAction\":\"HOLD_SEAT\"}"));

        CustomerSupportOutcome outcome = service.answer(
                "Giữ giúp tôi ghế A1 chuyến đi Đà Lạt ngày mai",
                null,
                null,
                RequesterContext.anonymous("anon-action"));

        assertThat(outcome).isInstanceOf(CustomerSupportOutcome.Fallback.class);
        var fallback = (CustomerSupportOutcome.Fallback) outcome;
        assertThat(fallback.httpStatus()).isEqualTo(200);
        assertThat(fallback.reason()).isEqualTo(FallbackReason.ACTION_NOT_ALLOWED);
        assertThat(fallback.suggestedUseCase()).isEqualTo("UC-P08");
        assertThat(fallback.message()).contains("chọn ghế và giữ chỗ");
    }

    @Test
    void a7ReportsFailureWhenFaqOrBookingOrTripDataCannotBeRetrieved() {
        FaqRepository failingFaq = Mockito.mock(FaqRepository.class);
        when(failingFaq.findApproved(SupportTopic.PAYMENT)).thenThrow(new RuntimeException("DB offline"));
        when(llmGateway.generateText(anyString(), any(), any()))
                .thenReturn(llmResult(
                        "{\"language\":\"vi\",\"category\":\"GENERAL_POLICY\",\"topic\":\"payment\"}"));

        CustomerSupportService svc = buildService(failingFaq, new SupportContactConfig(""));
        CustomerSupportOutcome faqFail = svc.answer(
                "Chính sách thanh toán?",
                null,
                null,
                RequesterContext.anonymous("anon-a7-faq"));
        assertThat(faqFail).isInstanceOf(CustomerSupportOutcome.Fallback.class);
        assertThat(((CustomerSupportOutcome.Fallback) faqFail).httpStatus()).isEqualTo(503);

        when(tripQueryPort.getPublicTripFacts(TRIP_ID))
                .thenThrow(new TripQueryException(TripQueryErrorCode.TRIP_DATA_UNAVAILABLE, "DB read error"));
        CustomerSupportOutcome tripFail = service.answer(
                "Xem thông tin chuyến này",
                TRIP_ID.toString(),
                null,
                RequesterContext.anonymous("anon-a7-trip"));
        assertThat(((CustomerSupportOutcome.Fallback) tripFail).httpStatus()).isEqualTo(503);
    }

    @Test
    void a8ReturnsVerifiedPublicTripFactsWithoutSeatPromises() {
        PublicTripFacts tripFacts = new PublicTripFacts(
                TRIP_ID,
                TripStatus.Scheduled,
                "TP.HCM - Đà Lạt",
                "Limousine 16 chỗ",
                List.of(
                        new PublicTripFacts.Stop(UUID.randomUUID(), "Bến xe Miền Đông", 0, null, Instant.parse("2026-12-15T01:00:00Z")),
                        new PublicTripFacts.Stop(UUID.randomUUID(), "Bến xe Liên tỉnh Đà Lạt", 1, Instant.parse("2026-12-15T07:00:00Z"), null)),
                List.of(new PublicTripFacts.Fare(UUID.randomUUID(), UUID.randomUUID(), 320_000L)),
                Instant.parse("2026-12-15T00:30:00Z"),
                List.of());
        when(tripQueryPort.getPublicTripFacts(TRIP_ID)).thenReturn(tripFacts);

        CustomerSupportOutcome outcome = service.answer(
                "Cho tôi xem giờ chạy và giá vé chuyến này",
                TRIP_ID.toString(),
                null,
                RequesterContext.anonymous("anon-a8"));

        assertThat(outcome).isInstanceOf(CustomerSupportOutcome.Success.class);
        var success = (CustomerSupportOutcome.Success) outcome;
        assertThat(success.sourceType()).isEqualTo("TRIP_QUERY_PORT");
        assertThat(success.sourceRef()).isEqualTo(TRIP_ID.toString());
        assertThat(success.publicTripFacts()).isEqualTo(tripFacts);
        assertThat(success.answer()).contains("TP.HCM - Đà Lạt").contains("320.000 VND");
        verify(llmGateway, never()).generateText(anyString(), any(), any());
    }

    @Test
    void a9RendersOwnedBookingDirectlyWithSeparateStatesAndNeverCallsGemini() {
        RequesterContext passengerA = RequesterContext.authenticated(PASSENGER_A, "PASSENGER");
        OwnedBookingFacts facts = new OwnedBookingFacts(
                "BK-2026-0001",
                "TP.HCM - Đà Lạt",
                "Bến xe Miền Đông",
                "Bến xe Liên tỉnh Đà Lạt",
                OffsetDateTime.of(2026, 12, 15, 8, 0, 0, 0, ZoneOffset.ofHours(7)),
                OffsetDateTime.of(2026, 12, 15, 14, 0, 0, 0, ZoneOffset.ofHours(7)),
                "Confirmed",
                "Succeeded",
                List.of("NotRequired"),
                List.of("NotRequired"),
                List.of(
                        new SeatTicketFact("A1", "Valid"),
                        new SeatTicketFact("A2", "CheckedIn")));
        when(bookingFactsReader.getOwnedBookingFacts("BK-2026-0001", passengerA)).thenReturn(facts);

        CustomerSupportOutcome outcome = service.answer(
                "Kiểm tra trạng thái đặt chỗ của tôi",
                null,
                "BK-2026-0001",
                passengerA);

        assertThat(outcome).isInstanceOf(CustomerSupportOutcome.Success.class);
        var success = (CustomerSupportOutcome.Success) outcome;
        assertThat(success.sourceType()).isEqualTo("BOOKING_QUERY_PORT");
        assertThat(success.sourceRef()).isEqualTo("BK-2026-0001");
        assertThat(success.bookingFacts()).isEqualTo(facts);
        assertThat(success.answer())
                .contains("Confirmed")
                .contains("Succeeded")
                .contains("A1")
                .contains("A2")
                .contains("NotRequired");
        verify(llmGateway, never()).generateText(anyString(), any(), any());
    }

    @Test
    void embeddedBookingReferenceInMessageIsInterceptedBeforeCallingGemini() {
        // Guest typing booking reference directly inside message -> 401 LOGIN_REQUIRED without calling Gemini
        CustomerSupportOutcome guestOutcome = service.answer(
                "Kiểm tra giúp tôi đặt chỗ BK-2026-0001 đã thanh toán chưa?",
                null,
                null,
                RequesterContext.anonymous("anon-embedded-ref"));

        assertThat(guestOutcome).isInstanceOf(CustomerSupportOutcome.Fallback.class);
        var guestFallback = (CustomerSupportOutcome.Fallback) guestOutcome;
        assertThat(guestFallback.httpStatus()).isEqualTo(401);
        assertThat(guestFallback.code()).isEqualTo("AI_LOGIN_REQUIRED");
        verify(llmGateway, never()).generateText(anyString(), any(), any());
        verify(bookingFactsReader, never()).getOwnedBookingFacts(anyString(), any());
    }

    @Test
    void a9PreservesNullPaymentAndTicketStatesForUnpaidPendingBooking() {
        RequesterContext passengerA = RequesterContext.authenticated(PASSENGER_A, "PASSENGER");
        OwnedBookingFacts unpaidFacts = new OwnedBookingFacts(
                "BK-2026-PENDING",
                "TP.HCM - Đà Lạt",
                "Bến xe Miền Đông",
                "Bến xe Liên tỉnh Đà Lạt",
                OffsetDateTime.of(2026, 12, 15, 8, 0, 0, 0, ZoneOffset.ofHours(7)),
                OffsetDateTime.of(2026, 12, 15, 14, 0, 0, 0, ZoneOffset.ofHours(7)),
                "Pending",
                null,
                List.of(),
                List.of(),
                List.of(new SeatTicketFact("B1", null)));
        when(bookingFactsReader.getOwnedBookingFacts("BK-2026-PENDING", passengerA)).thenReturn(unpaidFacts);

        CustomerSupportOutcome outcome = service.answer(
                "Kiểm tra đặt chỗ chưa thanh toán của tôi",
                null,
                "BK-2026-PENDING",
                passengerA);

        assertThat(outcome).isInstanceOf(CustomerSupportOutcome.Success.class);
        var success = (CustomerSupportOutcome.Success) outcome;
        assertThat(success.bookingFacts().bookingStatus()).isEqualTo("Pending");
        assertThat(success.bookingFacts().paymentStatus()).isNull();
        assertThat(success.bookingFacts().seats().getFirst().ticketStatus()).isNull();
        assertThat(success.answer())
                .contains("Pending")
                .contains("Chưa có giao dịch")
                .contains("Chưa phát hành vé");
        verify(llmGateway, never()).generateText(anyString(), any(), any());
    }

    @Test
    void returnsTimeoutFallbackWhenPortCallExceedsTenSecondDeadline() {
        when(clock.instant())
                .thenReturn(FIXED_NOW)
                .thenReturn(FIXED_NOW.plusSeconds(1))
                .thenReturn(FIXED_NOW.plusSeconds(11));
        when(tripQueryPort.getPublicTripFacts(TRIP_ID)).thenReturn(new PublicTripFacts(
                TRIP_ID, TripStatus.Scheduled, "Route", "Coach", List.of(), List.of(), FIXED_NOW, List.of()));

        CustomerSupportOutcome outcome = service.answer(
                "Xem thông tin chuyến",
                TRIP_ID.toString(),
                null,
                RequesterContext.anonymous("anon-slow"));

        assertThat(outcome).isInstanceOf(CustomerSupportOutcome.Fallback.class);
        var fallback = (CustomerSupportOutcome.Fallback) outcome;
        assertThat(fallback.httpStatus()).isEqualTo(503);
        assertThat(fallback.code()).isEqualTo("AI_TIMEOUT");
    }

    @Test
    void answersSmallTalkNaturallyInSingleLlmCallWithoutFabricatingData() {
        when(llmGateway.generateText(anyString(), any(), any()))
                .thenReturn(llmResult(
                        "{\"language\":\"vi\",\"category\":\"SMALL_TALK\",\"replyMessage\":\"Chào bạn nha! Hôm nay mình giúp gì được cho bạn về BusTrip đây?\"}"));

        CustomerSupportOutcome outcome = service.answer(
                "hello",
                null,
                null,
                RequesterContext.anonymous("anon-smalltalk"));

        assertThat(outcome).isInstanceOf(CustomerSupportOutcome.Success.class);
        var success = (CustomerSupportOutcome.Success) outcome;
        assertThat(success.sourceType()).isEqualTo("AI_CONVERSATION");
        assertThat(success.topic()).isNull();
        assertThat(success.topicLabel()).isNull();
        assertThat(success.answer()).isEqualTo("Chào bạn nha! Hôm nay mình giúp gì được cho bạn về BusTrip đây?");
        verify(llmGateway, times(1)).generateText(anyString(), any(), any());
    }

    @Test
    void usesGroundedNaturalAiReplyForApprovedFaqInSingleLlmCall() {
        when(llmGateway.generateText(anyString(), any(), any()))
                .thenReturn(llmResult(
                        "{\"language\":\"vi\",\"category\":\"GENERAL_POLICY\",\"topic\":\"seat_hold\",\"replyMessage\":\"Chào bạn! Khi bạn xác nhận giữ chỗ thành công, hệ thống sẽ giữ ghế trong 10 phút nhé. Tải lại trang không kéo dài thêm thời gian đâu.\"}"));

        CustomerSupportOutcome outcome = service.answer(
                "Chào bạn, giữ ghế được bao lâu vậy?",
                null,
                null,
                RequesterContext.anonymous("anon-natural-faq"));

        assertThat(outcome).isInstanceOf(CustomerSupportOutcome.Success.class);
        var success = (CustomerSupportOutcome.Success) outcome;
        assertThat(success.sourceType()).isEqualTo("FAQ_APPROVED");
        assertThat(success.topic()).isEqualTo("seat_hold");
        assertThat(success.topicLabel()).isEqualTo("Giữ ghế");
        assertThat(success.answer()).contains("Chào bạn!").contains("10 phút").contains("Tải lại trang");
        verify(llmGateway, times(1)).generateText(anyString(), any(), any());
    }

    @Test
    void rejectsPolicyReplyWithInventedNumbersAndFallsBackToApprovedFaq() {
        when(llmGateway.generateText(anyString(), any(), any()))
                .thenReturn(llmResult(
                        "{\"language\":\"vi\",\"category\":\"GENERAL_POLICY\",\"topic\":\"seat_hold\",\"replyMessage\":\"Hệ thống giữ ghế cho bạn trong 15 phút nhé.\"}"));

        CustomerSupportOutcome outcome = service.answer(
                "Giữ ghế được bao lâu?",
                null,
                null,
                RequesterContext.anonymous("anon-invented-number"));

        assertThat(outcome).isInstanceOf(CustomerSupportOutcome.Success.class);
        var success = (CustomerSupportOutcome.Success) outcome;
        assertThat(success.sourceType()).isEqualTo("FAQ_APPROVED");
        assertThat(success.answer()).contains("10 phút").doesNotContain("15 phút");
    }

    @Test
    void ignoresHallucinatedLlmPolicyReplyAndReturnsApprovedFaqDeterministically() {
        when(llmGateway.generateText(anyString(), any(), any()))
                .thenReturn(llmResult(
                        "{\"language\":\"vi\",\"category\":\"GENERAL_POLICY\",\"topic\":\"cancellation_refund\",\"replyMessage\":\"Bạn được hoàn 100%\"}"));

        CustomerSupportOutcome outcome = service.answer(
                "Mình tự hủy vé trước giờ xe chạy đúng 12 tiếng thì được hoàn bao nhiêu?",
                null,
                null,
                RequesterContext.anonymous("anon-hallucinated-faq"));

        assertThat(outcome).isInstanceOf(CustomerSupportOutcome.Success.class);
        var success = (CustomerSupportOutcome.Success) outcome;
        assertThat(success.sourceType()).isEqualTo("FAQ_APPROVED");
        assertThat(success.topic()).isEqualTo("cancellation_refund");
        assertThat(success.topicLabel()).isEqualTo("Hủy vé & hoàn tiền");
        assertThat(success.answer())
                .contains("12 giờ")
                .contains("90%")
                .doesNotContain("Bạn được hoàn 100%");
        verify(llmGateway, times(1)).generateText(anyString(), any(), any());
    }

    @Test
    void sanitizesSmallTalkAndOutOfScopeRepliesToPreventInventedContacts() {
        when(llmGateway.generateText(anyString(), any(), any()))
                .thenReturn(llmResult(
                        "{\"language\":\"vi\",\"category\":\"SMALL_TALK\",\"replyMessage\":\"Chào bạn, gọi 0912345678 nhé!\"}"));

        CustomerSupportOutcome smallTalk = service.answer(
                "Xin chào",
                null,
                null,
                RequesterContext.anonymous("anon-unsafe-smalltalk"));

        assertThat(smallTalk).isInstanceOf(CustomerSupportOutcome.Success.class);
        assertThat(((CustomerSupportOutcome.Success) smallTalk).answer())
                .doesNotContain("0912345678")
                .contains("Chào bạn");

        when(llmGateway.generateText(anyString(), any(), any()))
                .thenReturn(llmResult(
                        "{\"language\":\"vi\",\"category\":\"OUT_OF_SCOPE\",\"replyMessage\":\"Xin lỗi bạn, hiện bên mình chưa có chính sách được duyệt về việc mang thú cưng lên xe\"}"));

        CustomerSupportOutcome outOfScope = service.answer(
                "Xe có chở thú cưng không?",
                null,
                null,
                RequesterContext.anonymous("anon-natural-oos"));

        assertThat(outOfScope).isInstanceOf(CustomerSupportOutcome.Fallback.class);
        var fallback = (CustomerSupportOutcome.Fallback) outOfScope;
        assertThat(fallback.reason()).isEqualTo(FallbackReason.POLICY_UNKNOWN);
        assertThat(fallback.message()).contains("thú cưng");
        assertThat(fallback.contactChannel()).isNull();
    }

    @Test
    void usesNaturalTripRecommendationRedirectWithoutInventingNumbers() {
        when(llmGateway.generateText(anyString(), any(), any()))
                .thenReturn(llmResult(
                        "{\"language\":\"vi\",\"category\":\"TRIP_RECOMMENDATION\",\"replyMessage\":\"Ở đây mình chỉ hỗ trợ giải đáp chính sách và tra cứu đơn thôi nè. Bạn chuyển sang mục Gợi ý chuyến hoặc Tìm chuyến để xem lịch chạy phù hợp nhé!\"}"));

        CustomerSupportOutcome outcome = service.answer(
                "Tìm giúp mình xe đi Đà Lạt ngày mai",
                null,
                null,
                RequesterContext.anonymous("anon-trip-redirect"));

        assertThat(outcome).isInstanceOf(CustomerSupportOutcome.Fallback.class);
        var fallback = (CustomerSupportOutcome.Fallback) outcome;
        assertThat(fallback.code()).isEqualTo("AI_USE_TRIP_RECOMMENDATION");
        assertThat(fallback.message()).contains("Gợi ý chuyến");
    }

    @Test
    void passesSanitizedHistoryAndDropsBookingRefsFromSupportHistory() {
        List<ConversationTurn> rawHistory = List.of(
                new ConversationTurn(ConversationTurn.Role.USER, "Hủy vé hoàn bao nhiêu?"),
                new ConversationTurn(ConversationTurn.Role.MODEL, "Khách tự hủy trước 12 giờ hoàn 90%."),
                new ConversationTurn(ConversationTurn.Role.USER, "Xem đơn BK-2026-0001 giúp mình"),
                new ConversationTurn(ConversationTurn.Role.USER, "email toi la a@b.com"));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ConversationTurn>> historyCaptor = ArgumentCaptor.forClass(List.class);
        when(llmGateway.generateText(anyString(), historyCaptor.capture(), any(), any()))
                .thenReturn(llmResult(
                        "{\"language\":\"vi\",\"category\":\"GENERAL_POLICY\",\"topic\":\"cancellation_refund\",\"replyMessage\":\"Nếu nhà xe hủy chuyến, bạn được hoàn 100% nhé.\"}"));

        CustomerSupportOutcome outcome = service.answer(
                "Vậy nhà xe tự hủy thì sao?",
                null,
                null,
                rawHistory,
                RequesterContext.anonymous("anon-multi-turn-p12"));

        assertThat(outcome).isInstanceOf(CustomerSupportOutcome.Success.class);
        assertThat(historyCaptor.getValue())
                .hasSize(2)
                .extracting(ConversationTurn::text)
                .containsExactly("Hủy vé hoàn bao nhiêu?", "Khách tự hủy trước 12 giờ hoàn 90%.");
    }

    private static LlmGenerationResult llmResult(String text) {
        return new LlmGenerationResult(text, "gemini-flash-lite-latest", "STOP", 120L);
    }
}
