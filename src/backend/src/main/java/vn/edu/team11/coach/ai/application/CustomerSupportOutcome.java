package vn.edu.team11.coach.ai.application;

import java.util.Objects;

import vn.edu.team11.coach.ai.domain.FallbackReason;
import vn.edu.team11.coach.trip.contract.PublicTripFacts;

public sealed interface CustomerSupportOutcome
        permits CustomerSupportOutcome.Success,
                CustomerSupportOutcome.Clarification,
                CustomerSupportOutcome.Fallback {

    String requestId();

    record Success(
            String requestId,
            String sourceType,
            String sourceRef,
            String topic,
            String topicLabel,
            String answer,
            PublicTripFacts publicTripFacts,
            OwnedBookingFactsReader.OwnedBookingFacts bookingFacts,
            String suggestedUseCase) implements CustomerSupportOutcome {

        public Success {
            Objects.requireNonNull(requestId, "requestId must not be null");
            Objects.requireNonNull(sourceType, "sourceType must not be null");
            Objects.requireNonNull(sourceRef, "sourceRef must not be null");
            Objects.requireNonNull(answer, "answer must not be null");
        }
    }

    record Clarification(
            String requestId,
            FallbackReason reason,
            String sourceType,
            String sourceRef,
            String message,
            String understoodSummary,
            String missingReferenceType,
            String suggestedUseCase) implements CustomerSupportOutcome {

        public Clarification {
            Objects.requireNonNull(requestId, "requestId must not be null");
            Objects.requireNonNull(reason, "reason must not be null");
            Objects.requireNonNull(sourceType, "sourceType must not be null");
            Objects.requireNonNull(sourceRef, "sourceRef must not be null");
            Objects.requireNonNull(message, "message must not be null");
        }
    }

    record Fallback(
            String requestId,
            int httpStatus,
            String code,
            FallbackReason reason,
            String sourceType,
            String sourceRef,
            String message,
            String suggestedUseCase,
            String contactChannel,
            Long retryAfterSeconds) implements CustomerSupportOutcome {

        public Fallback {
            Objects.requireNonNull(requestId, "requestId must not be null");
            Objects.requireNonNull(code, "code must not be null");
            Objects.requireNonNull(reason, "reason must not be null");
            Objects.requireNonNull(sourceType, "sourceType must not be null");
            Objects.requireNonNull(sourceRef, "sourceRef must not be null");
            Objects.requireNonNull(message, "message must not be null");
        }
    }
}
