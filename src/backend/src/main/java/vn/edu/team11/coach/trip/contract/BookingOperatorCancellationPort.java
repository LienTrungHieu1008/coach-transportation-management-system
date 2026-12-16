package vn.edu.team11.coach.trip.contract;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Booking-owned implementation; joins the Trip owner's S04 write transaction. */
public interface BookingOperatorCancellationPort {
    OperatorCancellationResult cancelForOperator(UUID tripId, UUID operationId,
            OperatorCancellationContext context, Instant asOf);

    /** Staff ID is resolved from the authenticated server context by the S04 caller. */
    record OperatorCancellationContext(UUID authenticatedStaffId, String reason) {
        public OperatorCancellationContext {
            Objects.requireNonNull(authenticatedStaffId);
            Objects.requireNonNull(reason);
            if (reason.isBlank()) {
                throw new IllegalArgumentException("Cancellation reason is blank");
            }
        }
    }

    record OperatorCancellationResult(long changedBookingCount, long invalidatedTicketCount,
            long releasedAllocationCount, long refundRequestCount) { }
}
