package vn.edu.team11.coach.booking.application;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Transaction contract agreed on PR #27: multi-statement reads (S02, first C01 call, A7) see one
 * coherent snapshot; the check-in write uses READ_COMMITTED with locking and C01 revalidation.
 */
class StaffOperationsTransactionTests {
    @Test
    void readFlowsUseReadOnlyRepeatableReadSnapshots() throws Exception {
        assertReadSnapshot(StaffLookupService.class.getMethod("lookup", StaffLookupKey.class)
                .getAnnotation(Transactional.class));
        assertReadSnapshot(TicketCheckInService.class.getMethod("validate", UUID.class, String.class)
                .getAnnotation(Transactional.class));
        assertReadSnapshot(TicketCheckInService.class.getMethod("ticketsOfBooking", UUID.class, String.class)
                .getAnnotation(Transactional.class));
    }

    @Test
    void checkInWriteUsesReadCommittedRequiredTransaction() throws Exception {
        var write = TicketCheckInService.class
                .getMethod("checkIn", UUID.class, String.class, UUID.class, UUID.class)
                .getAnnotation(Transactional.class);

        assertThat(write).isNotNull();
        assertThat(write.readOnly()).isFalse();
        assertThat(write.propagation()).isEqualTo(Propagation.REQUIRED);
        assertThat(write.isolation()).isEqualTo(Isolation.READ_COMMITTED);
    }

    private static void assertReadSnapshot(Transactional transaction) {
        assertThat(transaction).isNotNull();
        assertThat(transaction.readOnly()).isTrue();
        assertThat(transaction.isolation()).isEqualTo(Isolation.REPEATABLE_READ);
    }
}
