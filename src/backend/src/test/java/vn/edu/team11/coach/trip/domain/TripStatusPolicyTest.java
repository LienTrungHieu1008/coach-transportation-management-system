package vn.edu.team11.coach.trip.domain;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import vn.edu.team11.coach.trip.contract.TripStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static vn.edu.team11.coach.trip.contract.TripStatus.*;

class TripStatusPolicyTest {
    private static final Instant DEPARTURE = Instant.parse("2026-12-11T02:00:00Z");

    @ParameterizedTest
    @CsvSource({
        "Scheduled,Scheduled,false", "Scheduled,Departed,true",
        "Scheduled,Completed,false", "Scheduled,Cancelled,true",
        "Departed,Scheduled,false", "Departed,Departed,false",
        "Departed,Completed,true", "Departed,Cancelled,false",
        "Completed,Scheduled,false", "Completed,Departed,false",
        "Completed,Completed,false", "Completed,Cancelled,false",
        "Cancelled,Scheduled,false", "Cancelled,Departed,false",
        "Cancelled,Completed,false", "Cancelled,Cancelled,false"
    })
    void allowsOnlyTheThreeDocumentedTransitions(TripStatus current, TripStatus next, boolean allowed) {
        assertThat(TripStatusPolicy.evaluate(current, current, next, true, DEPARTURE, DEPARTURE, "Weather"))
                .isEqualTo(allowed ? TripStatusPolicy.Decision.ALLOWED : TripStatusPolicy.Decision.INVALID_TRANSITION);
    }

    @Test
    void staleReviewMustBeRefreshedEvenIfTheTransitionWouldOtherwiseBeValid() {
        assertThat(TripStatusPolicy.evaluate(Departed, Scheduled, Completed, true, DEPARTURE, DEPARTURE, null))
                .isEqualTo(TripStatusPolicy.Decision.STATUS_CHANGED);
    }

    @Test
    void departureRequiresValidAssignmentAndDepartureTime() {
        assertThat(TripStatusPolicy.evaluate(Scheduled, Scheduled, Departed, false, DEPARTURE, DEPARTURE, null))
                .isEqualTo(TripStatusPolicy.Decision.INVALID_DEPARTURE_DATA);
        assertThat(TripStatusPolicy.evaluate(Scheduled, Scheduled, Departed, true, null, DEPARTURE, null))
                .isEqualTo(TripStatusPolicy.Decision.INVALID_DEPARTURE_DATA);
        assertThat(TripStatusPolicy.evaluate(
                Scheduled, Scheduled, Departed, true, DEPARTURE, DEPARTURE.minusSeconds(1), null))
                .isEqualTo(TripStatusPolicy.Decision.DEPARTURE_TOO_EARLY);
        assertThat(TripStatusPolicy.evaluate(Scheduled, Scheduled, Departed, true, DEPARTURE, DEPARTURE, null))
                .isEqualTo(TripStatusPolicy.Decision.ALLOWED);
    }

    @Test
    void cancellationNeedsANonblankReasonButDoesNotDependOnDepartureData() {
        assertThat(TripStatusPolicy.evaluate(Scheduled, Scheduled, Cancelled, false, null, DEPARTURE, null))
                .isEqualTo(TripStatusPolicy.Decision.CANCELLATION_REASON_REQUIRED);
        assertThat(TripStatusPolicy.evaluate(Scheduled, Scheduled, Cancelled, false, null, DEPARTURE, " \t "))
                .isEqualTo(TripStatusPolicy.Decision.CANCELLATION_REASON_REQUIRED);
        assertThat(TripStatusPolicy.evaluate(Scheduled, Scheduled, Cancelled, false, null, DEPARTURE, "Weather"))
                .isEqualTo(TripStatusPolicy.Decision.ALLOWED);
    }
}
