package vn.edu.team11.coach.trip.application;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RouteStopManagementService {
    private static final Comparator<UUID> UUID_ORDER = Comparator.comparing(UUID::toString);
    private final JdbcTemplate jdbc;

    public RouteStopManagementService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record StopInput(String name, String address, Boolean active) { }
    public record RouteInput(String code, String name, List<UUID> stopIds, Boolean active) { }
    public record StopView(UUID id, String name, String address, boolean active, boolean everUsed) { }
    public record RouteStopView(UUID id, String name, int order) { }
    public record RouteView(UUID id, String code, String name, boolean active,
                            boolean everAssigned, List<RouteStopView> stops) { }

    public static class Failure extends RuntimeException {
        private final int status;
        private final String code;
        private final String field;
        public Failure(int status, String code, String message) {
            this(status, code, message, null);
        }
        public Failure(int status, String code, String message, String field) {
            super(message);
            this.status = status;
            this.code = code;
            this.field = field;
        }
        public int status() { return status; }
        public String code() { return code; }
        public String field() { return field; }
    }

    @Transactional(readOnly = true)
    public List<StopView> stops() {
        return jdbc.query("SELECT stop_id, stop_name, address, is_active, ever_used FROM stop ORDER BY stop_name, stop_id",
                (rs, row) -> new StopView(rs.getObject(1, UUID.class), rs.getString(2),
                        rs.getString(3), rs.getBoolean(4), rs.getBoolean(5)));
    }

    @Transactional(readOnly = true)
    public StopView stop(UUID id) {
        return jdbc.query("SELECT stop_id, stop_name, address, is_active, ever_used FROM stop WHERE stop_id = ?",
                (rs, row) -> new StopView(rs.getObject(1, UUID.class), rs.getString(2),
                        rs.getString(3), rs.getBoolean(4), rs.getBoolean(5)), id).stream().findFirst()
                .orElseThrow(() -> missing("STOP_NOT_FOUND"));
    }

    @Transactional
    public StopView createStop(StopInput input) {
        validateStop(input);
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO stop(stop_id, stop_name, address, is_active) VALUES (?, ?, ?, ?)",
                id, input.name().trim(), input.address().trim(), active(input.active()));
        return stop(id);
    }

    @Transactional
    public StopView updateStop(UUID id, StopInput input) {
        validateStop(input);
        StopView before = lockStop(id);
        if (before.everUsed() && (!before.name().equals(input.name().trim())
                || !before.address().equals(input.address().trim()))) {
            throw conflict("STOP_ALREADY_USED", "A used Stop's location cannot be edited.");
        }
        jdbc.update("UPDATE stop SET stop_name = ?, address = ?, is_active = ? WHERE stop_id = ?",
                input.name().trim(), input.address().trim(), active(input.active()), id);
        return stop(id);
    }

    @Transactional
    public void deleteStop(UUID id) {
        StopView before = lockStop(id);
        if (before.everUsed()) throw conflict("STOP_ALREADY_USED", "Stop has been used by a Route.");
        if (jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM route_stop WHERE stop_id = ?)", Boolean.class, id)) {
            throw conflict("STOP_HAS_DEPENDENCIES", "Stop is referenced by a Route.");
        }
        jdbc.update("DELETE FROM stop WHERE stop_id = ?", id);
    }

    @Transactional(readOnly = true)
    public List<RouteView> routes() {
        return jdbc.queryForList("SELECT route_id FROM route ORDER BY route_code, route_id", UUID.class)
                .stream().map(this::route).toList();
    }

    @Transactional(readOnly = true)
    public RouteView route(UUID id) {
        var heads = jdbc.query("SELECT route_code, route_name, is_active, ever_assigned FROM route WHERE route_id = ?",
                (rs, row) -> new RouteView(id, rs.getString(1), rs.getString(2), rs.getBoolean(3),
                        rs.getBoolean(4), List.of()), id);
        if (heads.isEmpty()) throw missing("ROUTE_NOT_FOUND");
        var head = heads.getFirst();
        var stops = jdbc.query("""
                SELECT s.stop_id, s.stop_name, rs.stop_order FROM route_stop rs
                JOIN stop s ON s.stop_id = rs.stop_id WHERE rs.route_id = ? ORDER BY rs.stop_order
                """, (rs, row) -> new RouteStopView(rs.getObject(1, UUID.class), rs.getString(2), rs.getInt(3)), id);
        return new RouteView(id, head.code(), head.name(), head.active(), head.everAssigned(), stops);
    }

    @Transactional
    public RouteView createRoute(RouteInput input) {
        validateRoute(input);
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO route(route_id, route_code, route_name, is_active) VALUES (?, ?, ?, ?)",
                id, input.code().trim(), input.name().trim(), active(input.active()));
        replaceStops(id, input.stopIds());
        return route(id);
    }

    @Transactional
    public RouteView updateRoute(UUID id, RouteInput input) {
        validateRoute(input);
        RouteView before = lockRoute(id);
        List<UUID> prior = before.stops().stream().map(RouteStopView::id).toList();
        if (before.everAssigned() && (!prior.equals(input.stopIds()) || !before.code().equals(input.code().trim()))) {
            throw conflict("ROUTE_ALREADY_ASSIGNED", "A used Route's code and Stop order cannot be edited.");
        }
        jdbc.update("UPDATE route SET route_code = ?, route_name = ?, is_active = ? WHERE route_id = ?",
                input.code().trim(), input.name().trim(), active(input.active()), id);
        if (!prior.equals(input.stopIds())) replaceStops(id, input.stopIds());
        return route(id);
    }

    @Transactional
    public void deleteRoute(UUID id) {
        RouteView before = lockRoute(id);
        if (before.everAssigned()) throw conflict("ROUTE_ALREADY_ASSIGNED", "Route has been assigned to a Trip.");
        if (jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM schedule WHERE route_id = ?)", Boolean.class, id)) {
            throw conflict("ROUTE_HAS_DEPENDENCIES", "Route is referenced by a Schedule.");
        }
        jdbc.update("DELETE FROM route_stop WHERE route_id = ?", id);
        jdbc.update("DELETE FROM route WHERE route_id = ?", id);
    }

    private void replaceStops(UUID id, List<UUID> ids) {
        List<UUID> lockOrder = ids.stream()
                .peek(stopId -> {
                    if (stopId == null) throw invalid("stopIds", "Stop ID is required.");
                })
                .distinct()
                .sorted(UUID_ORDER)
                .toList();
        for (UUID stopId : lockOrder) {
            StopView stop = lockStop(stopId);
            if (!stop.active()) throw conflict("STOP_INACTIVE", "An inactive Stop cannot be assigned.");
        }
        jdbc.update("DELETE FROM route_stop WHERE route_id = ?", id);
        for (int order = 0; order < ids.size(); order++) {
            jdbc.update("INSERT INTO route_stop(route_id, stop_id, stop_order) VALUES (?, ?, ?)",
                    id, ids.get(order), order);
        }
    }

    private RouteView lockRoute(UUID id) {
        if (jdbc.query("SELECT route_id FROM route WHERE route_id = ? FOR UPDATE",
                (rs, row) -> rs.getObject(1, UUID.class), id).isEmpty()) throw missing("ROUTE_NOT_FOUND");
        return route(id);
    }

    private StopView lockStop(UUID id) {
        if (jdbc.query("SELECT stop_id FROM stop WHERE stop_id = ? FOR UPDATE",
                (rs, row) -> rs.getObject(1, UUID.class), id).isEmpty()) throw missing("STOP_NOT_FOUND");
        return stop(id);
    }

    private void validateStop(StopInput input) {
        if (input == null || blank(input.name())) throw invalid("name", "Stop name is required.");
        if (blank(input.address())) throw invalid("address", "Stop address is required.");
    }

    private void validateRoute(RouteInput input) {
        if (input == null || blank(input.code())) throw invalid("code", "Route code is required.");
        if (blank(input.name())) throw invalid("name", "Route name is required.");
        if (input.stopIds() == null || input.stopIds().size() < 2) {
            throw invalid("stopIds", "At least two Stops are required.");
        }
        if (input.stopIds().stream().anyMatch(id -> id == null)
                || new HashSet<>(input.stopIds()).size() != input.stopIds().size()) {
            throw invalid("stopIds", "Stops must be distinct and nonnull.");
        }
    }

    private static boolean blank(String value) { return value == null || value.isBlank(); }
    private static boolean active(Boolean value) { return value == null || value; }
    private static Failure invalid(String field, String message) { return new Failure(422, "INVALID_" + field.toUpperCase(), message, field); }
    private static Failure missing(String code) { return new Failure(404, code, "Record not found."); }
    private static Failure conflict(String code, String message) { return new Failure(409, code, message); }
}
