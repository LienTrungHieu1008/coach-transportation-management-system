package vn.edu.team11.coach.trip.infrastructure;

import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import vn.edu.team11.coach.trip.contract.BookingReviewTrips;

@Repository
class PostgresBookingReviewTrips implements BookingReviewTrips {
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    PostgresBookingReviewTrips(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
    }

    public List<UUID> onRoute(UUID routeId) {
        return jdbc.queryForList("SELECT trip_id FROM trip WHERE route_id = ?", UUID.class, routeId);
    }

    public List<BoardingStop> boardingOn(LocalDate travelDate) {
        return jdbc.query("""
                SELECT trip_id, stop_id FROM trip_stop
                WHERE (planned_departure_time AT TIME ZONE 'Asia/Ho_Chi_Minh')::date = ?
                """, (rs, i) -> new BoardingStop(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)), travelDate);
    }

    public Map<UUID, Journey> describe(Collection<UUID> ids) {
        if (ids.isEmpty()) return Map.of();
        Map<UUID, Journey> journeys = new HashMap<>();
        named.query("""
                SELECT t.trip_id, r.route_name, s.stop_id, s.stop_name
                FROM trip t JOIN route r USING (route_id)
                LEFT JOIN trip_stop ts USING (trip_id) LEFT JOIN stop s USING (stop_id)
                WHERE t.trip_id IN (:ids)
                """, Map.of("ids", ids), rs -> {
            var id = rs.getObject("trip_id", UUID.class);
            var journey = journeys.get(id);
            if (journey == null) {
                journey = new Journey(rs.getString("route_name"), new HashMap<>());
                journeys.put(id, journey);
            }
            var stop = rs.getObject("stop_id", UUID.class);
            if (stop != null) journey.stopNames().put(stop, rs.getString("stop_name"));
        });
        return journeys;
    }
}
