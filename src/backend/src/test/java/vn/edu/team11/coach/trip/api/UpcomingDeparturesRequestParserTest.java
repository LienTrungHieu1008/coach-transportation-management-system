package vn.edu.team11.coach.trip.api;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.springframework.util.LinkedMultiValueMap;
import vn.edu.team11.coach.trip.application.UpcomingDeparturesException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UpcomingDeparturesRequestParserTest {
    private final UpcomingDeparturesRequestParser parser = new UpcomingDeparturesRequestParser();
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-06T17:00:00Z"), ZoneOffset.UTC);

    @Test void defaultDateUsesVietnamCalendarDay() {
        var result = parser.parse(new LinkedMultiValueMap<>(), clock);
        assertThat(result.fromDate()).isEqualTo(LocalDate.of(2026, 12, 7));
        assertThat(result.toDate()).isEqualTo(result.fromDate());
    }

    @Test void sevenDatesAcceptedAndEightRejected() {
        var params = new LinkedMultiValueMap<String, String>();
        params.add("fromDate", "2026-12-01"); params.add("toDate", "2026-12-07");
        assertThat(parser.parse(params, clock).toDate()).isEqualTo(LocalDate.of(2026, 12, 7));
        params.set("toDate", "2026-12-08");
        assertThatThrownBy(() -> parser.parse(params, clock)).isInstanceOfSatisfying(
                UpcomingDeparturesException.class, error -> assertThat(error.code()).isEqualTo("INVALID_DATE_RANGE"));
    }

    @Test void malformedDuplicateBlankUnknownAndHalfRangeAreRejected() {
        for (String key : new String[]{"fromDate", "toDate", "routeId", "status", "extra"}) {
            var params = new LinkedMultiValueMap<String, String>(); params.add(key, " ");
            assertThatThrownBy(() -> parser.parse(params, clock)).isInstanceOf(UpcomingDeparturesException.class);
        }
        var params = new LinkedMultiValueMap<String, String>();
        params.add("status", "Scheduled"); params.add("status", "Cancelled");
        assertThatThrownBy(() -> parser.parse(params, clock)).isInstanceOf(UpcomingDeparturesException.class);
    }

    @Test void invalidFormatsAndReversedRangeAreRejected() {
        for (var entry : java.util.Map.of("fromDate", "2026-2-01", "routeId", "not-a-uuid", "status", "scheduled").entrySet()) {
            var params = new LinkedMultiValueMap<String, String>(); params.add(entry.getKey(), entry.getValue());
            if (entry.getKey().equals("fromDate")) params.add("toDate", "2026-12-07");
            assertThatThrownBy(() -> parser.parse(params, clock)).isInstanceOfSatisfying(
                    UpcomingDeparturesException.class, error -> assertThat(error.code()).isEqualTo("INVALID_REQUEST"));
        }
        var params = new LinkedMultiValueMap<String, String>();
        params.add("fromDate", "2026-12-08"); params.add("toDate", "2026-12-07");
        assertThatThrownBy(() -> parser.parse(params, clock)).isInstanceOfSatisfying(
                UpcomingDeparturesException.class, error -> assertThat(error.code()).isEqualTo("INVALID_DATE_RANGE"));
    }
}
