package vn.edu.team11.coach.trip.application;

import java.time.Clock;
import java.time.Instant;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.team11.coach.trip.contract.TripStatus;
import vn.edu.team11.coach.trip.domain.TripStatusPolicy;
import vn.edu.team11.coach.trip.domain.TripStatusPolicy.Decision;

@Service
public class TripStatusChangeService {
    private final Store store;
    private final Clock clock;

    public TripStatusChangeService(Store store, @Qualifier("tripSearchClock") Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    @Transactional
    public Decision advance(UUID tripId, UUID staffId, TripStatus reviewed, TripStatus next) {
        if (next != TripStatus.Departed && next != TripStatus.Completed) {
            return Decision.INVALID_TRANSITION;
        }
        var trip = store.lockForUpdate(tripId).orElseThrow(() -> new NoSuchElementException("Trip not found"));
        var now = clock.instant();
        var decision = TripStatusPolicy.evaluate(trip.status(), reviewed, next, trip.validAssignment(),
                trip.firstStopDeparture(), now, null);
        if (decision == Decision.ALLOWED) {
            store.updateStatus(tripId, next);
            store.appendHistory(new Change(tripId, staffId, trip.status(), next, now));
        }
        return decision;
    }

    public interface Store {
        Optional<Snapshot> lockForUpdate(UUID tripId);
        void updateStatus(UUID tripId, TripStatus status);
        void appendHistory(Change change);
    }

    public record Snapshot(TripStatus status, boolean validAssignment, Instant firstStopDeparture) { }
    public record Change(UUID tripId, UUID staffId, TripStatus previous, TripStatus next, Instant changedAt) { }
}
