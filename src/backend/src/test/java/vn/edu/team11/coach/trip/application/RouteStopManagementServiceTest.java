package vn.edu.team11.coach.trip.application;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import vn.edu.team11.coach.trip.application.RouteStopManagementService.RouteInput;
import vn.edu.team11.coach.trip.application.RouteStopManagementService.RouteView;
import vn.edu.team11.coach.trip.application.RouteStopManagementService.StopView;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RouteStopManagementServiceTest {
    private static final UUID STOP_LOW = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID STOP_HIGH = UUID.fromString("99999999-9999-4999-8999-999999999999");

    @Test
    @SuppressWarnings("unchecked")
    void createRouteLocksStopsInCanonicalUuidOrderWhilePreservingInputStopOrder() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        List<UUID> lockedStopIds = new ArrayList<>();
        List<List<Object>> insertedRouteStops = new ArrayList<>();

        when(jdbc.query(eq("SELECT stop_id FROM stop WHERE stop_id = ? FOR UPDATE"),
                any(RowMapper.class), any(UUID.class)))
                .thenAnswer(invocation -> {
                    UUID stopId = invocation.getArgument(2);
                    lockedStopIds.add(stopId);
                    return List.of(stopId);
                });
        when(jdbc.query(eq("SELECT stop_id, stop_name, address, is_active, ever_used FROM stop WHERE stop_id = ?"),
                any(RowMapper.class), any(UUID.class)))
                .thenAnswer(invocation -> {
                    UUID stopId = invocation.getArgument(2);
                    return List.of(new StopView(stopId, "Stop " + stopId, "Address", true, false));
                });
        when(jdbc.query(eq("SELECT route_code, route_name, is_active, ever_assigned FROM route WHERE route_id = ?"),
                any(RowMapper.class), any(UUID.class)))
                .thenReturn(List.of(new RouteView(UUID.randomUUID(), "R1", "Route 1", true, false, List.of())));
        when(jdbc.query(
                ArgumentMatchers.contains("FROM route_stop rs"),
                any(RowMapper.class), any(UUID.class)))
                .thenReturn(List.of());
        when(jdbc.update(eq("INSERT INTO route_stop(route_id, stop_id, stop_order) VALUES (?, ?, ?)"),
                any(), any(), any()))
                .thenAnswer(invocation -> {
                    insertedRouteStops.add(List.of(invocation.getArgument(2), invocation.getArgument(3)));
                    return 1;
                });

        RouteStopManagementService service = new RouteStopManagementService(jdbc);
        service.createRoute(new RouteInput("R1", "Route 1", List.of(STOP_HIGH, STOP_LOW), true));

        assertThat(lockedStopIds).containsExactly(STOP_LOW, STOP_HIGH);
        assertThat(insertedRouteStops).containsExactly(
                List.of(STOP_HIGH, 0),
                List.of(STOP_LOW, 1));
    }

    @Test
    @SuppressWarnings("unchecked")
    void updateRouteLocksStopsInCanonicalUuidOrderWhilePreservingInputStopOrder() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        UUID routeId = UUID.fromString("44444444-4444-4444-8444-444444444444");
        List<UUID> lockedStopIds = new ArrayList<>();
        List<List<Object>> insertedRouteStops = new ArrayList<>();

        when(jdbc.query(eq("SELECT route_id FROM route WHERE route_id = ? FOR UPDATE"),
                any(RowMapper.class), eq(routeId)))
                .thenReturn(List.of(routeId));
        when(jdbc.query(eq("SELECT route_code, route_name, is_active, ever_assigned FROM route WHERE route_id = ?"),
                any(RowMapper.class), eq(routeId)))
                .thenReturn(List.of(new RouteView(routeId, "R1", "Route 1", true, false, List.of())));
        when(jdbc.query(
                ArgumentMatchers.contains("FROM route_stop rs"),
                any(RowMapper.class), eq(routeId)))
                .thenReturn(List.of());
        when(jdbc.query(eq("SELECT stop_id FROM stop WHERE stop_id = ? FOR UPDATE"),
                any(RowMapper.class), any(UUID.class)))
                .thenAnswer(invocation -> {
                    UUID stopId = invocation.getArgument(2);
                    lockedStopIds.add(stopId);
                    return List.of(stopId);
                });
        when(jdbc.query(eq("SELECT stop_id, stop_name, address, is_active, ever_used FROM stop WHERE stop_id = ?"),
                any(RowMapper.class), any(UUID.class)))
                .thenAnswer(invocation -> {
                    UUID stopId = invocation.getArgument(2);
                    return List.of(new StopView(stopId, "Stop " + stopId, "Address", true, false));
                });
        when(jdbc.update(eq("INSERT INTO route_stop(route_id, stop_id, stop_order) VALUES (?, ?, ?)"),
                any(), any(), any()))
                .thenAnswer(invocation -> {
                    insertedRouteStops.add(List.of(invocation.getArgument(2), invocation.getArgument(3)));
                    return 1;
                });

        RouteStopManagementService service = new RouteStopManagementService(jdbc);
        service.updateRoute(routeId, new RouteInput("R1", "Route 1", List.of(STOP_HIGH, STOP_LOW), true));

        assertThat(lockedStopIds).containsExactly(STOP_LOW, STOP_HIGH);
        assertThat(insertedRouteStops).containsExactly(
                List.of(STOP_HIGH, 0),
                List.of(STOP_LOW, 1));
    }
}
