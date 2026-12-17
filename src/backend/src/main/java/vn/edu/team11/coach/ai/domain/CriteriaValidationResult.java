package vn.edu.team11.coach.ai.domain;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import vn.edu.team11.coach.trip.contract.TripSearchCriteria;

public sealed interface CriteriaValidationResult
        permits CriteriaValidationResult.Valid, CriteriaValidationResult.ClarificationNeeded {

    record Valid(TripSearchCriteria criteria, AppliedCriteriaSummary summary) implements CriteriaValidationResult {
    }

    record ClarificationNeeded(
            FallbackReason reason,
            String message,
            UnderstoodCriteria understood,
            List<String> missingFields,
            List<String> invalidFields) implements CriteriaValidationResult {

        public ClarificationNeeded {
            missingFields = missingFields == null ? List.of() : List.copyOf(missingFields);
            invalidFields = invalidFields == null ? List.of() : List.copyOf(invalidFields);
        }
    }

    record AppliedCriteriaSummary(
            UUID fromStopId,
            String fromStopName,
            UUID toStopId,
            String toStopName,
            LocalDate boardingDate,
            LocalTime earliestBoardingTime,
            LocalTime latestBoardingTime,
            Long maxFareAmountVnd,
            String vehicleType) {
    }

    record UnderstoodCriteria(
            String fromStopName,
            String toStopName,
            String boardingDate,
            String earliestBoardingTime,
            String latestBoardingTime,
            Long maxFareAmountVnd,
            String vehicleType) {
    }
}
