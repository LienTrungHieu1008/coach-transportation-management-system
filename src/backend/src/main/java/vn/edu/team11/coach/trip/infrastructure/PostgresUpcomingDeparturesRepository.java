package vn.edu.team11.coach.trip.infrastructure;

import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.team11.coach.trip.application.UpcomingDeparturesException;
import vn.edu.team11.coach.trip.application.UpcomingDeparturesModels.Filters;
import vn.edu.team11.coach.trip.application.UpcomingDeparturesModels.Route;
import vn.edu.team11.coach.trip.application.UpcomingDeparturesModels.TripRow;
import vn.edu.team11.coach.trip.application.UpcomingDeparturesModels.Vehicle;
import vn.edu.team11.coach.trip.application.UpcomingDeparturesRepository;
import vn.edu.team11.coach.trip.contract.TripStatus;

@Repository
public class PostgresUpcomingDeparturesRepository implements UpcomingDeparturesRepository {
    private static final Logger LOG = LoggerFactory.getLogger(PostgresUpcomingDeparturesRepository.class);
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private final NamedParameterJdbcTemplate jdbc;

    public PostgresUpcomingDeparturesRepository(NamedParameterJdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    @Transactional(readOnly = true, propagation = Propagation.MANDATORY)
    public List<TripRow> load(Filters filters) {
        var params = new MapSqlParameterSource()
                .addValue("routeId", filters.routeId()).addValue("status", filters.status() == null ? null : filters.status().name())
                .addValue("start", Timestamp.from(filters.fromDate().atStartOfDay(ZONE).toInstant()))
                .addValue("end", Timestamp.from(filters.toDate().plusDays(1).atStartOfDay(ZONE).toInstant()));
        try {
            // Missing first-Stop facts have no trustworthy operational date. Fail for the
            // selected route/status across all dates, before applying the time interval.
            List<UUID> incomplete = jdbc.query("""
                    SELECT t.trip_id FROM trip t
                    LEFT JOIN route_stop first_stop ON first_stop.route_id = t.route_id AND first_stop.stop_order = 0
                    LEFT JOIN trip_stop first_time ON first_time.trip_id = t.trip_id AND first_time.stop_id = first_stop.stop_id
                    WHERE (CAST(:routeId AS UUID) IS NULL OR t.route_id = CAST(:routeId AS UUID))
                      AND (CAST(:status AS TEXT) IS NULL OR t.status = CAST(:status AS TEXT))
                      AND first_time.planned_departure_time IS NULL
                    ORDER BY t.trip_id LIMIT 1
                    """, params, (rs, n) -> rs.getObject("trip_id", UUID.class));
            if (!incomplete.isEmpty()) {
                LOG.error("Incomplete first-Stop departure for Trip {}", incomplete.getFirst());
                throw UpcomingDeparturesException.unavailable(new IllegalStateException("Incomplete first-Stop departure"));
            }
            return jdbc.query("""
                    SELECT t.trip_id, t.trip_code, r.route_id, r.route_code, r.route_name,
                           first_time.planned_departure_time, v.vehicle_id, v.vehicle_code, v.license_plate, t.status
                    FROM trip t JOIN route r ON r.route_id = t.route_id
                    JOIN route_stop first_stop ON first_stop.route_id = t.route_id AND first_stop.stop_order = 0
                    JOIN trip_stop first_time ON first_time.trip_id = t.trip_id AND first_time.stop_id = first_stop.stop_id
                    JOIN vehicle v ON v.vehicle_id = t.vehicle_id
                    WHERE (CAST(:routeId AS UUID) IS NULL OR t.route_id = CAST(:routeId AS UUID))
                      AND (CAST(:status AS TEXT) IS NULL OR t.status = CAST(:status AS TEXT))
                      AND first_time.planned_departure_time >= :start
                      AND first_time.planned_departure_time < :end
                    ORDER BY first_time.planned_departure_time ASC, t.trip_id ASC
                    """, params, (rs, n) -> new TripRow(rs.getObject("trip_id", UUID.class),
                    rs.getString("trip_code"),
                    new Route(rs.getObject("route_id", UUID.class), rs.getString("route_code"), rs.getString("route_name")),
                    rs.getObject("planned_departure_time", OffsetDateTime.class).toInstant(),
                    new Vehicle(rs.getObject("vehicle_id", UUID.class), rs.getString("vehicle_code"), rs.getString("license_plate")),
                    TripStatus.valueOf(rs.getString("status"))));
        } catch (DataAccessException exception) {
            throw UpcomingDeparturesException.unavailable(exception);
        }
    }
}
