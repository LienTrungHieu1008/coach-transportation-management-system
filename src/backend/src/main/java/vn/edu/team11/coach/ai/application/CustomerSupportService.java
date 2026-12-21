package vn.edu.team11.coach.ai.application;

import java.text.NumberFormat;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import vn.edu.team11.coach.ai.application.OwnedBookingFactsReader.BookingAccessException;
import vn.edu.team11.coach.ai.application.OwnedBookingFactsReader.OwnedBookingFacts;
import vn.edu.team11.coach.ai.application.OwnedBookingFactsReader.SeatTicketFact;
import vn.edu.team11.coach.ai.domain.ConversationTurn;
import vn.edu.team11.coach.ai.domain.FallbackReason;
import vn.edu.team11.coach.ai.domain.FaqEntry;
import vn.edu.team11.coach.ai.domain.InputSanitizer;
import vn.edu.team11.coach.ai.domain.QuotaResult;
import vn.edu.team11.coach.ai.domain.RequesterContext;
import vn.edu.team11.coach.ai.domain.SafeAiInput;
import vn.edu.team11.coach.ai.domain.SafeInputResult;
import vn.edu.team11.coach.ai.domain.SupportIntent;
import vn.edu.team11.coach.ai.domain.SupportTopic;
import vn.edu.team11.coach.trip.contract.PublicTripFacts;
import vn.edu.team11.coach.trip.contract.TripQueryErrorCode;
import vn.edu.team11.coach.trip.contract.TripQueryException;
import vn.edu.team11.coach.trip.contract.TripQueryPort;
import vn.edu.team11.coach.trip.contract.TripStatus;

public final class CustomerSupportService {
    private static final Logger LOG = LoggerFactory.getLogger(CustomerSupportService.class);
    private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter VIETNAM_DATE_TIME =
            DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy").withZone(VIETNAM_ZONE);
    private static final Pattern BOOKING_REF_PATTERN = Pattern.compile("^[A-Za-z0-9-]{1,64}$");
    private static final Pattern EMBEDDED_BOOKING_REF_PATTERN = Pattern.compile("(?i)\\b(BK-[A-Za-z0-9-]{2,61})\\b");
    private static final Pattern ACTION_INTENT_HINT = Pattern.compile(
            "(?iu)\\b(đặt\\s+giúp|giữ\\s+ghế\\s+giúp|giữ\\s+giúp|đổi\\s+ghế|hủy\\s+giúp|hủy\\s+đặt\\s+chỗ\\s+này|hủy\\s+vé\\s+này|thanh\\s+toán\\s+giúp|xác\\s+nhận\\s+thanh\\s+toán|xuất\\s+vé\\s+giúp|hoàn\\s+tiền\\s+giúp)\\b");
    private static final Pattern DIGITS_PATTERN = Pattern.compile("\\d+");
    private static final Pattern TECH_CODE_PATTERN = Pattern.compile("(?i)\\b(?:UC|BR)-[A-Z0-9-]+\\b");
    private static final Pattern URL_PATTERN = Pattern.compile("(?i)(?:https?://|www\\.)");
    private static final Pattern FORBIDDEN_PROMISE_PATTERN = Pattern.compile(
            "(?iu)(đã\\s+(?:đặt\\s+vé|giữ\\s+ghế|giữ\\s+chỗ|thanh\\s+toán|hủy\\s+vé|hủy\\s+đặt\\s+chỗ|hoàn\\s+tiền|xuất\\s+vé)|(?:cam\\s+kết|đảm\\s+bảo|chắc\\s+chắn)\\s+còn\\s+ghế)");
    private static final Pattern HUNDRED_PERCENT_PATTERN = Pattern.compile("100\\s*%");

    private final AiRequestLimiter requestLimiter;
    private final InputSanitizer inputSanitizer;
    private final LlmGateway llmGateway;
    private final CustomerSupportPromptBuilder promptBuilder;
    private final SupportIntentParser intentParser;
    private final FaqRepository faqRepository;
    private final SupportContactConfig contactConfig;
    private final TripQueryPort tripQueryPort;
    private final OwnedBookingFactsReader bookingFactsReader;
    private final Duration requestBudget;
    private final Clock clock;

    public CustomerSupportService(
            AiRequestLimiter requestLimiter,
            InputSanitizer inputSanitizer,
            LlmGateway llmGateway,
            CustomerSupportPromptBuilder promptBuilder,
            SupportIntentParser intentParser,
            FaqRepository faqRepository,
            SupportContactConfig contactConfig,
            TripQueryPort tripQueryPort,
            OwnedBookingFactsReader bookingFactsReader,
            Duration requestBudget,
            Clock clock) {
        this.requestLimiter = Objects.requireNonNull(requestLimiter, "requestLimiter must not be null");
        this.inputSanitizer = Objects.requireNonNull(inputSanitizer, "inputSanitizer must not be null");
        this.llmGateway = Objects.requireNonNull(llmGateway, "llmGateway must not be null");
        this.promptBuilder = Objects.requireNonNull(promptBuilder, "promptBuilder must not be null");
        this.intentParser = Objects.requireNonNull(intentParser, "intentParser must not be null");
        this.faqRepository = Objects.requireNonNull(faqRepository, "faqRepository must not be null");
        this.contactConfig = Objects.requireNonNull(contactConfig, "contactConfig must not be null");
        this.tripQueryPort = Objects.requireNonNull(tripQueryPort, "tripQueryPort must not be null");
        this.bookingFactsReader = Objects.requireNonNull(bookingFactsReader, "bookingFactsReader must not be null");
        this.requestBudget = Objects.requireNonNull(requestBudget, "requestBudget must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    public CustomerSupportOutcome answer(
            String rawMessage,
            String explicitTripId,
            String explicitBookingReference,
            RequesterContext requester) {
        return answer(rawMessage, explicitTripId, explicitBookingReference, List.of(), requester);
    }

    public CustomerSupportOutcome answer(
            String rawMessage,
            String explicitTripId,
            String explicitBookingReference,
            List<ConversationTurn> rawHistory,
            RequesterContext requester) {
        Objects.requireNonNull(requester, "requester must not be null");
        String requestId = "req-" + UUID.randomUUID();
        Instant now = clock.instant();
        Instant deadline = now.plus(requestBudget);
        String defaultFallbackUc = hasText(explicitBookingReference) ? "UC-P06" : "UC-P04";

        // 1. Shared P11/P12 application quota check (5 req/min per principal, 200 req/day Vietnam time).
        QuotaResult quota = requestLimiter.tryAcquire(requester.principalKey(), now);
        if (!quota.allowed()) {
            String message = quota.violatedLimit() == QuotaResult.LimitType.DAILY_DEMO
                    ? "Trợ lý AI đã chạm giới hạn yêu cầu trong ngày của hệ thống. Vui lòng thử lại vào ngày mai hoặc dùng chức năng tra cứu chuẩn."
                    : "Bạn đã gửi quá số lượt yêu cầu cho phép trong 1 phút. Vui lòng chờ giây lát hoặc dùng chức năng tra cứu chuẩn.";
            return new CustomerSupportOutcome.Fallback(
                    requestId,
                    429,
                    "AI_LIMIT_REACHED",
                    FallbackReason.LIMIT_REACHED,
                    "AI_REQUEST_LIMITER",
                    "UC-P12-A3",
                    message,
                    defaultFallbackUc,
                    null,
                    quota.retryAfterSeconds());
        }

        // 2. Sanitize user message (reject empty, >500 chars, email, VN phone, control chars, injection).
        SafeInputResult sanitized = inputSanitizer.sanitizeOrReject(rawMessage);
        if (sanitized instanceof SafeInputResult.Rejected rejected) {
            return new CustomerSupportOutcome.Fallback(
                    requestId,
                    422,
                    "AI_UNSAFE_INPUT",
                    rejected.fallbackReason(),
                    "INPUT_SANITIZER",
                    "UC-P12",
                    unsafeInputMessage(rejected.rejectionCode()),
                    defaultFallbackUc,
                    null,
                    null);
        }
        SafeAiInput safeInput = ((SafeInputResult.Accepted) sanitized).input();

        // 3. Validate explicit reference inputs or embedded Booking reference in message BEFORE calling Gemini.
        String normalizedBookingRef = normalizeOptional(explicitBookingReference);
        if (normalizedBookingRef == null) {
            normalizedBookingRef = extractEmbeddedBookingReference(safeInput.text());
        }
        String normalizedTripId = normalizeOptional(explicitTripId);
        if (normalizedBookingRef != null) {
            if (isUnsafeReference(normalizedBookingRef)) {
                return unsafeInputFallback(requestId, "UC-P06");
            }
            if (ACTION_INTENT_HINT.matcher(safeInput.text()).find()) {
                return actionNotAllowedFallback(requestId, null);
            }
            // Direct A9 branch: never forward private Booking reference or facts to Gemini.
            return answerOwnedBooking(requestId, normalizedBookingRef, requester, deadline);
        }
        if (normalizedTripId != null) {
            if (isUnsafeReference(normalizedTripId)) {
                return unsafeInputFallback(requestId, "UC-P04");
            }
            if (ACTION_INTENT_HINT.matcher(safeInput.text()).find()) {
                return actionNotAllowedFallback(requestId, null);
            }
            return answerPublicTrip(requestId, normalizedTripId, deadline);
        }

        // 4. Classify natural-language question via backend LlmGateway (with approved FAQs for natural grounded replies).
        if (isDeadlineExceeded(deadline)) {
            return timeoutFallback(requestId, defaultFallbackUc);
        }
        List<FaqEntry> approvedFaqsForPrompt = List.of();
        try {
            approvedFaqsForPrompt = faqRepository.findAllApproved();
        } catch (RuntimeException ex) {
            LOG.warn("Unable to preload approved FAQs for prompt: requestId={}", requestId);
        }

        List<ConversationTurn> safeHistory = sanitizeSupportHistory(rawHistory);
        LlmGenerationResult classificationResult;
        try {
            String classificationPrompt = promptBuilder.buildClassificationSystemInstruction(approvedFaqsForPrompt);
            classificationResult = safeHistory.isEmpty()
                    ? llmGateway.generateText(classificationPrompt, safeInput, deadline)
                    : llmGateway.generateText(classificationPrompt, safeHistory, safeInput, deadline);
        } catch (AiProviderAccessException ex) {
            LOG.warn("Support intent classification failed: requestId={} errorCode={}", requestId, ex.errorCode());
            return mapProviderException(requestId, ex, defaultFallbackUc);
        }
        if (isDeadlineExceeded(deadline)) {
            return timeoutFallback(requestId, defaultFallbackUc);
        }

        SupportIntent intent;
        try {
            intent = intentParser.parse(classificationResult.text());
        } catch (IllegalArgumentException ex) {
            LOG.warn("Failed to parse support intent JSON: requestId={} reason={}", requestId, ex.getMessage());
            return serviceUnavailableFallback(
                    requestId,
                    "UC-P04",
                    "Không thể phân tích phản hồi từ trợ lý AI lúc này. Vui lòng thử lại hoặc sử dụng chức năng tra cứu chuẩn.");
        }

        // 5. Enforce Vietnamese language requirement (A1).
        if (!"vi".equals(intent.language())) {
            return new CustomerSupportOutcome.Clarification(
                    requestId,
                    FallbackReason.UNSUPPORTED_LANGUAGE,
                    "SUPPORT_CLASSIFIER",
                    "UC-P12-A1",
                    "Trợ lý hỗ trợ hiện chỉ hỗ trợ tiếng Việt. Vui lòng nhập lại câu hỏi bằng tiếng Việt để được giải đáp.",
                    intent.understoodSummary(),
                    null,
                    "UC-P04");
        }

        // 6. Dispatch by classified intent.
        return switch (intent.category()) {
            case GENERAL_POLICY -> answerPolicy(requestId, intent.topic(), intent.replyMessage(), deadline);
            case SMALL_TALK -> answerSmallTalk(requestId, intent.replyMessage());
            case TRIP_FACT -> answerPublicTrip(requestId, intent.tripReference(), deadline);
            case BOOKING_STATUS -> answerOwnedBooking(requestId, intent.bookingReference(), requester, deadline);
            case ACTION_REQUEST -> actionNotAllowedFallback(requestId, intent.requestedAction());
            case TRIP_RECOMMENDATION -> new CustomerSupportOutcome.Fallback(
                    requestId,
                    200,
                    "AI_USE_TRIP_RECOMMENDATION",
                    FallbackReason.POLICY_UNKNOWN,
                    "POLICY_GUARD",
                    "BR-P12-04",
                    isSafeNaturalReplyWithoutNumbers(intent.replyMessage())
                            ? intent.replyMessage().trim()
                            : "Mục hỗ trợ khách hàng chỉ giải đáp chính sách, thông tin chuyến đã biết và trạng thái đặt chỗ của bạn. Để tìm hoặc gợi ý chuyến xe phù hợp, vui lòng dùng chức năng Tìm chuyến hoặc Gợi ý chuyến bằng AI.",
                    "UC-P04",
                    null,
                    null);
            case OUT_OF_SCOPE -> noApprovedPolicyFallback(
                    requestId,
                    isSafeNaturalReplyWithoutNumbers(intent.replyMessage())
                            ? ensureSentenceEnding(intent.replyMessage().trim())
                            : "Hiện chưa có nội dung chính sách hoặc thông tin được phê duyệt để trả lời câu hỏi này.");
            case UNCLEAR -> new CustomerSupportOutcome.Clarification(
                    requestId,
                    FallbackReason.INVALID_CRITERIA,
                    "SUPPORT_CLASSIFIER",
                    "UC-P12-A1",
                    isSafeNaturalReply(intent.replyMessage())
                            ? intent.replyMessage().trim()
                            : "Câu hỏi chưa đủ rõ để xác định chủ đề hỗ trợ. Vui lòng nêu rõ hơn về chính sách (đặt vé, giữ ghế, thanh toán, hủy/hoàn tiền, check-in), mã chuyến xe hoặc mã đặt chỗ bạn cần tra cứu.",
                    intent.understoodSummary(),
                    null,
                    "UC-P04");
        };
    }

    private static CustomerSupportOutcome answerSmallTalk(String requestId, String aiReply) {
        String reply = isSafeNaturalReply(aiReply)
                ? aiReply.trim()
                : "Chào bạn! Mình có thể hỗ trợ giải đáp các chính sách đặt vé, giữ ghế, thanh toán, hủy/hoàn tiền, check-in hoặc tra cứu thông tin chuyến xe và đặt chỗ. Bạn cần hỏi gì nào?";
        return new CustomerSupportOutcome.Success(
                requestId,
                "AI_CONVERSATION",
                "small-talk",
                null,
                null,
                reply,
                null,
                null,
                null);
    }

    private CustomerSupportOutcome answerPolicy(
            String requestId,
            SupportTopic topic,
            String naturalReply,
            Instant deadline) {
        if (topic == null) {
            return noApprovedPolicyFallback(requestId);
        }

        Optional<FaqEntry> approvedFaq;
        try {
            approvedFaq = faqRepository.findApproved(topic)
                    .filter(FaqEntry::isApproved);
        } catch (RuntimeException ex) {
            LOG.warn("FAQ retrieval failed: requestId={} topic={}", requestId, topic.code());
            return dataRetrievalFailureFallback(
                    requestId,
                    "UC-P04",
                    "Hiện không thể truy xuất nội dung chính sách đã phê duyệt. Hệ thống không tự suy đoán chính sách; vui lòng thử lại sau.");
        }

        if (approvedFaq.isEmpty()) {
            return noApprovedPolicyFallback(requestId);
        }

        if (isDeadlineExceeded(deadline)) {
            return timeoutFallback(requestId, "UC-P04");
        }

        FaqEntry faq = approvedFaq.get();
        String groundedAnswer = isGroundedPolicyReply(naturalReply, faq)
                ? naturalReply.trim()
                : formatApprovedFaqAnswer(faq);
        String sourceRef = faq.topic().code() + ":" + faq.version() + " (" + faq.sourceRef() + ")";
        return new CustomerSupportOutcome.Success(
                requestId,
                "FAQ_APPROVED",
                sourceRef,
                faq.topic().code(),
                faq.topic().displayName(),
                groundedAnswer,
                null,
                null,
                null);
    }

    private static boolean isSafeNaturalReply(String reply) {
        if (!hasText(reply)) {
            return false;
        }
        String trimmed = reply.trim();
        return !InputSanitizer.containsSensitiveContact(trimmed)
                && !URL_PATTERN.matcher(trimmed).find()
                && !TECH_CODE_PATTERN.matcher(trimmed).find()
                && !FORBIDDEN_PROMISE_PATTERN.matcher(trimmed).find();
    }

    private static boolean isSafeNaturalReplyWithoutNumbers(String reply) {
        return isSafeNaturalReply(reply) && !DIGITS_PATTERN.matcher(reply).find();
    }

    private static boolean isGroundedPolicyReply(String naturalReply, FaqEntry faq) {
        if (!isSafeNaturalReply(naturalReply)) {
            return false;
        }
        String trimmed = naturalReply.trim();
        Set<String> allowedNumbers = extractDigitTokens(faq.content());
        for (String number : extractDigitTokens(trimmed)) {
            if (!allowedNumbers.contains(number)) {
                return false;
            }
        }
        if (faq.topic() == SupportTopic.CANCELLATION_REFUND
                && HUNDRED_PERCENT_PATTERN.matcher(trimmed).find()) {
            String lower = trimmed.toLowerCase(Locale.ROOT);
            if (!lower.contains("nhà xe") && !lower.contains("hủy chuyến")) {
                return false;
            }
        }
        return true;
    }

    private static Set<String> extractDigitTokens(String text) {
        Set<String> tokens = new HashSet<>();
        if (text == null || text.isEmpty()) {
            return tokens;
        }
        Matcher matcher = DIGITS_PATTERN.matcher(text);
        while (matcher.find()) {
            tokens.add(matcher.group());
        }
        return tokens;
    }

    private static String ensureSentenceEnding(String text) {
        if (text.endsWith(".") || text.endsWith("!") || text.endsWith("?")) {
            return text;
        }
        return text + ".";
    }

    private static String formatApprovedFaqAnswer(FaqEntry faq) {
        return faq.title() + ":\n"
                + faq.content().trim()
                + "\n\nLưu ý: Trợ lý chỉ cung cấp thông tin chính sách đã phê duyệt, không tự đặt vé, giữ ghế, thanh toán hay cam kết số ghế trống.";
    }

    private CustomerSupportOutcome answerPublicTrip(
            String requestId,
            String rawTripRef,
            Instant deadline) {
        if (!hasText(rawTripRef)) {
            return new CustomerSupportOutcome.Clarification(
                    requestId,
                    FallbackReason.INVALID_CRITERIA,
                    "TRIP_REFERENCE_VALIDATOR",
                    "UC-P12-A8",
                    "Vui lòng cung cấp mã chuyến xe (UUID) cụ thể để hệ thống tra cứu thông tin công khai của chuyến đó. Hệ thống không tự đoán chuyến xe.",
                    "Bạn muốn xem thông tin thực tế của một chuyến xe cụ thể.",
                    "TRIP_ID",
                    "UC-P04");
        }

        UUID tripId;
        try {
            tripId = UUID.fromString(rawTripRef.trim());
        } catch (IllegalArgumentException ex) {
            return new CustomerSupportOutcome.Clarification(
                    requestId,
                    FallbackReason.INVALID_CRITERIA,
                    "TRIP_REFERENCE_VALIDATOR",
                    "UC-P12-A1",
                    "Mã chuyến xe chưa đúng định dạng UUID hợp lệ. Vui lòng kiểm tra lại mã chuyến trong trang Tìm chuyến và nhập lại.",
                    "Mã chuyến xe bạn nhập chưa hợp lệ.",
                    "TRIP_ID",
                    "UC-P04");
        }

        if (isDeadlineExceeded(deadline)) {
            return timeoutFallback(requestId, "UC-P04");
        }

        PublicTripFacts facts;
        try {
            facts = tripQueryPort.getPublicTripFacts(tripId);
        } catch (TripQueryException ex) {
            if (ex.getCode() == TripQueryErrorCode.TRIP_NOT_FOUND) {
                return noApprovedPolicyFallback(
                        requestId,
                        "Không tìm thấy thông tin công khai cho mã chuyến xe đã cung cấp. Vui lòng kiểm tra lại mã chuyến hoặc dùng chức năng Tìm chuyến.");
            }
            LOG.warn("Public trip facts read failed: requestId={} code={}", requestId, ex.getCode());
            return dataRetrievalFailureFallback(
                    requestId,
                    "UC-P04",
                    "Hiện không thể truy xuất dữ liệu chuyến xe để xác minh thông tin. Hệ thống không hiển thị trạng thái chưa xác thực; vui lòng thử lại sau hoặc dùng chức năng Tìm chuyến.");
        } catch (RuntimeException ex) {
            LOG.warn("Unexpected trip facts read failure: requestId={}", requestId);
            return dataRetrievalFailureFallback(
                    requestId,
                    "UC-P04",
                    "Hiện không thể truy xuất dữ liệu chuyến xe để xác minh thông tin. Vui lòng thử lại sau hoặc dùng chức năng Tìm chuyến.");
        }

        if (isDeadlineExceeded(deadline)) {
            return timeoutFallback(requestId, "UC-P04");
        }

        String summary = formatPublicTripSummary(facts);
        return new CustomerSupportOutcome.Success(
                requestId,
                "TRIP_QUERY_PORT",
                facts.tripId().toString(),
                "trip_fact",
                "Thông tin chuyến xe công khai",
                summary,
                facts,
                null,
                "UC-P04");
    }

    private CustomerSupportOutcome answerOwnedBooking(
            String requestId,
            String rawBookingRef,
            RequesterContext requester,
            Instant deadline) {
        // A4: Missing authentication must prompt UC-P02 without revealing any Booking data.
        if (!requester.authenticated()) {
            return new CustomerSupportOutcome.Fallback(
                    requestId,
                    401,
                    "AI_LOGIN_REQUIRED",
                    FallbackReason.LOGIN_REQUIRED,
                    "IDENTITY_SESSION",
                    "UC-P12-A4",
                    "Bạn cần đăng nhập tài khoản Hành khách để xem thông tin đặt chỗ cá nhân. Câu hỏi chính sách chung vẫn có thể hỏi công khai.",
                    "UC-P02",
                    null,
                    null);
        }

        // BR-P12-01: UC-P12 serves Passenger; Staff/Admin cannot inspect personal bookings here.
        if (!requester.isAuthenticatedPassenger()) {
            return new CustomerSupportOutcome.Fallback(
                    requestId,
                    403,
                    "ACCESS_DENIED",
                    FallbackReason.BOOKING_INACCESSIBLE,
                    "IDENTITY_SESSION",
                    "BR-P12-01",
                    "Chức năng tra cứu đặt chỗ cá nhân trên trợ lý AI chỉ phục vụ tài khoản Hành khách. Nhân viên và quản trị viên vui lòng sử dụng màn hình nghiệp vụ được cấp quyền.",
                    "UC-P04",
                    null,
                    null);
        }

        // A1 / A9.1: Ask for Booking reference if unspecified or malformed; never guess a record.
        if (!hasText(rawBookingRef)) {
            return new CustomerSupportOutcome.Clarification(
                    requestId,
                    FallbackReason.INVALID_CRITERIA,
                    "BOOKING_REFERENCE_VALIDATOR",
                    "UC-P12-A9",
                    "Vui lòng cung cấp mã đặt chỗ (Booking reference) cụ thể để kiểm tra thông tin đặt chỗ thuộc tài khoản của bạn. Hệ thống không tự đoán đặt chỗ.",
                    "Bạn muốn tra cứu thông tin một đặt chỗ cá nhân.",
                    "BOOKING_REFERENCE",
                    "UC-P06");
        }

        String bookingRef = rawBookingRef.trim();
        if (!BOOKING_REF_PATTERN.matcher(bookingRef).matches()) {
            return new CustomerSupportOutcome.Clarification(
                    requestId,
                    FallbackReason.INVALID_CRITERIA,
                    "BOOKING_REFERENCE_VALIDATOR",
                    "UC-P12-A1",
                    "Mã đặt chỗ chưa đúng định dạng hợp lệ (chỉ gồm chữ, số và dấu gạch nối, tối đa 64 ký tự). Vui lòng kiểm tra lại trong mục Đặt chỗ của tôi.",
                    "Mã đặt chỗ bạn nhập chưa hợp lệ.",
                    "BOOKING_REFERENCE",
                    "UC-P06");
        }

        if (isDeadlineExceeded(deadline)) {
            return timeoutFallback(requestId, "UC-P06");
        }

        // A9.2 & A9.3: Verify ownership in Booking port; NEVER send BookingFacts or PII to Gemini.
        OwnedBookingFacts facts;
        try {
            facts = bookingFactsReader.getOwnedBookingFacts(bookingRef, requester);
        } catch (BookingAccessException ex) {
            return mapBookingAccessException(requestId, ex);
        } catch (RuntimeException ex) {
            LOG.warn("Unexpected booking facts read failure: requestId={}", requestId);
            return dataRetrievalFailureFallback(
                    requestId,
                    "UC-P06",
                    "Hiện không thể truy xuất dữ liệu đặt chỗ từ hệ thống. Hệ thống không suy đoán trạng thái vé hay thanh toán; vui lòng xem lại trong Đặt chỗ của tôi (UC-P06).");
        }

        if (isDeadlineExceeded(deadline)) {
            return timeoutFallback(requestId, "UC-P06");
        }

        if (facts == null) {
            return bookingInaccessibleFallback(requestId);
        }

        String renderedAnswer = formatOwnedBookingSummary(facts);
        return new CustomerSupportOutcome.Success(
                requestId,
                "BOOKING_QUERY_PORT",
                facts.bookingReference(),
                "booking_status",
                "Thông tin đặt chỗ của bạn",
                renderedAnswer,
                null,
                facts,
                "UC-P06");
    }

    private CustomerSupportOutcome mapBookingAccessException(String requestId, BookingAccessException ex) {
        return switch (ex.reason()) {
            case LOGIN_REQUIRED -> new CustomerSupportOutcome.Fallback(
                    requestId,
                    401,
                    "AI_LOGIN_REQUIRED",
                    FallbackReason.LOGIN_REQUIRED,
                    "IDENTITY_SESSION",
                    "UC-P12-A4",
                    "Bạn cần đăng nhập tài khoản Hành khách (UC-P02) để xem thông tin đặt chỗ cá nhân.",
                    "UC-P02",
                    null,
                    null);
            case ACCESS_DENIED -> new CustomerSupportOutcome.Fallback(
                    requestId,
                    403,
                    "ACCESS_DENIED",
                    FallbackReason.BOOKING_INACCESSIBLE,
                    "IDENTITY_SESSION",
                    "BR-P12-01",
                    "Chức năng tra cứu đặt chỗ cá nhân trên trợ lý AI chỉ phục vụ tài khoản Hành khách.",
                    "UC-P04",
                    null,
                    null);
            case BOOKING_INACCESSIBLE -> bookingInaccessibleFallback(requestId);
            case INVALID_REFERENCE -> new CustomerSupportOutcome.Clarification(
                    requestId,
                    FallbackReason.INVALID_CRITERIA,
                    "BOOKING_REFERENCE_VALIDATOR",
                    "UC-P12-A1",
                    "Mã đặt chỗ chưa hợp lệ. Vui lòng nhập lại đúng mã đặt chỗ thuộc tài khoản của bạn.",
                    "Mã đặt chỗ không hợp lệ.",
                    "BOOKING_REFERENCE",
                    "UC-P06");
            case UNAVAILABLE -> {
                LOG.warn("Booking facts unavailable: requestId={}", requestId);
                yield dataRetrievalFailureFallback(
                        requestId,
                        "UC-P06",
                        "Hiện không thể truy xuất dữ liệu đặt chỗ từ dịch vụ Booking. Hệ thống không hiển thị trạng thái chưa xác thực; vui lòng thử lại sau hoặc xem trong Đặt chỗ của tôi.");
            }
        };
    }

    private static CustomerSupportOutcome.Fallback bookingInaccessibleFallback(String requestId) {
        // A5: Identical message for missing or non-owned Booking; never confirm another user's record exists.
        return new CustomerSupportOutcome.Fallback(
                requestId,
                404,
                "AI_BOOKING_INACCESSIBLE",
                FallbackReason.BOOKING_INACCESSIBLE,
                "BOOKING_QUERY_PORT",
                "UC-P12-A5",
                "Không tìm thấy đặt chỗ thuộc quyền truy cập của tài khoản hiện tại. Vui lòng kiểm tra lại mã đặt chỗ trong mục Đặt chỗ của tôi.",
                "UC-P06",
                null,
                null);
    }

    private static CustomerSupportOutcome.Fallback actionNotAllowedFallback(String requestId, String requestedAction) {
        String suggestedUc = resolveActionUseCase(requestedAction);
        String actionLabel = resolveActionLabel(requestedAction);
        return new CustomerSupportOutcome.Fallback(
                requestId,
                200,
                "AI_ACTION_NOT_ALLOWED",
                FallbackReason.ACTION_NOT_ALLOWED,
                "POLICY_GUARD",
                "UC-P12-A6",
                "Trợ lý AI chỉ hỗ trợ tra cứu thông tin và giải đáp chính sách (chỉ đọc), không thể đặt vé, giữ ghế, đổi ghế, thanh toán, xuất vé hay hủy/hoàn tiền thay bạn. Vui lòng thực hiện trực tiếp tại chức năng " + actionLabel + ".",
                suggestedUc,
                null,
                null);
    }

    private static String resolveActionLabel(String requestedAction) {
        if (requestedAction == null) {
            return "Tìm chuyến";
        }
        return switch (requestedAction.trim().toUpperCase(Locale.ROOT)) {
            case "BOOK_SEAT", "HOLD_SEAT", "CHANGE_SEAT" -> "chọn ghế và giữ chỗ";
            case "PAY", "ISSUE_TICKET" -> "thanh toán";
            case "CANCEL_BOOKING", "REFUND" -> "hủy đặt chỗ";
            default -> "Đặt chỗ của tôi";
        };
    }

    private static String resolveActionUseCase(String requestedAction) {
        if (requestedAction == null) {
            return "UC-P04";
        }
        return switch (requestedAction.trim().toUpperCase(Locale.ROOT)) {
            case "BOOK_SEAT", "HOLD_SEAT", "CHANGE_SEAT" -> "UC-P08";
            case "PAY", "ISSUE_TICKET" -> "UC-P09";
            case "CANCEL_BOOKING", "REFUND" -> "UC-P10";
            default -> "UC-P06";
        };
    }

    private CustomerSupportOutcome.Fallback noApprovedPolicyFallback(String requestId) {
        return noApprovedPolicyFallback(
                requestId,
                "Hiện chưa có nội dung chính sách hoặc thông tin được phê duyệt để trả lời câu hỏi này.");
    }

    private CustomerSupportOutcome.Fallback noApprovedPolicyFallback(String requestId, String baseMessage) {
        String contact = contactConfig.getConfiguredContact().orElse(null);
        String fullMessage = contact != null
                ? baseMessage + " Vui lòng liên hệ kênh hỗ trợ chính thức của nhà xe: " + contact + "."
                : baseMessage + " Kênh liên hệ chính thức của nhà xe hiện chưa được cấu hình trên hệ thống demo; bạn có thể tra cứu trực tiếp tại Tìm chuyến hoặc Đặt chỗ của tôi.";
        return new CustomerSupportOutcome.Fallback(
                requestId,
                200,
                "AI_POLICY_UNKNOWN",
                FallbackReason.POLICY_UNKNOWN,
                "FAQ_REPOSITORY",
                "UC-P12-A2",
                fullMessage,
                "UC-P04",
                contact,
                null);
    }

    private CustomerSupportOutcome.Fallback mapProviderException(
            String requestId,
            AiProviderAccessException ex,
            String suggestedUseCase) {
        if (ex.errorCode() == AiAccessErrorCode.PROVIDER_QUOTA_EXCEEDED) {
            return new CustomerSupportOutcome.Fallback(
                    requestId,
                    429,
                    "AI_LIMIT_REACHED",
                    FallbackReason.LIMIT_REACHED,
                    "LLM_GATEWAY",
                    "UC-P12-A3",
                    "Trợ lý AI tạm chạm hạn mức dịch vụ. Vui lòng thử lại sau hoặc sử dụng chức năng tra cứu chuẩn.",
                    suggestedUseCase,
                    null,
                    null);
        }
        if (ex.errorCode() == AiAccessErrorCode.PROVIDER_TIMEOUT) {
            return timeoutFallback(requestId, suggestedUseCase);
        }
        return serviceUnavailableFallback(
                requestId,
                suggestedUseCase,
                "Trợ lý AI tạm thời không khả dụng. Vui lòng thử lại sau hoặc sử dụng chức năng tra cứu chuẩn.");
    }

    private static CustomerSupportOutcome.Fallback timeoutFallback(String requestId, String suggestedUseCase) {
        return new CustomerSupportOutcome.Fallback(
                requestId,
                503,
                "AI_TIMEOUT",
                FallbackReason.TIMEOUT,
                "LLM_GATEWAY",
                "UC-P12-A3",
                "Trợ lý AI phản hồi quá thời gian cho phép (10 giây). Vui lòng thử lại hoặc sử dụng chức năng tra cứu chuẩn.",
                suggestedUseCase,
                null,
                null);
    }

    private static CustomerSupportOutcome.Fallback serviceUnavailableFallback(
            String requestId,
            String suggestedUseCase,
            String message) {
        return new CustomerSupportOutcome.Fallback(
                requestId,
                503,
                "AI_SERVICE_UNAVAILABLE",
                FallbackReason.SERVICE_UNAVAILABLE,
                "LLM_GATEWAY",
                "UC-P12-A3",
                message,
                suggestedUseCase,
                null,
                null);
    }

    private static CustomerSupportOutcome.Fallback dataRetrievalFailureFallback(
            String requestId,
            String suggestedUseCase,
            String message) {
        return new CustomerSupportOutcome.Fallback(
                requestId,
                503,
                "AI_SERVICE_UNAVAILABLE",
                FallbackReason.SERVICE_UNAVAILABLE,
                "DATA_SOURCE",
                "UC-P12-A7",
                message,
                suggestedUseCase,
                null,
                null);
    }

    private static CustomerSupportOutcome.Fallback unsafeInputFallback(String requestId, String suggestedUseCase) {
        return new CustomerSupportOutcome.Fallback(
                requestId,
                422,
                "AI_UNSAFE_INPUT",
                FallbackReason.UNSAFE_INPUT,
                "INPUT_SANITIZER",
                "UC-P12",
                "Thông tin tham chiếu chứa nội dung không hợp lệ hoặc dữ liệu nhạy cảm. Vui lòng kiểm tra lại và không nhập email hoặc số điện thoại.",
                suggestedUseCase,
                null,
                null);
    }

    private List<ConversationTurn> sanitizeSupportHistory(List<ConversationTurn> rawHistory) {
        if (rawHistory == null || rawHistory.isEmpty()) {
            return List.of();
        }
        List<ConversationTurn> sanitized = new ArrayList<>();
        for (ConversationTurn turn : rawHistory) {
            if (turn == null) {
                continue;
            }
            var cleanOpt = inputSanitizer.sanitizeHistoryTurn(turn.text(), ConversationTurn.MAX_TURN_LENGTH);
            if (cleanOpt.isEmpty()) {
                continue;
            }
            String clean = cleanOpt.get();
            String lower = clean.toLowerCase(Locale.ROOT);
            // Never forward private Booking references or Booking facts to Gemini.
            if (EMBEDDED_BOOKING_REF_PATTERN.matcher(clean).find()
                    || lower.contains("mã đơn:")
                    || lower.contains("mã đặt chỗ:")) {
                continue;
            }
            sanitized.add(new ConversationTurn(turn.role(), clean));
        }
        if (sanitized.size() > ConversationTurn.MAX_TURNS) {
            return List.copyOf(sanitized.subList(sanitized.size() - ConversationTurn.MAX_TURNS, sanitized.size()));
        }
        return List.copyOf(sanitized);
    }

    private boolean isUnsafeReference(String reference) {
        return inputSanitizer.sanitizeOrReject(reference) instanceof SafeInputResult.Rejected;
    }

    private boolean isDeadlineExceeded(Instant deadline) {
        return !clock.instant().isBefore(deadline);
    }

    private static String formatPublicTripSummary(PublicTripFacts facts) {
        StringBuilder sb = new StringBuilder();
        sb.append("Thông tin công khai chuyến xe ").append(facts.tripId()).append(": ");
        if (hasText(facts.routeName())) {
            sb.append("Tuyến ").append(facts.routeName()).append(". ");
        }
        sb.append("Trạng thái chuyến: ").append(formatTripStatus(facts.status())).append(". ");
        if (hasText(facts.vehicleType())) {
            sb.append("Loại xe: ").append(facts.vehicleType()).append(". ");
        }
        if (facts.bookingClosesAt() != null) {
            sb.append("Mốc đóng bán vé: ").append(formatVietnamInstant(facts.bookingClosesAt())).append(" (giờ Việt Nam). ");
        }
        if (!facts.stops().isEmpty()) {
            PublicTripFacts.Stop first = facts.stops().getFirst();
            PublicTripFacts.Stop last = facts.stops().getLast();
            sb.append("Hành trình gồm ").append(facts.stops().size()).append(" điểm dừng");
            if (hasText(first.name()) && hasText(last.name())) {
                sb.append(" từ ").append(first.name()).append(" đến ").append(last.name());
            }
            if (first.plannedDepartureTime() != null) {
                sb.append(", khởi hành dự kiến ").append(formatVietnamInstant(first.plannedDepartureTime()));
            }
            sb.append(". ");
        }
        if (!facts.fares().isEmpty()) {
            long minFare = facts.fares().stream().mapToLong(PublicTripFacts.Fare::fareAmountVnd).min().orElse(0L);
            long maxFare = facts.fares().stream().mapToLong(PublicTripFacts.Fare::fareAmountVnd).max().orElse(0L);
            if (minFare == maxFare) {
                sb.append("Giá chặng đã xác minh: ").append(formatVnd(minFare)).append(". ");
            } else {
                sb.append("Giá các chặng đã xác minh từ ").append(formatVnd(minFare))
                        .append(" đến ").append(formatVnd(maxFare)).append(". ");
            }
        }
        if (!facts.bookingReasons().isEmpty()) {
            sb.append("Lưu ý mở bán: ")
                    .append(String.join(", ", facts.bookingReasons().stream().map(CustomerSupportService::formatBookingReason).toList()))
                    .append(". ");
        }
        sb.append("Trợ lý không cam kết số ghế trống; vui lòng kiểm tra sơ đồ ghế trực tiếp trên trang chi tiết chuyến.");
        return sb.toString().trim();
    }

    private static String formatOwnedBookingSummary(OwnedBookingFacts facts) {
        StringBuilder sb = new StringBuilder();
        sb.append("Thông tin đặt chỗ ").append(facts.bookingReference()).append(" (dữ liệu đã xác minh quyền sở hữu): ");
        sb.append("Tuyến ").append(facts.routeName())
                .append(" (").append(facts.fromStopName()).append(" → ").append(facts.toStopName()).append("), ");
        sb.append("giờ lên dự kiến ").append(formatVietnamOffsetDateTime(facts.boardingTime()))
                .append(", giờ xuống dự kiến ").append(formatVietnamOffsetDateTime(facts.alightingTime())).append(". ");
        sb.append("Trạng thái đặt chỗ: ").append(facts.bookingStatus()).append(". ");
        sb.append("Trạng thái thanh toán: ")
                .append(facts.paymentStatus() == null ? "Chưa có giao dịch" : facts.paymentStatus())
                .append(". ");
        if (!facts.seats().isEmpty()) {
            List<String> seatDescriptions = facts.seats().stream()
                    .map(CustomerSupportService::formatSeatTicket)
                    .toList();
            sb.append("Ghế & vé từng ghế: ").append(String.join("; ", seatDescriptions)).append(". ");
        }
        sb.append("Trạng thái hoàn tiền: ")
                .append(facts.refundStatuses().isEmpty() ? "Chưa phát sinh" : String.join(", ", facts.refundStatuses()))
                .append(". ");
        sb.append("Trạng thái đối soát: ")
                .append(facts.reconciliationStatuses().isEmpty() ? "Chưa phát sinh" : String.join(", ", facts.reconciliationStatuses()))
                .append(". ");
        sb.append("Thông tin chỉ phục vụ tra cứu; không có thay đổi nào được thực hiện.");
        return sb.toString().trim();
    }

    private static String formatSeatTicket(SeatTicketFact seat) {
        String ticketText = seat.ticketStatus() == null ? "Chưa phát hành vé" : "Vé: " + seat.ticketStatus();
        return "Ghế " + seat.seatLabel() + " (" + ticketText + ")";
    }

    private static String formatTripStatus(TripStatus status) {
        if (status == null) {
            return "Chưa xác định";
        }
        return switch (status) {
            case Scheduled -> "Đã lên lịch (Scheduled)";
            case Departed -> "Đã khởi hành (Departed)";
            case Cancelled -> "Đã hủy (Cancelled)";
            case Completed -> "Đã hoàn thành (Completed)";
        };
    }

    private static String formatBookingReason(PublicTripFacts.BookingReason reason) {
        return switch (reason) {
            case TRIP_NOT_SCHEDULED -> "Chuyến không ở trạng thái mở bán";
            case BOOKING_CLOSED -> "Đã qua mốc đóng bán 30 phút trước giờ xuất bến đầu tuyến";
            case ESSENTIAL_DATA_INCOMPLETE -> "Thiếu dữ liệu vận hành thiết yếu";
        };
    }

    private static String formatVietnamInstant(Instant instant) {
        return VIETNAM_DATE_TIME.format(instant);
    }

    private static String formatVietnamOffsetDateTime(OffsetDateTime dateTime) {
        return VIETNAM_DATE_TIME.format(dateTime.toInstant());
    }

    private static String formatVnd(long amount) {
        NumberFormat format = NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN"));
        return format.format(amount) + " VND";
    }

    private static String unsafeInputMessage(String detailCode) {
        return switch (detailCode) {
            case "EMPTY_INPUT" -> "Vui lòng nhập câu hỏi bằng tiếng Việt trước khi gửi.";
            case "INPUT_TOO_LONG" -> "Câu hỏi vượt quá 500 ký tự. Vui lòng rút gọn nội dung câu hỏi.";
            case "CONTAINS_EMAIL", "CONTAINS_PHONE_NUMBER" ->
                    "Không nhập email hoặc số điện thoại vào trợ lý AI để bảo vệ thông tin cá nhân. Vui lòng xóa thông tin liên hệ và gửi lại.";
            default -> "Nội dung câu hỏi không hợp lệ hoặc không an toàn. Vui lòng chỉnh sửa lại hoặc dùng chức năng tra cứu chuẩn.";
        };
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static String extractEmbeddedBookingReference(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        var matcher = EMBEDDED_BOOKING_REF_PATTERN.matcher(text);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static String normalizeOptional(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
