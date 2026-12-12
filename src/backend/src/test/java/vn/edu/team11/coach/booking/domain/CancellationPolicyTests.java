package vn.edu.team11.coach.booking.domain;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class CancellationPolicyTests {
    @Test void roundsWholeFareHalfUpWithoutOverflow() {
        assertThat(CancellationPolicy.passengerRefund(300000)).isEqualTo(270000);
        assertThat(CancellationPolicy.passengerRefund(100005)).isEqualTo(90005);
        assertThat(CancellationPolicy.passengerRefund(0)).isZero();
        assertThat(CancellationPolicy.passengerRefund(Long.MAX_VALUE)).isEqualTo(8301034833169298226L);
        assertThatThrownBy(() -> CancellationPolicy.passengerRefund(-1)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void exactTwelveHoursIsEligibleButExactHoldExpiryIsNot() {
        Instant now = Instant.parse("2026-12-08T00:00:00Z");
        assertThat(CancellationPolicy.reasons(BookingStatus.Confirmed, now, now.plusSeconds(43200), false, now)).isEmpty();
        assertThat(CancellationPolicy.reasons(BookingStatus.Confirmed, now, now.plusSeconds(43199), true, now))
                .containsExactly("CANCELLATION_CUTOFF_PASSED", "TICKET_ALREADY_CHECKED_IN");
        assertThat(CancellationPolicy.reasons(BookingStatus.Pending, now, null, false, now)).containsExactly("BOOKING_EXPIRED");
    }
}
