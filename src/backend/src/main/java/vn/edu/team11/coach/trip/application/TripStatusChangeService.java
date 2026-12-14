package vn.edu.team11.coach.trip.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.team11.coach.trip.contract.BookingOperatorCancellationPort;
import vn.edu.team11.coach.trip.contract.BookingOperatorCancellationPort.OperatorCancellationContext;
import vn.edu.team11.coach.trip.contract.TripStatus;
import vn.edu.team11.coach.trip.domain.TripStatusPolicy;
import vn.edu.team11.coach.trip.domain.TripStatusPolicy.Decision;

@Service
public class TripStatusChangeService {
    private final Store store;
    private final Clock clock;
    private final BookingOperatorCancellationPort bookings;

    public TripStatusChangeService(Store store, @Qualifier("tripSearchClock") Clock clock,
                                   BookingOperatorCancellationPort bookings) {
        this.store = store;
        this.clock = clock;
        this.bookings = bookings;
    }

    @Transactional
    public Decision advance(UUID tripId, UUID staffId, TripStatus reviewed, TripStatus next, String cancellationReason, UUID operationId) {
        String reason = next == TripStatus.Cancelled && cancellationReason != null
                ? cancellationReason.strip() : null;
        var trip = store.lockForUpdate(tripId, next == TripStatus.Departed).orElseThrow(() -> new NoSuchElementException("Trip not found"));
        if (next == TripStatus.Cancelled) {
            Objects.requireNonNull(operationId, "Cancellation operation ID");
            var previous = store.findCancellation(operationId);
            if (previous.isPresent()) {
                var saved = previous.get();
                return saved.tripId().equals(tripId) && saved.staffId().equals(staffId)
                        && saved.previous() == reviewed && Objects.equals(saved.cancellationReason(), reason)
                        ? Decision.ALLOWED : Decision.OPERATION_CONFLICT;
            }
        }
        var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        var decision = TripStatusPolicy.evaluate(trip.status(), reviewed, next, trip.validAssignment(),
                trip.firstStopDeparture(), now, reason);
        if (decision == Decision.ALLOWED) {
            store.updateStatus(tripId, next);
            if (!store.appendHistory(new Change(tripId, staffId, trip.status(), next, now, reason, operationId))) {
                throw new OperationConflict();
            }
            if (next == TripStatus.Cancelled) {
                try {
                    bookings.cancelForOperator(tripId, operationId, new OperatorCancellationContext(staffId, reason), now);
                } catch (RuntimeException failure) {
                    throw new TripCancellationFailed(failure);
                }
            }
        }
        return decision;
    }

    public static final class OperationConflict extends RuntimeException { }

    public static final class TripCancellationFailed extends RuntimeException {
        public TripCancellationFailed(RuntimeException cause) {
            super(cause);
        }
    }

    public interface Store {
        Optional<Snapshot> lockForUpdate(UUID tripId, boolean readDepartureFacts);
        void updateStatus(UUID tripId, TripStatus status);
        Optional<Change> findCancellation(UUID operationId);
        boolean appendHistory(Change change);
    }

    public record Snapshot(TripStatus status, boolean validAssignment, Instant firstStopDeparture) { }
    public record Change(UUID tripId, UUID staffId, TripStatus previous, TripStatus next, Instant changedAt, String cancellationReason, UUID operationId) { }
}
