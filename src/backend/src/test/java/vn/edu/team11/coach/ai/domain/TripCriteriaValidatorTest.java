package vn.edu.team11.coach.ai.domain;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import vn.edu.team11.coach.ai.domain.CriteriaValidationResult.ClarificationNeeded;
import vn.edu.team11.coach.ai.domain.CriteriaValidationResult.Valid;
import vn.edu.team11.coach.trip.contract.TripSearchCatalog;

import static org.assertj.core.api.Assertions.assertThat;

class TripCriteriaValidatorTest {
    private static final UUID STOP_A = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID STOP_B = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID STOP_C = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 20);

    private final TripCriteriaValidator validator = new TripCriteriaValidator();
    private final TripSearchCatalog catalog = new TripSearchCatalog(
            List.of(
                    new TripSearchCatalog.Stop(STOP_A, "Bến xe Miền Đông"),
                    new TripSearchCatalog.Stop(STOP_B, "Bến xe Đà Lạt"),
                    new TripSearchCatalog.Stop(STOP_C, "Bến xe Nha Trang")),
            List.of("Ghế ngồi", "Giường nằm", "Limousine"));

    @Test
    void validatesCompleteVietnameseCriteriaWithDiacriticInsensitiveMatching() {
        TripCriteriaDraft draft = new TripCriteriaDraft(
                "vi",
                "RECOMMEND_TRIP",
                "ben xe mien dong",
                "Da Lat",
                "2026-11-21",
                "06:00",
                "12:00",
                350_000L,
                "giuong nam",
                List.of(),
                null);

        CriteriaValidationResult result = validator.validate(draft, catalog, TODAY);
        assertThat(result).isInstanceOf(Valid.class);
        Valid valid = (Valid) result;
        assertThat(valid.criteria().fromStopId()).isEqualTo(STOP_A);
        assertThat(valid.criteria().toStopId()).isEqualTo(STOP_B);
        assertThat(valid.criteria().boardingDate()).isEqualTo(LocalDate.of(2026, 11, 21));
        assertThat(valid.criteria().earliestBoardingTime()).isEqualTo(LocalTime.of(6, 0));
        assertThat(valid.criteria().latestBoardingTime()).isEqualTo(LocalTime.of(12, 0));
        assertThat(valid.criteria().maxFareAmountVnd()).isEqualTo(350_000L);
        assertThat(valid.criteria().vehicleType()).isEqualTo("Giường nằm");
    }

    @Test
    void asksClarificationWhenRequiredFieldsMissingAndShowsUnderstoodCriteria() {
        TripCriteriaDraft draft = new TripCriteriaDraft(
                "vi",
                "RECOMMEND_TRIP",
                "Bến xe Miền Đông",
                null,
                null,
                null,
                null,
                300_000L,
                null,
                List.of(),
                null);

        CriteriaValidationResult result = validator.validate(draft, catalog, TODAY);
        assertThat(result).isInstanceOf(ClarificationNeeded.class);
        ClarificationNeeded clarification = (ClarificationNeeded) result;
        assertThat(clarification.reason()).isEqualTo(FallbackReason.INVALID_CRITERIA);
        assertThat(clarification.missingFields()).containsExactly("toStop", "boardingDate");
        assertThat(clarification.understood().fromStopName()).isEqualTo("Bến xe Miền Đông");
        assertThat(clarification.understood().maxFareAmountVnd()).isEqualTo(300_000L);
    }

    @Test
    void rejectsNonVietnameseRequests() {
        TripCriteriaDraft draft = new TripCriteriaDraft(
                "other",
                "RECOMMEND_TRIP",
                "Bến xe Miền Đông",
                "Bến xe Đà Lạt",
                "2026-11-21",
                null,
                null,
                null,
                null,
                List.of(),
                null);

        CriteriaValidationResult result = validator.validate(draft, catalog, TODAY);
        assertThat(result).isInstanceOf(ClarificationNeeded.class);
        ClarificationNeeded clarification = (ClarificationNeeded) result;
        assertThat(clarification.reason()).isEqualTo(FallbackReason.UNSUPPORTED_LANGUAGE);
    }

    @Test
    void rejectsOutOfScopeBookingOrPrivateDataRequests() {
        TripCriteriaDraft draft = new TripCriteriaDraft(
                "vi",
                "OUT_OF_SCOPE_ACTION",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                List.of(),
                null);

        CriteriaValidationResult result = validator.validate(draft, catalog, TODAY);
        assertThat(result).isInstanceOf(ClarificationNeeded.class);
        ClarificationNeeded clarification = (ClarificationNeeded) result;
        assertThat(clarification.reason()).isEqualTo(FallbackReason.ACTION_NOT_ALLOWED);
    }

    @Test
    void rejectsPastDateInvertedTimeAndUnsupportedVehicleType() {
        TripCriteriaDraft draft = new TripCriteriaDraft(
                "vi",
                "RECOMMEND_TRIP",
                "Bến xe Miền Đông",
                "Bến xe Đà Lạt",
                "2026-11-19",
                "18:00",
                "08:00",
                -10_000L,
                "Xe hai tầng VIP",
                List.of(),
                null);

        CriteriaValidationResult result = validator.validate(draft, catalog, TODAY);
        assertThat(result).isInstanceOf(ClarificationNeeded.class);
        ClarificationNeeded clarification = (ClarificationNeeded) result;
        assertThat(clarification.reason()).isEqualTo(FallbackReason.INVALID_CRITERIA);
        assertThat(clarification.invalidFields())
                .contains("boardingDate", "timeRange", "maxFareAmountVnd", "vehicleType");
    }

    @Test
    void rejectsUnsupportedExtraCriteria() {
        TripCriteriaDraft draft = new TripCriteriaDraft(
                "vi",
                "RECOMMEND_TRIP",
                "Bến xe Miền Đông",
                "Bến xe Đà Lạt",
                "2026-11-21",
                null,
                null,
                null,
                null,
                List.of("ghế gần cửa sổ"),
                null);

        CriteriaValidationResult result = validator.validate(draft, catalog, TODAY);
        assertThat(result).isInstanceOf(ClarificationNeeded.class);
        ClarificationNeeded clarification = (ClarificationNeeded) result;
        assertThat(clarification.reason()).isEqualTo(FallbackReason.INVALID_CRITERIA);
        assertThat(clarification.invalidFields()).contains("unsupportedCriteria");
        assertThat(clarification.message()).contains("ghế gần cửa sổ");
    }

    @Test
    void asksClarificationWhenIntentIsUnclearEvenIfAllFieldsArePresent() {
        TripCriteriaDraft draft = new TripCriteriaDraft(
                "vi",
                "UNCLEAR",
                "Bến xe Miền Đông",
                "Bến xe Đà Lạt",
                "2026-11-21",
                "06:00",
                "12:00",
                350_000L,
                "Giường nằm",
                List.of(),
                "Vui lòng xác nhận lại bạn muốn đi ngày 21/11 hay 22/11.");

        CriteriaValidationResult result = validator.validate(draft, catalog, TODAY);
        assertThat(result).isInstanceOf(ClarificationNeeded.class);
        ClarificationNeeded clarification = (ClarificationNeeded) result;
        assertThat(clarification.reason()).isEqualTo(FallbackReason.INVALID_CRITERIA);
        assertThat(clarification.invalidFields()).containsExactly("intent");
        assertThat(clarification.message()).contains("xác nhận lại");
        assertThat(clarification.understood().fromStopName()).isEqualTo("Bến xe Miền Đông");
        assertThat(clarification.understood().toStopName()).isEqualTo("Bến xe Đà Lạt");
        assertThat(clarification.understood().boardingDate()).isEqualTo("2026-11-21");
    }

    @Test
    void failsClosedWhenLanguageOrIntentIsMissing() {
        TripCriteriaDraft missingLanguage = new TripCriteriaDraft(
                null,
                "RECOMMEND_TRIP",
                "Bến xe Miền Đông",
                "Bến xe Đà Lạt",
                "2026-11-21",
                null,
                null,
                null,
                null,
                List.of(),
                null);
        CriteriaValidationResult langResult = validator.validate(missingLanguage, catalog, TODAY);
        assertThat(langResult).isInstanceOf(ClarificationNeeded.class);
        assertThat(((ClarificationNeeded) langResult).reason()).isEqualTo(FallbackReason.UNSUPPORTED_LANGUAGE);

        TripCriteriaDraft missingIntent = new TripCriteriaDraft(
                "vi",
                null,
                "Bến xe Miền Đông",
                "Bến xe Đà Lạt",
                "2026-11-21",
                null,
                null,
                null,
                null,
                List.of(),
                null);
        CriteriaValidationResult intentResult = validator.validate(missingIntent, catalog, TODAY);
        assertThat(intentResult).isInstanceOf(ClarificationNeeded.class);
        ClarificationNeeded clarification = (ClarificationNeeded) intentResult;
        assertThat(clarification.reason()).isEqualTo(FallbackReason.INVALID_CRITERIA);
        assertThat(clarification.invalidFields()).containsExactly("intent");
        assertThat(clarification.missingFields()).contains("intent");
    }
}
