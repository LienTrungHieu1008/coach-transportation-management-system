package vn.edu.team11.coach.trip.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.springframework.dao.DataAccessException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import vn.edu.team11.coach.trip.contract.ExistingTripFacts;
import vn.edu.team11.coach.trip.contract.NewSaleTripFacts;
import vn.edu.team11.coach.trip.contract.SelectedSeatFacts;
import vn.edu.team11.coach.trip.contract.TripOperationsErrorCode;
import vn.edu.team11.coach.trip.contract.TripOperationsException;
import vn.edu.team11.coach.trip.contract.TripOperationsPort;
import vn.edu.team11.coach.trip.contract.TripStatus;
import vn.edu.team11.coach.trip.domain.TripSearchPolicy;

@Repository
public class PostgresTripOperationsAdapter implements TripOperationsPort {
    private static final Object LOCK_STATE_KEY = new Object();
    private final JdbcTemplate jdbc;

    public PostgresTripOperationsAdapter(JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public NewSaleTripFacts readNewSalePreview(UUID tripId, UUID fromStopId, UUID toStopId,
            List<UUID> selectedSeatIds, Instant asOf) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                || TransactionSynchronizationManager.getCurrentTransactionIsolationLevel() == null
                || TransactionSynchronizationManager.getCurrentTransactionIsolationLevel() != Isolation.REPEATABLE_READ.value()) {
            throw failure(TripOperationsErrorCode.INVALID_TRANSACTION, "REPEATABLE READ preview required");
        }
        try {
            String isolation = jdbc.queryForObject("SHOW transaction_isolation", String.class);
            Boolean readOnly = jdbc.queryForObject("SELECT current_setting('transaction_read_only')::boolean",
                    Boolean.class);
            if (!"repeatable read".equalsIgnoreCase(isolation) || !Boolean.TRUE.equals(readOnly)) {
                throw failure(TripOperationsErrorCode.INVALID_TRANSACTION,
                        "PostgreSQL REPEATABLE READ read-only transaction required");
            }
        } catch (DataAccessException ex) {
            throw unavailable(ex);
        }
        return saleFacts(trip(tripId), fromStopId, toStopId, selectedSeatIds, asOf);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID discoverAssignedVehicleId(UUID tripId) {
        writeTransaction();
        Objects.requireNonNull(tripId);
        return trip(tripId).vehicleId();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockVehicle(UUID vehicleId) {
        LockState state = writeTransaction();
        Objects.requireNonNull(vehicleId);
        if (state.vehicles.contains(vehicleId)) {
            return;
        }
        if (state.lastTrip != null || (state.lastVehicle != null
                && vehicleId.toString().compareTo(state.lastVehicle.toString()) < 0)) {
            throw failure(TripOperationsErrorCode.LOCK_ORDER_VIOLATION, "Vehicle lock order violated");
        }
        try {
            if (jdbc.query("SELECT vehicle_id FROM vehicle WHERE vehicle_id = ? FOR UPDATE",
                    (rs, row) -> rs.getObject(1, UUID.class), vehicleId).isEmpty()) {
                throw failure(TripOperationsErrorCode.VEHICLE_NOT_FOUND, "Vehicle not found");
            }
            state.vehicles.add(vehicleId);
            state.lastVehicle = vehicleId;
        } catch (DataAccessException ex) {
            throw unavailable(ex);
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockTrip(UUID tripId) {
        LockState state = writeTransaction();
        Objects.requireNonNull(tripId);
        if (state.trips.contains(tripId)) {
            return;
        }
        if (state.lastTrip != null && tripId.toString().compareTo(state.lastTrip.toString()) < 0) {
            throw failure(TripOperationsErrorCode.LOCK_ORDER_VIOLATION, "Trip lock order violated");
        }
        try {
            if (jdbc.query("SELECT trip_id FROM trip WHERE trip_id = ? FOR UPDATE",
                    (rs, row) -> rs.getObject(1, UUID.class), tripId).isEmpty()) {
                throw failure(TripOperationsErrorCode.TRIP_NOT_FOUND, "Trip not found");
            }
            state.trips.add(tripId);
            state.lastTrip = tripId;
        } catch (DataAccessException ex) {
            throw unavailable(ex);
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public NewSaleTripFacts verifyNewSaleAfterLocks(UUID tripId, UUID expectedVehicleId,
            UUID fromStopId, UUID toStopId, List<UUID> selectedSeatIds, Instant asOf) {
        LockState state = writeTransaction();
        Objects.requireNonNull(expectedVehicleId);
        Objects.requireNonNull(fromStopId);
        Objects.requireNonNull(toStopId);
        Objects.requireNonNull(selectedSeatIds);
        Objects.requireNonNull(asOf);
        if (!state.vehicles.contains(expectedVehicleId) || !state.trips.contains(tripId)) {
            throw failure(TripOperationsErrorCode.LOCK_ORDER_VIOLATION, "Vehicle and Trip must be locked first");
        }
        TripRow trip = trip(tripId); // separate READ COMMITTED statement after lock waits
        if (!trip.vehicleId().equals(expectedVehicleId)) {
            throw failure(TripOperationsErrorCode.STALE_DISCOVERY, "Vehicle assignment changed; retry whole transaction");
        }
        return saleFacts(trip, fromStopId, toStopId, selectedSeatIds, asOf);
    }

    private NewSaleTripFacts saleFacts(TripRow trip, UUID fromStopId, UUID toStopId,
            List<UUID> selectedSeatIds, Instant asOf) {
        UUID tripId = trip.id();
        UUID expectedVehicleId = trip.vehicleId();
        VehicleRow vehicle = vehicle(expectedVehicleId);
        if (!vehicle.active()) {
            throw failure(TripOperationsErrorCode.VEHICLE_INACTIVE_FOR_NEW_SALE, "Vehicle inactive");
        }
        List<StopRow> stops = stops(trip);
        if (stops.size() < 2 || stops.get(0).departure() == null) {
            throw failure(TripOperationsErrorCode.ESSENTIAL_DATA_INCOMPLETE, "Trip stops incomplete");
        }
        Instant cutoff = stops.get(0).departure().minusSeconds(1800);
        TripStatus status = status(trip.status());
        if (status != TripStatus.Scheduled || !asOf.isBefore(cutoff)) {
            throw failure(TripOperationsErrorCode.TRIP_NOT_OPEN_FOR_NEW_SALE, "Trip not open for new sale");
        }
        int from = index(stops, fromStopId);
        int to = index(stops, toStopId);
        if (from < 0 || to < 0 || !stops.get(from).active() || !stops.get(to).active()) {
            throw failure(TripOperationsErrorCode.STOP_NOT_SERVED, "Trip does not serve selected Stop");
        }
        if (to <= from) {
            throw failure(TripOperationsErrorCode.INVALID_SEGMENT, "Invalid Trip segment");
        }
        long fare = fare(tripId, stops, from, to);
        Map<UUID, String> seats = seats(expectedVehicleId);
        if (seats.size() != vehicle.capacity()) {
            throw failure(TripOperationsErrorCode.ESSENTIAL_DATA_INCOMPLETE, "Vehicle layout incomplete");
        }
        for (UUID seatId : selectedSeatIds) {
            if (seatId == null || !seats.containsKey(seatId)) {
                throw failure(TripOperationsErrorCode.SEAT_NOT_ON_ASSIGNED_VEHICLE,
                        "Selected seat is not on assigned Vehicle");
            }
        }
        List<SelectedSeatFacts> selectedSeats = selectedSeatIds.stream()
                .map(seatId -> new SelectedSeatFacts(seatId, seats.get(seatId))).toList();
        return new NewSaleTripFacts(tripId, expectedVehicleId, vehicle.layoutId(),
                fromStopId, toStopId, from, to, selectedSeatIds, status, cutoff, fare, asOf,
                stops.get(from).departure(), stops.get(to).arrival(), selectedSeats);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public ExistingTripFacts readExistingBookingTripAfterLock(UUID tripId, Instant asOf) {
        LockState state = writeTransaction();
        Objects.requireNonNull(asOf);
        if (!state.trips.contains(tripId)) {
            throw failure(TripOperationsErrorCode.LOCK_ORDER_VIOLATION, "Trip must be locked first");
        }
        TripRow trip = trip(tripId);
        List<ExistingTripFacts.Stop> journey = stops(trip).stream()
                .map(stop -> new ExistingTripFacts.Stop(stop.id(), stop.index(), stop.name(),
                        stop.arrival(), stop.departure())).toList();
        return new ExistingTripFacts(tripId, trip.vehicleId(), status(trip.status()), journey, asOf);
    }

    private LockState writeTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw failure(TripOperationsErrorCode.INVALID_TRANSACTION, "Active write transaction required");
        }
        try {
            String isolation = jdbc.queryForObject("SHOW transaction_isolation", String.class);
            Boolean readOnly = jdbc.queryForObject("SELECT current_setting('transaction_read_only')::boolean",
                    Boolean.class);
            if (!"read committed".equalsIgnoreCase(isolation) || Boolean.TRUE.equals(readOnly)) {
                throw failure(TripOperationsErrorCode.INVALID_TRANSACTION,
                        "PostgreSQL READ COMMITTED write transaction required");
            }
        } catch (DataAccessException ex) {
            throw unavailable(ex);
        }
        LockState state = (LockState) TransactionSynchronizationManager.getResource(LOCK_STATE_KEY);
        if (state == null) {
            state = new LockState();
            TransactionSynchronizationManager.bindResource(LOCK_STATE_KEY, state);
            LockState transactionState = state;
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void suspend() {
                    TransactionSynchronizationManager.unbindResource(LOCK_STATE_KEY);
                }

                @Override public void resume() {
                    TransactionSynchronizationManager.bindResource(LOCK_STATE_KEY, transactionState);
                }

                @Override public void afterCompletion(int status) {
                    TransactionSynchronizationManager.unbindResource(LOCK_STATE_KEY);
                }
            });
        }
        return state;
    }

    private TripRow trip(UUID id) {
        Objects.requireNonNull(id);
        try {
            return jdbc.queryForObject("SELECT route_id, vehicle_id, status FROM trip WHERE trip_id = ?",
                    (rs, row) -> new TripRow(id, rs.getObject(1, UUID.class),
                            rs.getObject(2, UUID.class), rs.getString(3)), id);
        } catch (EmptyResultDataAccessException ex) {
            throw failure(TripOperationsErrorCode.TRIP_NOT_FOUND, "Trip not found");
        } catch (DataAccessException ex) { throw unavailable(ex); }
    }

    private VehicleRow vehicle(UUID id) {
        try {
            return jdbc.queryForObject("SELECT seat_layout_id, capacity, is_active FROM vehicle WHERE vehicle_id = ?",
                    (rs, row) -> new VehicleRow(rs.getObject(1, UUID.class), rs.getInt(2), rs.getBoolean(3)), id);
        } catch (EmptyResultDataAccessException ex) {
            throw failure(TripOperationsErrorCode.VEHICLE_NOT_FOUND, "Vehicle not found");
        } catch (DataAccessException ex) { throw unavailable(ex); }
    }

    private List<StopRow> stops(TripRow trip) {
        try {
            List<StopRow> rows = jdbc.query("""
                    SELECT ts.stop_id, rs.stop_order, s.stop_name, ts.planned_arrival_time,
                           ts.planned_departure_time, s.is_active
                    FROM trip_stop ts JOIN route_stop rs ON rs.route_id = ts.route_id
                        AND rs.stop_id = ts.stop_id
                    JOIN stop s ON s.stop_id = ts.stop_id
                    WHERE ts.trip_id = ? AND ts.route_id = ? ORDER BY rs.stop_order
                    """, (rs, row) -> new StopRow(rs.getObject(1, UUID.class), rs.getInt(2),
                            rs.getString(3), instant(rs, 4), instant(rs, 5), rs.getBoolean(6)),
                    trip.id(), trip.routeId());
            // Verify the complete ordered Route is represented by the Trip.
            Long count = jdbc.queryForObject("SELECT count(*) FROM route_stop WHERE route_id = ?",
                    Long.class, trip.routeId());
            if (count == null || rows.size() != count || rows.size() < 2) {
                throw failure(TripOperationsErrorCode.ESSENTIAL_DATA_INCOMPLETE, "Trip stops incomplete");
            }
            for (int i = 0; i < rows.size(); i++) {
                if (rows.get(i).index() != i) {
                    throw failure(TripOperationsErrorCode.ESSENTIAL_DATA_INCOMPLETE, "Trip stop order invalid");
                }
                StopRow current = rows.get(i);
                if (current.id() == null || current.name() == null || current.name().isBlank()) {
                    throw failure(TripOperationsErrorCode.ESSENTIAL_DATA_INCOMPLETE, "Trip stop data missing");
                }
                if ((i < rows.size() - 1 && current.departure() == null)
                        || (i > 0 && current.arrival() == null)) {
                    throw failure(TripOperationsErrorCode.ESSENTIAL_DATA_INCOMPLETE, "Trip stop time missing");
                }
                if (current.arrival() != null && current.departure() != null
                        && current.departure().isBefore(current.arrival())) {
                    throw failure(TripOperationsErrorCode.ESSENTIAL_DATA_INCOMPLETE, "Trip stop times invalid");
                }
                if (i > 0) {
                    StopRow previous = rows.get(i - 1);
                    if (!current.arrival().isAfter(previous.departure())) {
                        throw failure(TripOperationsErrorCode.ESSENTIAL_DATA_INCOMPLETE, "Trip stop times invalid");
                    }
                }
            }
            return rows;
        } catch (DataAccessException ex) { throw unavailable(ex); }
    }

    private long fare(UUID tripId, List<StopRow> stops, int from, int to) {
        long total = 0;
        try {
            for (int i = 0; i < stops.size() - 1; i++) {
                Long leg = jdbc.query("""
                        SELECT fare_amount_vnd FROM leg_fare
                        WHERE trip_id = ? AND from_stop_id = ? AND to_stop_id = ?
                        """, rs -> rs.next() ? rs.getLong(1) : null,
                        tripId, stops.get(i).id(), stops.get(i + 1).id());
                if (leg == null || leg < 0 || leg > TripSearchPolicy.MAX_SAFE_INTEGER) {
                    throw failure(TripOperationsErrorCode.ESSENTIAL_DATA_INCOMPLETE, "Trip leg fare is invalid");
                }
                if (i >= from && i < to) {
                    if (total > TripSearchPolicy.MAX_SAFE_INTEGER - leg) {
                        throw failure(TripOperationsErrorCode.ESSENTIAL_DATA_INCOMPLETE,
                                "Trip segment fare exceeds safe integer range");
                    }
                    total += leg;
                }
            }
        } catch (DataAccessException ex) { throw unavailable(ex); }
        return total;
    }

    private Map<UUID, String> seats(UUID vehicleId) {
        try {
            return jdbc.query("SELECT physical_seat_id, seat_code FROM physical_seat WHERE vehicle_id = ?",
                    rs -> {
                        Map<UUID, String> rows = new HashMap<>();
                        while (rs.next()) {
                            rows.put(rs.getObject(1, UUID.class), rs.getString(2));
                        }
                        return rows;
                    }, vehicleId);
        } catch (DataAccessException ex) { throw unavailable(ex); }
    }

    private static int index(List<StopRow> stops, UUID id) {
        for (StopRow stop : stops) if (stop.id().equals(id)) return stop.index();
        return -1;
    }

    private static Instant instant(ResultSet rs, int column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static TripStatus status(String value) {
        try { return TripStatus.valueOf(value); }
        catch (IllegalArgumentException | NullPointerException ex) {
            throw new TripOperationsException(TripOperationsErrorCode.ESSENTIAL_DATA_INCOMPLETE,
                    "Invalid Trip status", ex);
        }
    }

    private static TripOperationsException failure(TripOperationsErrorCode code, String message) {
        return new TripOperationsException(code, message);
    }

    private static TripOperationsException unavailable(Throwable cause) {
        return new TripOperationsException(TripOperationsErrorCode.TRIP_DATA_UNAVAILABLE,
                "Unable to verify Trip data", cause);
    }

    private record TripRow(UUID id, UUID routeId, UUID vehicleId, String status) { }
    private record VehicleRow(UUID layoutId, int capacity, boolean active) { }
    private record StopRow(UUID id, int index, String name, Instant arrival, Instant departure, boolean active) { }
    private static final class LockState {
        private UUID lastVehicle;
        private UUID lastTrip;
        private final Set<UUID> vehicles = new HashSet<>();
        private final Set<UUID> trips = new HashSet<>();
    }
}
