package vn.edu.team11.coach.ai.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import vn.edu.team11.coach.ai.domain.ConversationTurn;
import vn.edu.team11.coach.ai.domain.CriteriaValidationResult;
import vn.edu.team11.coach.ai.domain.FallbackReason;
import vn.edu.team11.coach.ai.domain.InputSanitizer;
import vn.edu.team11.coach.ai.domain.QuotaResult;
import vn.edu.team11.coach.ai.domain.SafeInputResult;
import vn.edu.team11.coach.ai.domain.TripCriteriaDraft;
import vn.edu.team11.coach.ai.domain.TripCriteriaValidator;
import vn.edu.team11.coach.trip.contract.SellableTrip;
import vn.edu.team11.coach.trip.contract.TripQueryErrorCode;
import vn.edu.team11.coach.trip.contract.TripQueryException;
import vn.edu.team11.coach.trip.contract.TripQueryPort;
import vn.edu.team11.coach.trip.contract.TripSearchCatalog;

public final class TripRecommendationService {
    public static final int MAX_RESULTS = 5;
    public static final String SUGGESTED_USE_CASE = "UC-P04";

    private static final Logger LOG = LoggerFactory.getLogger(TripRecommendationService.class);
    private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final AiRequestLimiter requestLimiter;
    private final InputSanitizer inputSanitizer;
    private final LlmGateway llmGateway;
    private final TripRecommendationPromptBuilder promptBuilder;
    private final TripCriteriaDraftParser draftParser;
    private final TripCriteriaValidator criteriaValidator;
    private final TripQueryPort tripQueryPort;
    private final Duration requestBudget;
    private final Clock clock;
    private final ExecutorService tripQueryExecutor;

    public TripRecommendationService(
            AiRequestLimiter requestLimiter,
            InputSanitizer inputSanitizer,
            LlmGateway llmGateway,
            TripRecommendationPromptBuilder promptBuilder,
            TripCriteriaDraftParser draftParser,
            TripCriteriaValidator criteriaValidator,
            TripQueryPort tripQueryPort,
            Duration requestBudget,
            Clock clock) {
        this(
                requestLimiter,
                inputSanitizer,
                llmGateway,
                promptBuilder,
                draftParser,
                criteriaValidator,
                tripQueryPort,
                requestBudget,
                clock,
                Executors.newVirtualThreadPerTaskExecutor());
    }

    public TripRecommendationService(
            AiRequestLimiter requestLimiter,
            InputSanitizer inputSanitizer,
            LlmGateway llmGateway,
            TripRecommendationPromptBuilder promptBuilder,
            TripCriteriaDraftParser draftParser,
            TripCriteriaValidator criteriaValidator,
            TripQueryPort tripQueryPort,
            Duration requestBudget,
            Clock clock,
            ExecutorService tripQueryExecutor) {
        this.requestLimiter = Objects.requireNonNull(requestLimiter, "requestLimiter must not be null");
        this.inputSanitizer = Objects.requireNonNull(inputSanitizer, "inputSanitizer must not be null");
        this.llmGateway = Objects.requireNonNull(llmGateway, "llmGateway must not be null");
        this.promptBuilder = Objects.requireNonNull(promptBuilder, "promptBuilder must not be null");
        this.draftParser = Objects.requireNonNull(draftParser, "draftParser must not be null");
        this.criteriaValidator = Objects.requireNonNull(criteriaValidator, "criteriaValidator must not be null");
        this.tripQueryPort = Objects.requireNonNull(tripQueryPort, "tripQueryPort must not be null");
        this.requestBudget = Objects.requireNonNull(requestBudget, "requestBudget must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.tripQueryExecutor = Objects.requireNonNull(tripQueryExecutor, "tripQueryExecutor must not be null");
    }

    public TripRecommendationOutcome recommend(String rawMessage, String principalKey) {
        return recommend(rawMessage, List.of(), principalKey);
    }

    public TripRecommendationOutcome recommend(
            String rawMessage,
            List<ConversationTurn> rawHistory,
            String principalKey) {
        String requestId = "req-" + UUID.randomUUID();
        Instant now = clock.instant();
        Instant deadline = now.plus(requestBudget);

        // 1. Shared P11/P12 application quota check (atomic 5/min per principal, 200/day Vietnam time).
        QuotaResult quota = requestLimiter.tryAcquire(principalKey, now);
        if (!quota.allowed()) {
            String message = quota.violatedLimit() == QuotaResult.LimitType.DAILY_DEMO
                    ? "Trợ lý AI đã chạm giới hạn yêu cầu trong ngày của hệ thống. Vui lòng thử lại vào ngày mai hoặc dùng tìm chuyến thủ công."
                    : "Bạn đã gửi quá số lượt yêu cầu cho phép trong 1 phút. Vui lòng chờ giây lát hoặc dùng tìm chuyến thủ công.";
            return new TripRecommendationOutcome.Fallback(
                    requestId,
                    429,
                    "AI_LIMIT_REACHED",
                    FallbackReason.LIMIT_REACHED,
                    message,
                    SUGGESTED_USE_CASE,
                    quota.retryAfterSeconds());
        }

        // 2. Sanitize input (block empty, too long, control chars, PII email/phone, injection).
        SafeInputResult sanitized = inputSanitizer.sanitizeOrReject(rawMessage);
        if (sanitized instanceof SafeInputResult.Rejected rejected) {
            return new TripRecommendationOutcome.Fallback(
                    requestId,
                    422,
                    "AI_UNSAFE_INPUT",
                    rejected.fallbackReason(),
                    unsafeInputMessage(rejected.rejectionCode()),
                    SUGGESTED_USE_CASE,
                    null);
        }
        SafeInputResult.Accepted accepted = (SafeInputResult.Accepted) sanitized;

        // 3. Load public Trip catalog (active Stops and active Vehicle types) within remaining deadline.
        TripSearchCatalog catalog;
        try {
            catalog = executeWithinDeadline(tripQueryPort::getSearchCatalog, deadline);
        } catch (DeadlineExceededException ex) {
            return timeoutFallback(requestId);
        } catch (TripQueryException ex) {
            if (isDeadlineExceeded(deadline)) {
                return timeoutFallback(requestId);
            }
            LOG.warn("Trip catalog read failed for requestId={}: code={}", requestId, ex.getCode());
            return tripDataUnavailableFallback(requestId);
        }

        if (isDeadlineExceeded(deadline)) {
            return timeoutFallback(requestId);
        }

        // 4. Ask Gemini (backend-only) to extract structured criteria draft with sanitized conversation history.
        LocalDate todayVietnam = clock.instant().atZone(VIETNAM_ZONE).toLocalDate();
        String systemInstruction = promptBuilder.buildSystemInstruction(catalog, todayVietnam);
        List<ConversationTurn> safeHistory = sanitizeHistory(rawHistory);
        TripCriteriaDraft draft;
        try {
            LlmGenerationResult llmResult = safeHistory.isEmpty()
                    ? llmGateway.generateText(systemInstruction, accepted.input(), deadline)
                    : llmGateway.generateText(systemInstruction, safeHistory, accepted.input(), deadline);
            draft = draftParser.parse(llmResult.text());
        } catch (AiProviderAccessException ex) {
            if (ex.errorCode() != AiAccessErrorCode.PROVIDER_QUOTA_EXCEEDED && isDeadlineExceeded(deadline)) {
                return timeoutFallback(requestId);
            }
            return mapProviderFailure(requestId, ex);
        }

        if (isDeadlineExceeded(deadline)) {
            return timeoutFallback(requestId);
        }

        // 5. Validate draft deterministically against operator-managed catalog & BR-P11-01.
        CriteriaValidationResult validation = criteriaValidator.validate(draft, catalog, todayVietnam);
        if (validation instanceof CriteriaValidationResult.ClarificationNeeded clarification) {
            return new TripRecommendationOutcome.Clarification(
                    requestId,
                    clarification.reason(),
                    clarification.message(),
                    clarification.understood(),
                    clarification.missingFields(),
                    clarification.invalidFields(),
                    SUGGESTED_USE_CASE);
        }

        CriteriaValidationResult.Valid valid = (CriteriaValidationResult.Valid) validation;

        // 6. Query real sellable trips from Trip & Operations via TripQueryPort (max 5) within remaining deadline.
        List<SellableTrip> trips;
        try {
            trips = executeWithinDeadline(
                    () -> tripQueryPort.findSellableTrips(valid.criteria(), MAX_RESULTS),
                    deadline);
        } catch (DeadlineExceededException ex) {
            return timeoutFallback(requestId);
        } catch (TripQueryException ex) {
            if (isDeadlineExceeded(deadline)) {
                return timeoutFallback(requestId);
            }
            return mapTripQueryFailure(requestId, ex, valid.summary());
        }

        if (isDeadlineExceeded(deadline)) {
            return timeoutFallback(requestId);
        }

        if (trips.isEmpty()) {
            return new TripRecommendationOutcome.Success(
                    requestId,
                    "Không có chuyến xe thật nào phù hợp với tiêu chí đã xác minh. Bạn có thể điều chỉnh yêu cầu hoặc dùng tìm chuyến thủ công.",
                    FallbackReason.NO_RESULT,
                    valid.summary(),
                    List.of(),
                    SUGGESTED_USE_CASE);
        }

        return new TripRecommendationOutcome.Success(
                requestId,
                "Tìm thấy " + trips.size() + " chuyến xe hiện hành phù hợp với tiêu chí của bạn.",
                null,
                valid.summary(),
                trips,
                null);
    }

    private List<ConversationTurn> sanitizeHistory(List<ConversationTurn> rawHistory) {
        if (rawHistory == null || rawHistory.isEmpty()) {
            return List.of();
        }
        List<ConversationTurn> sanitized = new ArrayList<>();
        for (ConversationTurn turn : rawHistory) {
            if (turn == null) {
                continue;
            }
            inputSanitizer.sanitizeHistoryTurn(turn.text(), ConversationTurn.MAX_TURN_LENGTH)
                    .ifPresent(clean -> sanitized.add(new ConversationTurn(turn.role(), clean)));
        }
        if (sanitized.size() > ConversationTurn.MAX_TURNS) {
            return List.copyOf(sanitized.subList(sanitized.size() - ConversationTurn.MAX_TURNS, sanitized.size()));
        }
        return List.copyOf(sanitized);
    }

    private <T> T executeWithinDeadline(Supplier<T> queryAction, Instant deadline) throws DeadlineExceededException {
        Duration remaining = Duration.between(clock.instant(), deadline);
        if (remaining.isNegative() || remaining.isZero()) {
            throw new DeadlineExceededException();
        }
        Future<T> future = tripQueryExecutor.submit(queryAction::get);
        try {
            return future.get(remaining.toNanos(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException ex) {
            future.cancel(true);
            throw new DeadlineExceededException();
        } catch (InterruptedException ex) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            if (isDeadlineExceeded(deadline)) {
                throw new DeadlineExceededException();
            }
            throw new TripQueryException(
                    TripQueryErrorCode.TRIP_DATA_UNAVAILABLE,
                    "Trip query was interrupted.",
                    ex);
        } catch (ExecutionException ex) {
            if (isDeadlineExceeded(deadline)) {
                throw new DeadlineExceededException();
            }
            Throwable cause = ex.getCause();
            if (cause instanceof TripQueryException tripQueryException) {
                throw tripQueryException;
            }
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new TripQueryException(
                    TripQueryErrorCode.TRIP_DATA_UNAVAILABLE,
                    "Trip query failed unexpectedly.",
                    cause);
        }
    }

    private boolean isDeadlineExceeded(Instant deadline) {
        return !clock.instant().isBefore(deadline);
    }

    private static final class DeadlineExceededException extends Exception {
    }

    private static TripRecommendationOutcome.Fallback mapProviderFailure(
            String requestId,
            AiProviderAccessException ex) {
        if (ex.errorCode() == AiAccessErrorCode.PROVIDER_QUOTA_EXCEEDED) {
            return new TripRecommendationOutcome.Fallback(
                    requestId,
                    429,
                    "AI_LIMIT_REACHED",
                    FallbackReason.LIMIT_REACHED,
                    "Trợ lý AI tạm chạm hạn mức dịch vụ. Vui lòng thử lại sau hoặc dùng tìm chuyến thủ công.",
                    SUGGESTED_USE_CASE,
                    null);
        }
        if (ex.errorCode() == AiAccessErrorCode.PROVIDER_TIMEOUT) {
            return timeoutFallback(requestId);
        }
        return new TripRecommendationOutcome.Fallback(
                requestId,
                503,
                "AI_SERVICE_UNAVAILABLE",
                FallbackReason.SERVICE_UNAVAILABLE,
                "Trợ lý AI tạm thời không khả dụng. Vui lòng thử lại sau hoặc dùng tìm chuyến thủ công.",
                SUGGESTED_USE_CASE,
                null);
    }

    private static TripRecommendationOutcome mapTripQueryFailure(
            String requestId,
            TripQueryException ex,
            CriteriaValidationResult.AppliedCriteriaSummary summary) {
        TripQueryErrorCode code = ex.getCode();
        if (code == TripQueryErrorCode.INVALID_SEARCH_CRITERIA
                || code == TripQueryErrorCode.INVALID_SEGMENT
                || code == TripQueryErrorCode.STOP_NOT_SERVED) {
            return new TripRecommendationOutcome.Clarification(
                    requestId,
                    FallbackReason.INVALID_CRITERIA,
                    "Tiêu chí tìm chuyến chưa hợp lệ với dữ liệu vận hành hiện hành. Vui lòng điều chỉnh điểm đón, điểm trả hoặc bộ lọc.",
                    new CriteriaValidationResult.UnderstoodCriteria(
                            summary.fromStopName(),
                            summary.toStopName(),
                            summary.boardingDate().toString(),
                            summary.earliestBoardingTime() != null ? summary.earliestBoardingTime().toString() : null,
                            summary.latestBoardingTime() != null ? summary.latestBoardingTime().toString() : null,
                            summary.maxFareAmountVnd(),
                            summary.vehicleType()),
                    List.of(),
                    List.of("criteria"),
                    SUGGESTED_USE_CASE);
        }
        if (code == TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE) {
            LOG.warn("Trip search candidates failed essential-data verification for requestId={}", requestId);
            return new TripRecommendationOutcome.Fallback(
                    requestId,
                    503,
                    "AI_SERVICE_UNAVAILABLE",
                    FallbackReason.SERVICE_UNAVAILABLE,
                    "Các chuyến phù hợp hiện thiếu dữ liệu vận hành thiết yếu để xác minh. Hệ thống không hiển thị gợi ý chưa xác thực; vui lòng thử lại sau hoặc dùng tìm chuyến thủ công.",
                    SUGGESTED_USE_CASE,
                    null);
        }
        LOG.warn("Trip search read failed for requestId={}: code={}", requestId, code);
        return tripDataUnavailableFallback(requestId);
    }

    private static TripRecommendationOutcome.Fallback tripDataUnavailableFallback(String requestId) {
        return new TripRecommendationOutcome.Fallback(
                requestId,
                503,
                "AI_SERVICE_UNAVAILABLE",
                FallbackReason.SERVICE_UNAVAILABLE,
                "Hiện không thể truy xuất dữ liệu chuyến xe để xác minh gợi ý. Vui lòng thử lại sau hoặc dùng tìm chuyến thủ công.",
                SUGGESTED_USE_CASE,
                null);
    }

    private static TripRecommendationOutcome.Fallback timeoutFallback(String requestId) {
        return new TripRecommendationOutcome.Fallback(
                requestId,
                503,
                "AI_TIMEOUT",
                FallbackReason.TIMEOUT,
                "Trợ lý AI phản hồi quá thời gian cho phép (10 giây). Vui lòng thử lại hoặc dùng tìm chuyến thủ công.",
                SUGGESTED_USE_CASE,
                null);
    }

    private static String unsafeInputMessage(String detailCode) {
        return switch (detailCode) {
            case "EMPTY_INPUT" -> "Vui lòng nhập mô tả hành trình bằng tiếng Việt trước khi gửi.";
            case "INPUT_TOO_LONG" -> "Yêu cầu vượt quá 500 ký tự. Vui lòng rút gọn mô tả hành trình.";
            case "CONTAINS_EMAIL", "CONTAINS_PHONE_NUMBER" ->
                    "Không nhập email hoặc số điện thoại vào trợ lý AI để bảo vệ thông tin cá nhân. Vui lòng xóa thông tin liên hệ và gửi lại.";
            default -> "Nội dung yêu cầu không hợp lệ hoặc không an toàn. Vui lòng mô tả lại hành trình hoặc dùng tìm chuyến thủ công.";
        };
    }
}
