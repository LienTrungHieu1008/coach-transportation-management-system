package vn.edu.team11.coach.trip.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class A03LockOrderTest {
    @Test void usesCanonicalUuidStringsAcrossTheSignedBoundary() {
        UUID canonicalFirst = UUID.fromString("7fffffff-0000-4000-8000-000000000002");
        UUID canonicalSecond = UUID.fromString("80000000-0000-4000-8000-000000000001");
        assertThat(canonicalSecond.compareTo(canonicalFirst)).isLessThan(0);
        assertThat(A03ManagementService.sortedIds(canonicalSecond, canonicalFirst))
                .isEqualTo(List.of(canonicalFirst, canonicalSecond));
        assertThat(A03ManagementService.canonicalIds(List.of(canonicalSecond, canonicalFirst, canonicalSecond)))
                .isEqualTo(List.of(canonicalFirst, canonicalSecond));
    }
}
