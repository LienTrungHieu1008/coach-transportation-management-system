package vn.edu.team11.coach.ai.application;

import java.util.List;

import vn.edu.team11.coach.ai.domain.CriteriaValidationResult.AppliedCriteriaSummary;
import vn.edu.team11.coach.ai.domain.CriteriaValidationResult.UnderstoodCriteria;
import vn.edu.team11.coach.ai.domain.FallbackReason;
import vn.edu.team11.coach.trip.contract.SellableTrip;

public sealed interface TripRecommendationOutcome
        permits TripRecommendationOutcome.Success,
                TripRecommendationOutcome.Clarification,
                TripRecommendationOutcome.Fallback {

    String requestId();

    record Success(
            String requestId,
            String message,
            FallbackReason reason,
            AppliedCriteriaSummary appliedCriteria,
            List<SellableTrip> trips,
            String suggestedUseCase) implements TripRecommendationOutcome {
        public Success {
            trips = trips == null ? List.of() : List.copyOf(trips);
        }
    }

    record Clarification(
            String requestId,
            FallbackReason reason,
            String message,
            UnderstoodCriteria understoodCriteria,
            List<String> missingFields,
            List<String> invalidFields,
            String suggestedUseCase) implements TripRecommendationOutcome {
        public Clarification {
            missingFields = missingFields == null ? List.of() : List.copyOf(missingFields);
            invalidFields = invalidFields == null ? List.of() : List.copyOf(invalidFields);
        }
    }

    record Fallback(
            String requestId,
            int httpStatus,
            String code,
            FallbackReason reason,
            String message,
            String suggestedUseCase,
            Long retryAfterSeconds) implements TripRecommendationOutcome {
    }
}
