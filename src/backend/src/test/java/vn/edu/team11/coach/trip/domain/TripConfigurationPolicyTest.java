package vn.edu.team11.coach.trip.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vn.edu.team11.coach.trip.domain.TripConfigurationPolicy.Fare;
import vn.edu.team11.coach.trip.domain.TripConfigurationPolicy.Problem;
import vn.edu.team11.coach.trip.domain.TripConfigurationPolicy.Stop;

class TripConfigurationPolicyTest {
    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID C = UUID.fromString("00000000-0000-0000-0000-000000000003");
    private static final Instant START = Instant.parse("2026-12-20T00:00:00Z");
    private final TripConfigurationPolicy policy = new TripConfigurationPolicy();

    private List<Stop> stops() {
        return List.of(new Stop(A, 0, null, START),
                new Stop(B, 1, START.plusSeconds(3600), START.plusSeconds(3900)),
                new Stop(C, 2, START.plusSeconds(7200), null));
    }

    private List<Fare> fares() { return List.of(new Fare(A, B, 0), new Fare(B, C, 150_000)); }

    @Test void acceptsCompleteOvernightJourneyAndZeroFare() {
        assertThat(policy.validate(stops(), fares()).valid()).isTrue();
    }

    @Test void rejectsMissingAndNonconsecutiveFares() {
        assertThat(policy.validate(stops(), List.of(new Fare(A, C, 100))).problems())
                .containsExactly(Problem.LEG_FARE);
    }

    @Test void rejectsNegativeAndDuplicateFares() {
        assertThat(policy.validate(stops(), List.of(new Fare(A, B, -1),
                new Fare(A, B, 2), new Fare(B, C, 3))).problems()).contains(Problem.LEG_FARE);
    }

    @Test void rejectsMissingAndReversedTimes() {
        var missing = List.of(stops().get(0), new Stop(B, 1, null, START.plusSeconds(3900)), stops().get(2));
        var reversed = List.of(stops().get(0),
                new Stop(B, 1, START.minusSeconds(1), START.plusSeconds(3900)), stops().get(2));
        assertThat(policy.validate(missing, fares()).problems()).contains(Problem.STOP_TIME);
        assertThat(policy.validate(reversed, fares()).problems()).contains(Problem.STOP_TIME);
    }

    @Test void rejectsGapsAndRepeatedStops() {
        var gap = List.of(stops().get(0), new Stop(B, 2, stops().get(1).arrival(),
                stops().get(1).departure()), stops().get(2));
        var repeated = List.of(stops().get(0), new Stop(A, 1, stops().get(1).arrival(),
                stops().get(1).departure()), stops().get(2));
        assertThat(policy.validate(gap, fares()).problems()).contains(Problem.STOP_ORDER);
        assertThat(policy.validate(repeated, fares()).problems()).contains(Problem.STOP_ID);
    }

    @Test void requiresAtLeastTwoStops() {
        assertThat(policy.validate(List.of(stops().get(0)), fares()).problems())
                .containsExactly(Problem.STOP_ORDER);
    }

    @Test void rejectsFareOutsidePublicSafeIntegerAndSegmentOverflow() {
        long max = TripSearchPolicy.MAX_SAFE_INTEGER;
        assertThat(policy.validate(stops(), List.of(new Fare(A, B, max + 1), new Fare(B, C, 0))).problems())
                .contains(Problem.LEG_FARE);
        assertThat(policy.validate(stops(), List.of(new Fare(A, B, max), new Fare(B, C, 1))).problems())
                .contains(Problem.LEG_FARE);
    }
}
