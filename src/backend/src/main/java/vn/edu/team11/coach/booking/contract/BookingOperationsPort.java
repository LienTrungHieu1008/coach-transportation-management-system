package vn.edu.team11.coach.booking.contract;

import java.util.UUID;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

public interface BookingOperationsPort {
    /** Caller locks and cancels a Scheduled Trip in the same write transaction before invoking this hook. */
    @Transactional(propagation = Propagation.MANDATORY)
    OperatorCancellationResult cancelForOperatorTripCancellation(UUID tripId, String reason, OperatorRequester requester);

    /** Provisional consumer context, built by a trusted backend adapter, never deserialized from browser input. */
    record OperatorRequester(UUID accountId, String role, boolean authenticated) {}
    record OperatorCancellationResult(UUID tripId, int bookingsCancelled, int ticketsCancelled, int allocationsReleased) {}
}
