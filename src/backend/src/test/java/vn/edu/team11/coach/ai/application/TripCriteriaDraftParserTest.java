package vn.edu.team11.coach.ai.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import vn.edu.team11.coach.ai.domain.TripCriteriaDraft;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TripCriteriaDraftParserTest {
    private final TripCriteriaDraftParser parser = new TripCriteriaDraftParser(new ObjectMapper());

    @Test
    void parsesValidIntegerAndNumericStringMaxFare() {
        TripCriteriaDraft fromInt = parser.parse("""
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"A","toStopName":"B","boardingDate":"2026-11-20","maxFareAmountVnd":350000}
                """);
        assertThat(fromInt.maxFareAmountVnd()).isEqualTo(350_000L);

        TripCriteriaDraft fromString = parser.parse("""
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"A","toStopName":"B","boardingDate":"2026-11-20","maxFareAmountVnd":"250000"}
                """);
        assertThat(fromString.maxFareAmountVnd()).isEqualTo(250_000L);

        TripCriteriaDraft fromNull = parser.parse("""
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"A","toStopName":"B","boardingDate":"2026-11-20","maxFareAmountVnd":null}
                """);
        assertThat(fromNull.maxFareAmountVnd()).isNull();
    }

    @Test
    void rejectsMalformedOrWrongTypeMaxFareInsteadOfSilentlyDroppingBudget() {
        String[] invalidPayloads = {
                """
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"A","toStopName":"B","boardingDate":"2026-11-20","maxFareAmountVnd":"350k"}
                """,
                """
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"A","toStopName":"B","boardingDate":"2026-11-20","maxFareAmountVnd":350000.5}
                """,
                """
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"A","toStopName":"B","boardingDate":"2026-11-20","maxFareAmountVnd":true}
                """,
                """
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"A","toStopName":"B","boardingDate":"2026-11-20","maxFareAmountVnd":{"max":350000}}
                """,
                """
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"A","toStopName":"B","boardingDate":"2026-11-20","maxFareAmountVnd":[350000]}
                """
        };

        for (String payload : invalidPayloads) {
            assertThatThrownBy(() -> parser.parse(payload))
                    .isInstanceOfSatisfying(AiProviderAccessException.class, ex -> {
                        assertThat(ex.errorCode()).isEqualTo(AiAccessErrorCode.PROVIDER_INVALID_RESPONSE);
                        assertThat(ex.upstreamStatus()).isEqualTo("INVALID_MAX_FARE_FORMAT");
                    });
        }
    }

    @Test
    void failsClosedWhenLanguageOrIntentIsMissingOrInvalid() {
        String[] badLanguagePayloads = {
                """
                {"intent":"RECOMMEND_TRIP","fromStopName":"A","toStopName":"B","boardingDate":"2026-11-20"}
                """,
                """
                {"language":null,"intent":"RECOMMEND_TRIP","fromStopName":"A","toStopName":"B","boardingDate":"2026-11-20"}
                """,
                """
                {"language":"en","intent":"RECOMMEND_TRIP","fromStopName":"A","toStopName":"B","boardingDate":"2026-11-20"}
                """
        };
        for (String payload : badLanguagePayloads) {
            assertThatThrownBy(() -> parser.parse(payload))
                    .isInstanceOfSatisfying(AiProviderAccessException.class, ex -> {
                        assertThat(ex.errorCode()).isEqualTo(AiAccessErrorCode.PROVIDER_INVALID_RESPONSE);
                        assertThat(ex.upstreamStatus()).isEqualTo("MISSING_OR_INVALID_LANGUAGE");
                    });
        }

        String[] badIntentPayloads = {
                """
                {"language":"vi","fromStopName":"A","toStopName":"B","boardingDate":"2026-11-20"}
                """,
                """
                {"language":"vi","intent":null,"fromStopName":"A","toStopName":"B","boardingDate":"2026-11-20"}
                """,
                """
                {"language":"vi","intent":"BOOK_NOW","fromStopName":"A","toStopName":"B","boardingDate":"2026-11-20"}
                """
        };
        for (String payload : badIntentPayloads) {
            assertThatThrownBy(() -> parser.parse(payload))
                    .isInstanceOfSatisfying(AiProviderAccessException.class, ex -> {
                        assertThat(ex.errorCode()).isEqualTo(AiAccessErrorCode.PROVIDER_INVALID_RESPONSE);
                        assertThat(ex.upstreamStatus()).isEqualTo("MISSING_OR_INVALID_INTENT");
                    });
        }
    }

    @Test
    void failsClosedWhenOptionalStringFieldsHaveWrongType() {
        String[] malformedOptionalPayloads = {
                """
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"A","toStopName":"B","boardingDate":"2026-11-20","earliestBoardingTime":8}
                """,
                """
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"A","toStopName":"B","boardingDate":"2026-11-20","latestBoardingTime":true}
                """,
                """
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"A","toStopName":"B","boardingDate":"2026-11-20","vehicleType":[]}
                """,
                """
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":123,"toStopName":"B","boardingDate":"2026-11-20"}
                """,
                """
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"A","toStopName":{},"boardingDate":"2026-11-20"}
                """,
                """
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"A","toStopName":"B","boardingDate":20261120}
                """,
                """
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"A","toStopName":"B","boardingDate":"2026-11-20","clarificationNote":["note"]}
                """
        };

        for (String payload : malformedOptionalPayloads) {
            assertThatThrownBy(() -> parser.parse(payload))
                    .isInstanceOfSatisfying(AiProviderAccessException.class, ex -> {
                        assertThat(ex.errorCode()).isEqualTo(AiAccessErrorCode.PROVIDER_INVALID_RESPONSE);
                        assertThat(ex.upstreamStatus()).isEqualTo("INVALID_FIELD_TYPE");
                    });
        }
    }

    @Test
    void failsClosedWhenUnsupportedCriteriaIsNotArrayOfStrings() {
        String[] malformedUnsupportedPayloads = {
                """
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"A","toStopName":"B","boardingDate":"2026-11-20","unsupportedCriteria":"wifi"}
                """,
                """
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"A","toStopName":"B","boardingDate":"2026-11-20","unsupportedCriteria":123}
                """,
                """
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"A","toStopName":"B","boardingDate":"2026-11-20","unsupportedCriteria":{"wifi":true}}
                """,
                """
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"A","toStopName":"B","boardingDate":"2026-11-20","unsupportedCriteria":[123]}
                """,
                """
                {"language":"vi","intent":"RECOMMEND_TRIP","fromStopName":"A","toStopName":"B","boardingDate":"2026-11-20","unsupportedCriteria":[null]}
                """
        };

        for (String payload : malformedUnsupportedPayloads) {
            assertThatThrownBy(() -> parser.parse(payload))
                    .isInstanceOfSatisfying(AiProviderAccessException.class, ex -> {
                        assertThat(ex.errorCode()).isEqualTo(AiAccessErrorCode.PROVIDER_INVALID_RESPONSE);
                        assertThat(ex.upstreamStatus()).isEqualTo("INVALID_UNSUPPORTED_CRITERIA_TYPE");
                    });
        }
    }
}
