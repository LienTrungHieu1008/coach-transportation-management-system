package vn.edu.team11.coach.ai.domain;

import java.util.List;

public record TripCriteriaDraft(
        String language,
        String intent,
        String fromStopName,
        String toStopName,
        String boardingDate,
        String earliestBoardingTime,
        String latestBoardingTime,
        Long maxFareAmountVnd,
        String vehicleType,
        List<String> unsupportedCriteria,
        String clarificationNote) {

    public TripCriteriaDraft {
        language = normalizeText(language);
        intent = normalizeText(intent);
        fromStopName = normalizeText(fromStopName);
        toStopName = normalizeText(toStopName);
        boardingDate = normalizeText(boardingDate);
        earliestBoardingTime = normalizeText(earliestBoardingTime);
        latestBoardingTime = normalizeText(latestBoardingTime);
        vehicleType = normalizeText(vehicleType);
        unsupportedCriteria = unsupportedCriteria == null
                ? List.of()
                : unsupportedCriteria.stream()
                        .filter(item -> item != null && !item.isBlank())
                        .map(String::trim)
                        .distinct()
                        .toList();
        clarificationNote = normalizeText(clarificationNote);
    }

    private static String normalizeText(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
