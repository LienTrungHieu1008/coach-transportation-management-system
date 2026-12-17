package vn.edu.team11.coach.trip.infrastructure;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.team11.coach.trip.application.TripStatusChangeService.Change;
import vn.edu.team11.coach.trip.application.TripStatusChangeService.Snapshot;
import vn.edu.team11.coach.trip.application.TripStatusChangeService.Store;
import vn.edu.team11.coach.trip.contract.TripStatus;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class PostgresTripStatusStore implements Store {
    private final JdbcTemplate jdbc;

    public PostgresTripStatusStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Snapshot> lockForUpdate(UUID tripId, boolean readDepartureFacts) {
        return jdbc.query("""
                SELECT status FROM trip WHERE trip_id = ? FOR UPDATE
                """, (rs, row) -> TripStatus.valueOf(rs.getString("status")), tripId)
                .stream().findFirst().map(status -> readDepartureFacts && status == TripStatus.Scheduled
                        ? departureSnapshot(tripId, status) : new Snapshot(status, false, null));
    }

    private Snapshot departureSnapshot(UUID tripId, TripStatus status) {
        return jdbc.query("""
                SELECT r.is_active AND v.is_active AND s.is_active AS valid_assignment,
                       ts.planned_departure_time
                FROM trip t
                JOIN route r ON r.route_id = t.route_id
                JOIN vehicle v ON v.vehicle_id = t.vehicle_id
                JOIN route_stop rs ON rs.route_id = r.route_id AND rs.stop_order = 0
                JOIN stop s ON s.stop_id = rs.stop_id
                JOIN trip_stop ts ON ts.trip_id = t.trip_id AND ts.stop_id = s.stop_id
                WHERE t.trip_id = ?
                FOR SHARE OF r, v, rs, s, ts
                """, (rs, row) -> {
                    var departure = rs.getObject("planned_departure_time", OffsetDateTime.class);
                    return new Snapshot(status, rs.getBoolean("valid_assignment"),
                            departure == null ? null : departure.toInstant());
                }, tripId).stream().findFirst().orElseGet(() -> new Snapshot(status, false, null));
    }

    @Override
    public void updateStatus(UUID tripId, TripStatus status) {
        jdbc.update("UPDATE trip SET status = ? WHERE trip_id = ?", status.name(), tripId);
    }

    @Override
    public Optional<Change> findCancellation(UUID operationId) {
        return jdbc.query("""
                SELECT trip_id, staff_id, previous_status, next_status, changed_at, cancellation_reason
                FROM trip_status_history WHERE operation_id = ?
                """, (rs, row) -> new Change(rs.getObject("trip_id", UUID.class), rs.getObject("staff_id", UUID.class),
                TripStatus.valueOf(rs.getString("previous_status")), TripStatus.valueOf(rs.getString("next_status")),
                rs.getObject("changed_at", OffsetDateTime.class).toInstant(), rs.getString("cancellation_reason"),
                operationId), operationId).stream().findFirst();
    }

    @Override
    public boolean appendHistory(Change change) {
        return jdbc.update("""
                INSERT INTO trip_status_history (trip_id, staff_id, previous_status, next_status, changed_at, cancellation_reason, operation_id)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (operation_id) DO NOTHING
                """, change.tripId(), change.staffId(), change.previous().name(), change.next().name(),
                change.changedAt().atOffset(ZoneOffset.UTC), change.cancellationReason(), change.operationId()) == 1;
    }
}
