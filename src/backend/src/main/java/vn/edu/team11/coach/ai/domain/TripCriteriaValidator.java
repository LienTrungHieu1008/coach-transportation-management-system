package vn.edu.team11.coach.ai.domain;

import java.text.Normalizer;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

import vn.edu.team11.coach.ai.domain.CriteriaValidationResult.AppliedCriteriaSummary;
import vn.edu.team11.coach.ai.domain.CriteriaValidationResult.ClarificationNeeded;
import vn.edu.team11.coach.ai.domain.CriteriaValidationResult.UnderstoodCriteria;
import vn.edu.team11.coach.ai.domain.CriteriaValidationResult.Valid;
import vn.edu.team11.coach.trip.contract.TripSearchCatalog;
import vn.edu.team11.coach.trip.contract.TripSearchCriteria;

public final class TripCriteriaValidator {
    private static final Pattern DIACRITICS = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");
    private static final Pattern NON_ALNUM = Pattern.compile("[^\\p{Alnum}]+");

    public CriteriaValidationResult validate(
            TripCriteriaDraft draft,
            TripSearchCatalog catalog,
            LocalDate todayVietnam) {
        Objects.requireNonNull(draft, "draft must not be null");
        Objects.requireNonNull(catalog, "catalog must not be null");
        Objects.requireNonNull(todayVietnam, "todayVietnam must not be null");

        if ("OUT_OF_SCOPE_ACTION".equalsIgnoreCase(draft.intent())
                || "OUT_OF_SCOPE_PRIVATE_DATA".equalsIgnoreCase(draft.intent())) {
            return new ClarificationNeeded(
                    FallbackReason.ACTION_NOT_ALLOWED,
                    "Trợ lý gợi ý chuyến chỉ hỗ trợ tìm và gợi ý chuyến xe, không thực hiện đặt vé, giữ ghế, thanh toán, hủy vé hay tra cứu đặt chỗ cá nhân. Vui lòng sử dụng chức năng tương ứng trên hệ thống.",
                    understoodFromDraft(draft, null, null, null),
                    List.of(),
                    List.of());
        }

        if (draft.language() == null || !"vi".equalsIgnoreCase(draft.language())) {
            String message = draft.language() == null
                    ? "Chưa thể xác nhận ngôn ngữ tiếng Việt của yêu cầu. Vui lòng mô tả lại hành trình bằng tiếng Việt."
                    : "Trợ lý gợi ý chuyến hiện chỉ hỗ trợ yêu cầu bằng tiếng Việt. Vui lòng mô tả hành trình bằng tiếng Việt.";
            return new ClarificationNeeded(
                    FallbackReason.UNSUPPORTED_LANGUAGE,
                    message,
                    understoodFromDraft(draft, null, null, null),
                    draft.language() == null ? List.of("language") : List.of(),
                    List.of("language"));
        }

        StopMatch fromMatch = matchStop(draft.fromStopName(), catalog.stops());
        StopMatch toMatch = matchStop(draft.toStopName(), catalog.stops());
        String matchedVehicleType = matchVehicleType(draft.vehicleType(), catalog.vehicleTypes());

        UnderstoodCriteria understood = understoodFromDraft(
                draft,
                fromMatch.stop() != null ? fromMatch.stop().name() : null,
                toMatch.stop() != null ? toMatch.stop().name() : null,
                matchedVehicleType);

        if (draft.intent() == null
                || "UNCLEAR".equalsIgnoreCase(draft.intent())
                || !"RECOMMEND_TRIP".equalsIgnoreCase(draft.intent())) {
            List<String> unclearMissing = new ArrayList<>();
            if (draft.intent() == null) {
                unclearMissing.add("intent");
            }
            if (draft.fromStopName() == null) {
                unclearMissing.add("fromStop");
            }
            if (draft.toStopName() == null) {
                unclearMissing.add("toStop");
            }
            if (draft.boardingDate() == null) {
                unclearMissing.add("boardingDate");
            }
            String note = draft.clarificationNote() != null
                    ? draft.clarificationNote()
                    : "Yêu cầu chưa đủ rõ để xác minh tiêu chí tìm chuyến. Vui lòng nêu rõ điểm đón, điểm trả, ngày lên xe và các mong muốn cụ thể.";
            return new ClarificationNeeded(
                    FallbackReason.INVALID_CRITERIA,
                    note,
                    understood,
                    unclearMissing,
                    List.of("intent"));
        }

        if (!draft.unsupportedCriteria().isEmpty()) {
            return new ClarificationNeeded(
                    FallbackReason.INVALID_CRITERIA,
                    "Hệ thống chưa hỗ trợ tiêu chí lọc: " + String.join(", ", draft.unsupportedCriteria())
                            + ". Bạn có thể lọc theo điểm đón, điểm trả, ngày đi, khung giờ, ngân sách tối đa và loại xe.",
                    understood,
                    List.of(),
                    List.of("unsupportedCriteria"));
        }

        List<String> missingFields = new ArrayList<>();
        List<String> invalidFields = new ArrayList<>();
        List<String> messages = new ArrayList<>();

        if (draft.fromStopName() == null) {
            missingFields.add("fromStop");
        } else if (fromMatch.status() == MatchStatus.AMBIGUOUS) {
            invalidFields.add("fromStop");
            messages.add("Điểm đón \"" + draft.fromStopName() + "\" khớp nhiều điểm dừng ("
                    + String.join(", ", fromMatch.candidates()) + "), vui lòng nêu rõ hơn.");
        } else if (fromMatch.status() == MatchStatus.NOT_FOUND) {
            invalidFields.add("fromStop");
            messages.add("Điểm đón \"" + draft.fromStopName() + "\" không có trong danh mục điểm phục vụ hiện hành.");
        }

        if (draft.toStopName() == null) {
            missingFields.add("toStop");
        } else if (toMatch.status() == MatchStatus.AMBIGUOUS) {
            invalidFields.add("toStop");
            messages.add("Điểm trả \"" + draft.toStopName() + "\" khớp nhiều điểm dừng ("
                    + String.join(", ", toMatch.candidates()) + "), vui lòng nêu rõ hơn.");
        } else if (toMatch.status() == MatchStatus.NOT_FOUND) {
            invalidFields.add("toStop");
            messages.add("Điểm trả \"" + draft.toStopName() + "\" không có trong danh mục điểm phục vụ hiện hành.");
        }

        if (fromMatch.stop() != null && toMatch.stop() != null
                && fromMatch.stop().id().equals(toMatch.stop().id())) {
            invalidFields.add("segment");
            messages.add("Điểm đón và điểm trả phải khác nhau.");
        }

        LocalDate boardingDate = null;
        if (draft.boardingDate() == null) {
            missingFields.add("boardingDate");
        } else {
            try {
                boardingDate = LocalDate.parse(draft.boardingDate());
                if (boardingDate.isBefore(todayVietnam)) {
                    invalidFields.add("boardingDate");
                    messages.add("Ngày lên xe (" + boardingDate + ") không thể nằm trong quá khứ theo giờ Việt Nam.");
                }
            } catch (DateTimeParseException ex) {
                invalidFields.add("boardingDate");
                messages.add("Ngày lên xe chưa rõ định dạng hợp lệ (YYYY-MM-DD).");
            }
        }

        LocalTime earliestTime = null;
        if (draft.earliestBoardingTime() != null) {
            try {
                earliestTime = LocalTime.parse(draft.earliestBoardingTime());
            } catch (DateTimeParseException ex) {
                invalidFields.add("timeRange");
                messages.add("Giờ khởi hành sớm nhất chưa hợp lệ.");
            }
        }

        LocalTime latestTime = null;
        if (draft.latestBoardingTime() != null) {
            try {
                latestTime = LocalTime.parse(draft.latestBoardingTime());
            } catch (DateTimeParseException ex) {
                invalidFields.add("timeRange");
                messages.add("Giờ khởi hành muộn nhất chưa hợp lệ.");
            }
        }

        if (earliestTime != null && latestTime != null && earliestTime.isAfter(latestTime)) {
            invalidFields.add("timeRange");
            messages.add("Khung giờ mong muốn không hợp lệ (giờ bắt đầu muộn hơn giờ kết thúc).");
        }

        Long maxFare = draft.maxFareAmountVnd();
        if (maxFare != null && maxFare < 0) {
            invalidFields.add("maxFareAmountVnd");
            messages.add("Ngân sách tối đa phải là số tiền VND không âm.");
        }

        if (draft.vehicleType() != null && matchedVehicleType == null) {
            invalidFields.add("vehicleType");
            String supportedTypes = catalog.vehicleTypes().isEmpty()
                    ? "hiện chưa có loại xe hoạt động"
                    : "các loại xe hiện hỗ trợ: " + String.join(", ", catalog.vehicleTypes());
            messages.add("Loại xe \"" + draft.vehicleType() + "\" không được hỗ trợ (" + supportedTypes + ").");
        }

        if (!invalidFields.isEmpty() || !missingFields.isEmpty()) {
            String message = buildClarificationMessage(missingFields, messages);
            return new ClarificationNeeded(
                    FallbackReason.INVALID_CRITERIA,
                    message,
                    understood,
                    missingFields,
                    invalidFields);
        }

        TripSearchCatalog.Stop fromStop = fromMatch.stop();
        TripSearchCatalog.Stop toStop = toMatch.stop();
        TripSearchCriteria criteria = new TripSearchCriteria(
                fromStop.id(),
                toStop.id(),
                boardingDate,
                earliestTime,
                latestTime,
                maxFare,
                matchedVehicleType);
        AppliedCriteriaSummary summary = new AppliedCriteriaSummary(
                fromStop.id(),
                fromStop.name(),
                toStop.id(),
                toStop.name(),
                boardingDate,
                earliestTime,
                latestTime,
                maxFare,
                matchedVehicleType);
        return new Valid(criteria, summary);
    }

    private static String buildClarificationMessage(List<String> missingFields, List<String> invalidMessages) {
        List<String> parts = new ArrayList<>(invalidMessages);
        if (!missingFields.isEmpty()) {
            List<String> labels = new ArrayList<>();
            for (String field : missingFields) {
                switch (field) {
                    case "fromStop" -> labels.add("điểm đón");
                    case "toStop" -> labels.add("điểm trả");
                    case "boardingDate" -> labels.add("ngày lên xe");
                    default -> labels.add(field);
                }
            }
            parts.add("Vui lòng bổ sung thông tin bắt buộc còn thiếu: " + String.join(", ", labels) + ".");
        }
        return String.join(" ", parts);
    }

    private static UnderstoodCriteria understoodFromDraft(
            TripCriteriaDraft draft,
            String resolvedFromStop,
            String resolvedToStop,
            String resolvedVehicleType) {
        return new UnderstoodCriteria(
                resolvedFromStop != null ? resolvedFromStop : draft.fromStopName(),
                resolvedToStop != null ? resolvedToStop : draft.toStopName(),
                draft.boardingDate(),
                draft.earliestBoardingTime(),
                draft.latestBoardingTime(),
                draft.maxFareAmountVnd(),
                resolvedVehicleType != null ? resolvedVehicleType : draft.vehicleType());
    }

    private static StopMatch matchStop(String rawName, List<TripSearchCatalog.Stop> stops) {
        if (rawName == null || rawName.isBlank()) {
            return new StopMatch(MatchStatus.MISSING, null, List.of());
        }
        String normalizedInput = normalizeForMatch(rawName);
        if (normalizedInput.isEmpty()) {
            return new StopMatch(MatchStatus.NOT_FOUND, null, List.of());
        }

        List<TripSearchCatalog.Stop> exactMatches = new ArrayList<>();
        List<TripSearchCatalog.Stop> partialMatches = new ArrayList<>();
        for (TripSearchCatalog.Stop stop : stops) {
            String normalizedStop = normalizeForMatch(stop.name());
            if (normalizedStop.equals(normalizedInput)) {
                exactMatches.add(stop);
            } else if (normalizedStop.contains(normalizedInput) || normalizedInput.contains(normalizedStop)) {
                partialMatches.add(stop);
            }
        }

        if (exactMatches.size() == 1) {
            return new StopMatch(MatchStatus.MATCHED, exactMatches.get(0), List.of());
        }
        if (exactMatches.size() > 1) {
            return new StopMatch(
                    MatchStatus.AMBIGUOUS,
                    null,
                    exactMatches.stream().map(TripSearchCatalog.Stop::name).toList());
        }
        if (partialMatches.size() == 1) {
            return new StopMatch(MatchStatus.MATCHED, partialMatches.get(0), List.of());
        }
        if (partialMatches.size() > 1) {
            return new StopMatch(
                    MatchStatus.AMBIGUOUS,
                    null,
                    partialMatches.stream().map(TripSearchCatalog.Stop::name).toList());
        }
        return new StopMatch(MatchStatus.NOT_FOUND, null, List.of());
    }

    private static String matchVehicleType(String rawVehicleType, List<String> supportedTypes) {
        if (rawVehicleType == null || rawVehicleType.isBlank()) {
            return null;
        }
        String normalizedInput = normalizeForMatch(rawVehicleType);
        if (normalizedInput.isEmpty()) {
            return null;
        }

        List<String> exactMatches = new ArrayList<>();
        List<String> partialMatches = new ArrayList<>();
        for (String supported : supportedTypes) {
            String normalizedSupported = normalizeForMatch(supported);
            if (normalizedSupported.equals(normalizedInput)) {
                exactMatches.add(supported);
            } else if (normalizedSupported.contains(normalizedInput) || normalizedInput.contains(normalizedSupported)) {
                partialMatches.add(supported);
            }
        }

        if (exactMatches.size() == 1) {
            return exactMatches.get(0);
        }
        if (exactMatches.isEmpty() && partialMatches.size() == 1) {
            return partialMatches.get(0);
        }
        return null;
    }

    static String normalizeForMatch(String value) {
        if (value == null) {
            return "";
        }
        String decomposed = Normalizer.normalize(value, Normalizer.Form.NFD);
        String withoutDiacritics = DIACRITICS.matcher(decomposed).replaceAll("");
        String replacedD = withoutDiacritics.replace('đ', 'd').replace('Đ', 'D');
        return NON_ALNUM.matcher(replacedD.toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
    }

    private enum MatchStatus {
        MISSING,
        MATCHED,
        AMBIGUOUS,
        NOT_FOUND
    }

    private record StopMatch(MatchStatus status, TripSearchCatalog.Stop stop, List<String> candidates) {
    }
}
