
package vn.edu.team11.coach.trip.infrastructure;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DataAccessException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import vn.edu.team11.coach.trip.contract.LayoutSeat;
import vn.edu.team11.coach.trip.contract.OperationalTripFacts;
import vn.edu.team11.coach.trip.contract.SeatLayout;
import vn.edu.team11.coach.trip.contract.TripHistoryFacts;
import vn.edu.team11.coach.trip.contract.TripHistoryKey;
import vn.edu.team11.coach.trip.contract.TripQueryErrorCode;
import vn.edu.team11.coach.trip.contract.TripQueryException;
import vn.edu.team11.coach.trip.contract.TripQueryPort;
import vn.edu.team11.coach.trip.contract.TripSeatFacts;
import vn.edu.team11.coach.trip.contract.TripStatus;
import vn.edu.team11.coach.trip.application.TripAiReadService;
import vn.edu.team11.coach.trip.contract.PublicTripFacts;
import vn.edu.team11.coach.trip.contract.SellableTrip;
import vn.edu.team11.coach.trip.contract.TripSearchCatalog;
import vn.edu.team11.coach.trip.contract.TripSearchCriteria;

@Repository
public class PostgresTripQueryAdapter implements TripQueryPort {

    private final JdbcTemplate jdbc;
    private final TripAiReadService aiReads;

    public PostgresTripQueryAdapter(JdbcTemplate jdbc, TripAiReadService aiReads) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.aiReads = Objects.requireNonNull(aiReads, "aiReads");
    }

    @Override
    public TripSearchCatalog getSearchCatalog() { return aiReads.getSearchCatalog(); }

    @Override
    public List<SellableTrip> findSellableTrips(TripSearchCriteria criteria, int limit) {
        return aiReads.findSellableTrips(criteria, limit);
    }

    @Override
    public List<SellableTrip> findUpcomingSellableTrips(UUID fromStopId, UUID toStopId, LocalDate boardingDate, int limit) {
        return aiReads.findUpcomingSellableTrips(fromStopId, toStopId, boardingDate, limit);
    }

    @Override
    public PublicTripFacts getPublicTripFacts(UUID tripId) { return aiReads.getPublicTripFacts(tripId); }

    @Override
    @Transactional(readOnly = true, propagation = Propagation.MANDATORY)
    public Map<TripHistoryKey, TripHistoryFacts> getHistoryFacts(List<TripHistoryKey> journeys) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalTransactionStateException("Trip history requires an existing read-only transaction");
        }
        List<TripHistoryKey> keys = journeys.stream().distinct().toList();
        if (keys.isEmpty()) {
            return Map.of();
        }

        try {
            return jdbc.query("""
                    SELECT t.trip_id, from_stop.stop_id AS from_stop_id, to_stop.stop_id AS to_stop_id,
                           r.route_name, from_stop.stop_name AS from_stop_name, to_stop.stop_name AS to_stop_name
                    FROM unnest(?::uuid[], ?::uuid[], ?::uuid[]) AS requested(trip_id, from_stop_id, to_stop_id)
                    JOIN trip t ON t.trip_id = requested.trip_id
                    JOIN route r ON r.route_id = t.route_id
                    JOIN trip_stop from_trip_stop ON from_trip_stop.trip_id = t.trip_id
                        AND from_trip_stop.route_id = r.route_id AND from_trip_stop.stop_id = requested.from_stop_id
                    JOIN trip_stop to_trip_stop ON to_trip_stop.trip_id = t.trip_id
                        AND to_trip_stop.route_id = r.route_id AND to_trip_stop.stop_id = requested.to_stop_id
                    JOIN route_stop from_route_stop ON from_route_stop.route_id = r.route_id
                        AND from_route_stop.stop_id = from_trip_stop.stop_id
                    JOIN route_stop to_route_stop ON to_route_stop.route_id = r.route_id
                        AND to_route_stop.stop_id = to_trip_stop.stop_id
                    JOIN stop from_stop ON from_stop.stop_id = from_trip_stop.stop_id
                    JOIN stop to_stop ON to_stop.stop_id = to_trip_stop.stop_id
                    WHERE from_route_stop.stop_order < to_route_stop.stop_order
                    """, rs -> {
                Map<TripHistoryKey, TripHistoryFacts> facts = new HashMap<>();
                while (rs.next()) {
                    var key = new TripHistoryKey(rs.getObject("trip_id", UUID.class),
                            rs.getObject("from_stop_id", UUID.class), rs.getObject("to_stop_id", UUID.class));
                    facts.put(key, new TripHistoryFacts(key, rs.getString("route_name"),
                            rs.getString("from_stop_name"), rs.getString("to_stop_name")));
                }
                return Map.copyOf(facts);
            }, new SqlArrayValue("uuid", keys.stream().map(TripHistoryKey::tripId).toArray()),
                    new SqlArrayValue("uuid", keys.stream().map(TripHistoryKey::fromStopId).toArray()),
                    new SqlArrayValue("uuid", keys.stream().map(TripHistoryKey::toStopId).toArray()));
        } catch (DataAccessException ex) {
            throw new TripQueryException(TripQueryErrorCode.TRIP_DATA_UNAVAILABLE,
                    "Unable to retrieve Trip history facts", ex);
        }
    }

    @Override
    @Transactional(readOnly = true, propagation = Propagation.MANDATORY)
    public OperationalTripFacts getOperationalTripFacts(UUID tripId) {
        Objects.requireNonNull(tripId, "tripId");
        OperationalTripFacts facts = getOperationalTripsFacts(List.of(tripId)).get(tripId);
        if (facts == null) {
            throw new TripQueryException(TripQueryErrorCode.TRIP_NOT_FOUND, "Trip not found");
        }
        return facts;
    }

    @Override
    @Transactional(readOnly = true, propagation = Propagation.MANDATORY)
    public Map<UUID, OperationalTripFacts> getOperationalTripsFacts(Collection<UUID> tripIds) {
        requireRepeatableReadTransactionContext();
        Objects.requireNonNull(tripIds, "tripIds");
        List<UUID> distinctIds = tripIds.stream()
                .peek(id -> Objects.requireNonNull(id, "tripId"))
                .distinct()
                .toList();
        if (distinctIds.isEmpty()) {
            return Map.of();
        }
        verifyPostgresRepeatableReadSnapshot();

        SqlArrayValue idArray = new SqlArrayValue("uuid", distinctIds.toArray());
        try {
            List<OperationalTripRow> trips = jdbc.query("""
                    SELECT t.trip_id, t.status,
                           (SELECT count(*) FROM route_stop rs WHERE rs.route_id = t.route_id) AS route_stop_count
                    FROM unnest(?::uuid[]) AS requested(trip_id)
                    JOIN trip t ON t.trip_id = requested.trip_id
                    """, (rs, rowNum) -> new OperationalTripRow(
                    rs.getObject("trip_id", UUID.class),
                    rs.getString("status"),
                    rs.getLong("route_stop_count")
            ), idArray);

            if (trips.isEmpty()) {
                return Map.of();
            }

            Map<UUID, List<OperationalStopRow>> stopsByTrip = new HashMap<>();
            jdbc.query("""
                    SELECT ts.trip_id, ts.stop_id, rs.stop_order, s.stop_name,
                           ts.planned_arrival_time, ts.planned_departure_time
                    FROM unnest(?::uuid[]) AS requested(trip_id)
                    JOIN trip t ON t.trip_id = requested.trip_id
                    JOIN trip_stop ts ON ts.trip_id = t.trip_id AND ts.route_id = t.route_id
                    JOIN route_stop rs ON rs.route_id = ts.route_id AND rs.stop_id = ts.stop_id
                    JOIN stop s ON s.stop_id = ts.stop_id
                    ORDER BY ts.trip_id, rs.stop_order
                    """, rs -> {
                UUID tripId = rs.getObject("trip_id", UUID.class);
                OffsetDateTime arrival = rs.getObject("planned_arrival_time", OffsetDateTime.class);
                OffsetDateTime departure = rs.getObject("planned_departure_time", OffsetDateTime.class);
                stopsByTrip.computeIfAbsent(tripId, ignored -> new ArrayList<>())
                        .add(new OperationalStopRow(
                                rs.getObject("stop_id", UUID.class),
                                rs.getInt("stop_order"),
                                rs.getString("stop_name"),
                                arrival == null ? null : arrival.toInstant(),
                                departure == null ? null : departure.toInstant()
                        ));
            }, idArray);

            Map<UUID, OperationalTripFacts> result = new HashMap<>();
            for (OperationalTripRow trip : trips) {
                TripStatus status;
                try {
                    status = TripStatus.valueOf(trip.status());
                } catch (IllegalArgumentException | NullPointerException ex) {
                    throw new TripQueryException(TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE,
                            "Invalid Trip status", ex);
                }
                List<OperationalStopRow> rows = stopsByTrip.getOrDefault(trip.tripId(), List.of());
                List<OperationalTripFacts.Stop> stops = validateAndBuildOperationalStops(
                        rows, trip.routeStopCount());
                result.put(trip.tripId(), new OperationalTripFacts(trip.tripId(), status, stops));
            }
            return Map.copyOf(result);
        } catch (DataAccessException ex) {
            throw new TripQueryException(TripQueryErrorCode.TRIP_DATA_UNAVAILABLE,
                    "Unable to retrieve operational Trip facts", ex);
        }
    }

    private static void requireRepeatableReadTransactionContext() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                || TransactionSynchronizationManager.getCurrentTransactionIsolationLevel() == null
                || TransactionSynchronizationManager.getCurrentTransactionIsolationLevel()
                        != Isolation.REPEATABLE_READ.value()) {
            throw new IllegalTransactionStateException(
                    "Operational Trip read requires an existing read-only REPEATABLE_READ transaction");
        }
    }

    private void verifyPostgresRepeatableReadSnapshot() {
        try {
            String isolation = jdbc.queryForObject("SHOW transaction_isolation", String.class);
            Boolean readOnly = jdbc.queryForObject("SELECT current_setting('transaction_read_only')::boolean",
                    Boolean.class);
            if (!"repeatable read".equalsIgnoreCase(isolation) || !Boolean.TRUE.equals(readOnly)) {
                throw new IllegalTransactionStateException(
                        "PostgreSQL REPEATABLE READ read-only transaction required");
            }
        } catch (DataAccessException ex) {
            throw new TripQueryException(TripQueryErrorCode.TRIP_DATA_UNAVAILABLE,
                    "Unable to verify PostgreSQL snapshot transaction", ex);
        }
    }

    private static List<OperationalTripFacts.Stop> validateAndBuildOperationalStops(
            List<OperationalStopRow> rows, long expectedRouteStopCount) {
        if (rows.size() != expectedRouteStopCount || rows.size() < 2) {
            throw new TripQueryException(TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE,
                    "Trip stops incomplete");
        }
        List<OperationalTripFacts.Stop> stops = new ArrayList<>(rows.size());
        for (int i = 0; i < rows.size(); i++) {
            OperationalStopRow current = rows.get(i);
            if (current.stopId() == null) {
                throw new TripQueryException(TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE,
                        "Trip stop ID missing");
            }
            if (current.index() != i) {
                throw new TripQueryException(TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE,
                        "Trip stop order invalid");
            }
            if ((i < rows.size() - 1 && current.departure() == null)
                    || (i > 0 && current.arrival() == null)) {
                throw new TripQueryException(TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE,
                        "Trip stop time missing");
            }
            if (current.arrival() != null && current.departure() != null
                    && current.departure().isBefore(current.arrival())) {
                throw new TripQueryException(TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE,
                        "Trip stop times invalid");
            }
            if (i > 0) {
                OperationalStopRow previous = rows.get(i - 1);
                if (!current.arrival().isAfter(previous.departure())) {
                    throw new TripQueryException(TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE,
                            "Trip stop times invalid");
                }
            }
            if (current.name() == null || current.name().isBlank()) {
                throw new TripQueryException(TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE,
                        "Trip stop name missing");
            }
            stops.add(new OperationalTripFacts.Stop(
                    current.stopId(),
                    current.index(),
                    current.name(),
                    current.arrival(),
                    current.departure()
            ));
        }
        return stops;
    }

    @Override
    @Transactional(
            readOnly = true,
            propagation = Propagation.MANDATORY
    )
    public TripSeatFacts getSeatAvailabilityFacts(
            UUID tripId,
            UUID fromStopId,
            UUID toStopId,
            Instant asOf
    ) {
        Objects.requireNonNull(tripId, "tripId");
        Objects.requireNonNull(fromStopId, "fromStopId");
        Objects.requireNonNull(toStopId, "toStopId");
        Objects.requireNonNull(asOf, "asOf");
        TripRow trip;
        try {
            trip = jdbc.queryForObject(
                    """
                    SELECT trip_id, route_id, vehicle_id, status
                    FROM trip
                    WHERE trip_id = ?
                    """,
                    (rs, rowNum) -> new TripRow(
                            rs.getObject("trip_id", UUID.class),
                            rs.getObject("route_id", UUID.class),
                            rs.getObject("vehicle_id", UUID.class),
                            rs.getString("status")
                    ),
                    tripId
            );

        } catch (EmptyResultDataAccessException ex) {
            throw new TripQueryException(
                    TripQueryErrorCode.TRIP_NOT_FOUND,
                    "Trip not found"
            );

        } catch (DataAccessException ex) {
            throw new TripQueryException(
                    TripQueryErrorCode.TRIP_DATA_UNAVAILABLE,
                    "Unable to retrieve Trip data",
                    ex
            );
        }


        List<TripStopRow> tripStops;
        try {
        tripStops = jdbc.query(
                """
                SELECT
                        ts.stop_id,
                        rs.stop_order,
                        ts.planned_arrival_time,
                        ts.planned_departure_time
                FROM trip_stop ts
                JOIN route_stop rs
                ON rs.route_id = ts.route_id
                AND rs.stop_id = ts.stop_id
                WHERE ts.trip_id = ?
                AND ts.route_id = ?
                ORDER BY rs.stop_order
                """,
                (rs, rowNum) -> new TripStopRow(
                        rs.getObject("stop_id", UUID.class),
                        rs.getInt("stop_order"),
                        rs.getObject(
                                "planned_arrival_time",
                                OffsetDateTime.class
                        ) == null
                                ? null
                                : rs.getObject(
                                        "planned_arrival_time",
                                        OffsetDateTime.class
                                ).toInstant(),
                        rs.getObject(
                                "planned_departure_time",
                                OffsetDateTime.class
                        ) == null
                                ? null
                                : rs.getObject(
                                        "planned_departure_time",
                                        OffsetDateTime.class
                                ).toInstant()
                ),
                tripId,
                trip.routeId()
        );
        } catch (DataAccessException ex) {
        throw new TripQueryException(
                TripQueryErrorCode.TRIP_DATA_UNAVAILABLE,
                "Unable to retrieve Trip stops",
                ex
        );
        }

        Long routeStopCount;

        try {
        routeStopCount = jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM route_stop
                WHERE route_id = ?
                """,
                Long.class,
                trip.routeId()
        );
        } catch (DataAccessException ex) {
        throw new TripQueryException(
                TripQueryErrorCode.TRIP_DATA_UNAVAILABLE,
                "Unable to verify Route stops",
                ex
        );
        }

        if (routeStopCount == null
                || routeStopCount < 2
                || routeStopCount != tripStops.size()) {
        throw new TripQueryException(
                TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE,
                "Trip does not contain all required Route stops"
        );
        }

        if (tripStops.size() < 2) {
        throw new TripQueryException(
                TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE,
                "Trip must contain at least two stops"
        );
        }

        for (int i = 0; i < tripStops.size(); i++) {
                TripStopRow stop = tripStops.get(i);
                if (stop.stopOrder() != i) {
                        throw new TripQueryException(
                                TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE,
                                "Trip stop order is incomplete or invalid"
                        );
                }
        }

        boolean fromServed;
        boolean toServed;

        try {
        fromServed = Boolean.TRUE.equals(jdbc.queryForObject(
                """
                SELECT EXISTS (
                        SELECT 1
                        FROM stop
                        WHERE stop_id = ?
                        AND is_active = TRUE
                )
                """,
                Boolean.class,
                fromStopId
        ));

        toServed = Boolean.TRUE.equals(jdbc.queryForObject(
                """
                SELECT EXISTS (
                        SELECT 1
                        FROM stop
                        WHERE stop_id = ?
                        AND is_active = TRUE
                )
                """,
                Boolean.class,
                toStopId
        ));
        } catch (DataAccessException ex) {
        throw new TripQueryException(
                TripQueryErrorCode.TRIP_DATA_UNAVAILABLE,
                "Unable to verify Stops",
                ex
        );
        }

        if (!fromServed || !toServed) {
        throw new TripQueryException(
                TripQueryErrorCode.STOP_NOT_SERVED,
                "One or both Stops are not served"
        );
        }

        Optional<TripStopRow> fromStop = tripStops.stream()
                .filter(stop -> stop.stopId().equals(fromStopId))
                .findFirst();

        Optional<TripStopRow> toStop = tripStops.stream()
                .filter(stop -> stop.stopId().equals(toStopId))
                .findFirst();

        if (fromStop.isEmpty() || toStop.isEmpty()
                || fromStop.get().stopOrder() >= toStop.get().stopOrder()) {
        throw new TripQueryException(
                TripQueryErrorCode.INVALID_SEGMENT,
                "Invalid Trip segment"
        );
        }


        for (int i = 0; i < tripStops.size(); i++) {
        TripStopRow current = tripStops.get(i);

        if (i == 0 && current.departureTime() == null) {
                throw new TripQueryException(
                        TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE,
                        "First Trip stop must have a departure time"
                );
        }

        if (i == tripStops.size() - 1
                && current.arrivalTime() == null) {
                throw new TripQueryException(
                        TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE,
                        "Last Trip stop must have an arrival time"
                );
        }

        if (i > 0) {
                TripStopRow previous = tripStops.get(i - 1);

                Instant previousTime = previous.departureTime() != null
                        ? previous.departureTime()
                        : previous.arrivalTime();

                Instant currentTime = current.arrivalTime() != null
                        ? current.arrivalTime()
                        : current.departureTime();

                if (previousTime == null || currentTime == null
                        || !currentTime.isAfter(previousTime)) {
                throw new TripQueryException(
                        TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE,
                        "Trip stop times are missing or not chronological"
                );
                }
        }
        }

        Instant bookingClosesAt = tripStops.get(0)
                .departureTime()
                .minusSeconds(30 * 60);

        TripStatus status;

        try {
        status = TripStatus.valueOf(trip.status());
        } catch (IllegalArgumentException | NullPointerException ex) {
        throw new TripQueryException(
                TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE,
                "Trip has an invalid status",
                ex
        );
        }

        if (status != TripStatus.Scheduled
                || !asOf.isBefore(bookingClosesAt)) {
        throw new TripQueryException(
                TripQueryErrorCode.TRIP_NOT_BOOKABLE,
                "Trip is not bookable"
        );
        }

        SeatLayout seatLayout;

        try {
        VehicleRow vehicle = jdbc.queryForObject(
                """
                SELECT seat_layout_id, capacity
                FROM vehicle
                WHERE vehicle_id = ?
                AND is_active = TRUE
                """,
                (rs, rowNum) -> new VehicleRow(
                        rs.getObject("seat_layout_id", UUID.class),
                        rs.getInt("capacity")
                ),
                trip.vehicleId()
        );

        if (vehicle == null) {
                throw new TripQueryException(
                        TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE,
                        "Vehicle configuration is missing"
                );
        }

        List<LayoutSeat> seats = jdbc.query(
                """
                SELECT
                        physical_seat_id,
                        seat_code,
                        deck,
                        seat_row,
                        seat_column
                FROM physical_seat
                WHERE vehicle_id = ?
                ORDER BY deck, seat_row, seat_column
                """,
                (rs, rowNum) -> new LayoutSeat(
                        rs.getObject("physical_seat_id", UUID.class),
                        rs.getString("seat_code"),
                        rs.getInt("deck"),
                        rs.getInt("seat_row"),
                        rs.getInt("seat_column")
                ),
                trip.vehicleId()
        );

        if (seats.size() != vehicle.capacity()) {
                throw new TripQueryException(
                        TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE,
                        "Vehicle seat count does not match capacity"
                );
        }

        seatLayout = new SeatLayout(
                vehicle.seatLayoutId(),
                seats
        );

        } catch (org.springframework.dao.EmptyResultDataAccessException ex) {
        throw new TripQueryException(
                TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE,
                "Vehicle configuration is missing",
                ex
        );

        } catch (DataAccessException ex) {
        throw new TripQueryException(
                TripQueryErrorCode.TRIP_DATA_UNAVAILABLE,
                "Unable to retrieve Vehicle seat layout",
                ex
        );

        } catch (IllegalArgumentException | NullPointerException ex) {
        throw new TripQueryException(
                TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE,
                "Vehicle seat layout is invalid",
                ex
        );
        }


        try {
        // Essential data is a property of the whole Trip, not only the requested Segment.
        for (int i = 0; i < tripStops.size() - 1; i++) {
                UUID legFrom = tripStops.get(i).stopId();
                UUID legTo = tripStops.get(i + 1).stopId();

                Long fare = jdbc.query(
                        """
                        SELECT fare_amount_vnd
                        FROM leg_fare
                        WHERE trip_id = ?
                        AND from_stop_id = ?
                        AND to_stop_id = ?
                        """,
                        rs -> rs.next()
                                ? rs.getLong("fare_amount_vnd")
                                : null,
                        tripId,
                        legFrom,
                        legTo
                );

                if (fare == null || fare < 0) {
                throw new TripQueryException(
                        TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE,
                        "Trip leg fare is missing or invalid"
                );
                }
        }

        } catch (DataAccessException ex) {
        throw new TripQueryException(
                TripQueryErrorCode.TRIP_DATA_UNAVAILABLE,
                "Unable to retrieve Trip leg fares",
                ex
        );
        }
        return new TripSeatFacts(
                trip.tripId(),
                fromStopId,
                toStopId,
                fromStop.get().stopOrder(),
                toStop.get().stopOrder(),
                status,
                bookingClosesAt,
                seatLayout,
                asOf
        );

    }

        private record TripRow(
                UUID tripId,
                UUID routeId,
                UUID vehicleId,
                String status
        ) {
        }

        private record TripStopRow(
                UUID stopId,
                int stopOrder,
                Instant arrivalTime,
                Instant departureTime
        ) {
        }

        private record VehicleRow(
                UUID seatLayoutId,
                int capacity
        ) {
        }

        private record OperationalTripRow(
                UUID tripId,
                String status,
                long routeStopCount
        ) {
        }

        private record OperationalStopRow(
                UUID stopId,
                int index,
                String name,
                Instant arrival,
                Instant departure
        ) {
        }

}
