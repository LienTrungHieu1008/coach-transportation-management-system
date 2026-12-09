package vn.edu.team11.coach.trip.application;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

import vn.edu.team11.coach.trip.application.RouteStopManagementService.Failure;
import vn.edu.team11.coach.trip.application.RouteStopManagementService.RouteInput;
import vn.edu.team11.coach.trip.application.RouteStopManagementService.StopInput;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Transactional
class RouteStopManagementIT {
    @Autowired RouteStopManagementService service;
    @Autowired JdbcTemplate jdbc;

    @Test
    void createsAndReordersUnusedRouteAtomically() {
        UUID a = service.createStop(new StopInput("A", "Address A", true)).id();
        UUID b = service.createStop(new StopInput("B", "Address B", true)).id();
        UUID c = service.createStop(new StopInput("C", "Address C", true)).id();
        var route = service.createRoute(new RouteInput("A02-" + UUID.randomUUID(), "Route", List.of(a, b, c), true));
        assertThat(route.stops()).extracting(RouteStopManagementService.RouteStopView::order).containsExactly(0, 1, 2);
        var changed = service.updateRoute(route.id(), new RouteInput(route.code(), "Renamed", List.of(c, a, b), true));
        assertThat(changed.stops()).extracting(RouteStopManagementService.RouteStopView::id).containsExactly(c, a, b);
        assertThat(changed.stops()).extracting(RouteStopManagementService.RouteStopView::order).containsExactly(0, 1, 2);
        assertThat(service.stop(a).everUsed()).isTrue();
    }

    @Test
    void rejectsInvalidRouteWithoutPartialInsert() {
        UUID a = service.createStop(new StopInput("A", "Address A", true)).id();
        UUID b = service.createStop(new StopInput("B", "Address B", true)).id();
        String code = "A02-" + UUID.randomUUID();
        assertThatThrownBy(() -> service.createRoute(new RouteInput(code, "Route", List.of(a), true)))
                .isInstanceOf(Failure.class);
        assertThatThrownBy(() -> service.createRoute(new RouteInput(code, "Route", List.of(a, a), true)))
                .isInstanceOf(Failure.class);
        assertThatThrownBy(() -> service.createRoute(new RouteInput(code, " ", List.of(a, b), true)))
                .isInstanceOf(Failure.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM route WHERE route_code = ?", Long.class, code)).isZero();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void missingSecondStopRollsBackRouteAndFirstMembership() {
        UUID a = service.createStop(new StopInput("A", "Address A", true)).id();
        String code = "ROLLBACK-" + UUID.randomUUID();
        try {
            assertThatThrownBy(() -> service.createRoute(new RouteInput(code, "Route", List.of(a, UUID.randomUUID()), true)))
                    .isInstanceOf(Failure.class);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM route WHERE route_code = ?", Long.class, code)).isZero();
            assertThat(service.stop(a).everUsed()).isFalse();
        } finally {
            service.deleteStop(a);
        }
    }

    @Test
    void unusedRouteCanBeDeletedButUsedStopCannot() {
        UUID a = service.createStop(new StopInput("A", "Address A", true)).id();
        UUID b = service.createStop(new StopInput("B", "Address B", true)).id();
        var route = service.createRoute(new RouteInput("A02-" + UUID.randomUUID(), "Route", List.of(a, b), true));
        service.deleteRoute(route.id());
        assertThatThrownBy(() -> service.deleteStop(a)).isInstanceOf(Failure.class);
        UUID unused = service.createStop(new StopInput("Unused", "Unused address", true)).id();
        service.deleteStop(unused);
        assertThatThrownBy(() -> service.stop(unused)).isInstanceOf(Failure.class);
    }

    @Test
    void scheduleDependencyBlocksDeletingAnUnassignedRoute() {
        UUID a = service.createStop(new StopInput("A", "Address A", true)).id();
        UUID b = service.createStop(new StopInput("B", "Address B", true)).id();
        UUID route = service.createRoute(new RouteInput("A02-" + UUID.randomUUID(), "Route", List.of(a, b), true)).id();
        jdbc.update("INSERT INTO schedule(schedule_id, route_id, operating_days, first_stop_departure_time) VALUES (?, ?, 'DAILY', TIME '09:00')",
                UUID.randomUUID(), route);
        assertThatThrownBy(() -> service.deleteRoute(route)).isInstanceOf(Failure.class)
                .extracting(error -> ((Failure) error).code()).isEqualTo("ROUTE_HAS_DEPENDENCIES");
    }

    @Test
    void unusedStopMetadataCanChangeButRetiredStopCannotJoinNewRoute() {
        UUID a = service.createStop(new StopInput("A", "Address A", true)).id();
        UUID b = service.createStop(new StopInput("B", "Address B", true)).id();
        service.updateStop(a, new StopInput("Updated A", "New address", false));
        assertThat(service.stop(a).name()).isEqualTo("Updated A");
        assertThatThrownBy(() -> service.createRoute(new RouteInput("A02-" + UUID.randomUUID(),
                "Route", List.of(a, b), true))).isInstanceOf(Failure.class);
    }

    @Test
    @Sql("/fixtures/trip_demo.sql")
    void assignedRouteAndUsedStopKeepStructureAndLocationAfterTripRemoval() {
        UUID route = UUID.fromString("44444444-4444-4444-8444-444444444444");
        UUID stop = UUID.fromString("22222222-2222-4222-8222-222222222222");
        assertThat(service.route(route).everAssigned()).isTrue();
        assertThatThrownBy(() -> service.updateRoute(route,
                new RouteInput("DEMO-ABC", "Route", List.of(stop, UUID.randomUUID()), true)))
                .isInstanceOf(Failure.class);
        assertThatThrownBy(() -> service.updateStop(stop, new StopInput("Moved", "Demo Address A", true)))
                .isInstanceOf(Failure.class);
        assertThatThrownBy(() -> service.updateStop(stop, new StopInput("Demo Stop A", "New address", true)))
                .isInstanceOf(Failure.class);
        assertThatThrownBy(() -> service.deleteRoute(route)).isInstanceOf(Failure.class);
        assertThatThrownBy(() -> service.deleteStop(stop)).isInstanceOf(Failure.class);
        service.updateRoute(route, new RouteInput("DEMO-ABC", "Retired", service.route(route).stops().stream()
                .map(RouteStopManagementService.RouteStopView::id).toList(), false));
        service.updateStop(stop, new StopInput("Demo Stop A", "Demo Address A", false));
        assertThat(service.route(route).active()).isFalse();
        assertThat(service.stop(stop).active()).isFalse();
    }

    @Test
    @Sql("/fixtures/trip_demo.sql")
    void databaseRejectsStructuralMutationAndHistoryReset() {
        UUID route = UUID.fromString("44444444-4444-4444-8444-444444444444");
        assertThatThrownBy(() -> jdbc.update("UPDATE route_stop SET stop_order = 4 WHERE route_id = ? AND stop_order = 1", route))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @Sql("/fixtures/trip_demo.sql")
    void removingTripsDoesNotEraseAssignmentHistory() {
        UUID route = UUID.fromString("44444444-4444-4444-8444-444444444444");
        jdbc.update("DELETE FROM leg_fare");
        jdbc.update("DELETE FROM trip_stop");
        jdbc.update("DELETE FROM trip");
        jdbc.update("DELETE FROM schedule");
        assertThat(service.route(route).everAssigned()).isTrue();
        assertThatThrownBy(() -> service.deleteRoute(route)).isInstanceOf(Failure.class);
    }

    @Test
    void routeStopCannotBeMovedBetweenRoutes() {
        UUID a = service.createStop(new StopInput("A", "Address A", true)).id();
        UUID b = service.createStop(new StopInput("B", "Address B", true)).id();
        UUID c = service.createStop(new StopInput("C", "Address C", true)).id();
        UUID source = service.createRoute(new RouteInput("A02-" + UUID.randomUUID(), "Source", List.of(a, b), true)).id();
        UUID target = service.createRoute(new RouteInput("A02-" + UUID.randomUUID(), "Target", List.of(b, c), true)).id();
        assertThatThrownBy(() -> jdbc.update("UPDATE route_stop SET route_id = ?, stop_order = 2 WHERE route_id = ? AND stop_id = ?",
                target, source, a)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void tripReassignmentMarksBothRouteHistoriesEvenAfterDeletion() {
        UUID a = service.createStop(new StopInput("A", "Address A", true)).id();
        UUID b = service.createStop(new StopInput("B", "Address B", true)).id();
        UUID oldRoute = service.createRoute(new RouteInput("A02-" + UUID.randomUUID(), "Old", List.of(a, b), true)).id();
        UUID newRoute = service.createRoute(new RouteInput("A02-" + UUID.randomUUID(), "New", List.of(a, b), true)).id();
        UUID oldSchedule = UUID.randomUUID();
        UUID newSchedule = UUID.randomUUID();
        UUID vehicle = UUID.randomUUID();
        UUID trip = UUID.randomUUID();
        jdbc.update("INSERT INTO schedule(schedule_id, route_id, operating_days, first_stop_departure_time) VALUES (?, ?, 'DAILY', TIME '09:00'), (?, ?, 'DAILY', TIME '09:00')",
                oldSchedule, oldRoute, newSchedule, newRoute);
        jdbc.update("""
                INSERT INTO vehicle(vehicle_id, vehicle_code, license_plate, vehicle_type, capacity, layout_template, seat_layout_id)
                VALUES (?, ?, ?, 'COACH', 2, 'TEST', ?)
                """, vehicle, "V-" + vehicle, "P-" + vehicle, UUID.randomUUID());
        jdbc.update("INSERT INTO trip(trip_id, route_id, schedule_id, vehicle_id, departure_date, status) VALUES (?, ?, ?, ?, DATE '2026-12-20', 'Scheduled')",
                trip, oldRoute, oldSchedule, vehicle);
        assertThat(service.route(oldRoute).everAssigned()).isTrue();
        assertThat(service.route(newRoute).everAssigned()).isFalse();
        jdbc.update("UPDATE trip SET route_id = ?, schedule_id = ? WHERE trip_id = ?", newRoute, newSchedule, trip);
        assertThat(service.route(newRoute).everAssigned()).isTrue();
        jdbc.update("DELETE FROM trip WHERE trip_id = ?", trip);
        assertThat(service.route(oldRoute).everAssigned()).isTrue();
        assertThat(service.route(newRoute).everAssigned()).isTrue();
    }

    @Test
    void scheduleOnlyDoesNotMarkEverAssignedAndStopHistorySurvivesMembershipRemoval() {
        UUID a = service.createStop(new StopInput("A", "Address A", true)).id();
        UUID b = service.createStop(new StopInput("B", "Address B", true)).id();
        UUID route = service.createRoute(new RouteInput("A02-" + UUID.randomUUID(), "Route", List.of(a, b), true)).id();
        UUID schedule = UUID.randomUUID();
        jdbc.update("INSERT INTO schedule(schedule_id, route_id, operating_days, first_stop_departure_time) VALUES (?, ?, 'DAILY', TIME '09:00')",
                schedule, route);
        assertThat(service.route(route).everAssigned()).isFalse();
        assertThatThrownBy(() -> service.deleteRoute(route)).isInstanceOf(Failure.class);
        jdbc.update("DELETE FROM schedule WHERE schedule_id = ?", schedule);
        service.deleteRoute(route);
        assertThat(service.stop(a).everUsed()).isTrue();
        assertThatThrownBy(() -> service.deleteStop(a)).isInstanceOf(Failure.class);
    }

    @Test
    void scheduleForeignKeyPreventsDirectRouteDeletion() {
        UUID a = service.createStop(new StopInput("A", "Address A", true)).id();
        UUID b = service.createStop(new StopInput("B", "Address B", true)).id();
        UUID route = service.createRoute(new RouteInput("A02-" + UUID.randomUUID(), "Route", List.of(a, b), true)).id();
        jdbc.update("INSERT INTO schedule(schedule_id, route_id, operating_days, first_stop_departure_time) VALUES (?, ?, 'DAILY', TIME '09:00')",
                UUID.randomUUID(), route);
        jdbc.update("DELETE FROM route_stop WHERE route_id = ?", route);
        assertThat(service.route(route).everAssigned()).isFalse();
        assertThatThrownBy(() -> jdbc.update("DELETE FROM route WHERE route_id = ?", route))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
