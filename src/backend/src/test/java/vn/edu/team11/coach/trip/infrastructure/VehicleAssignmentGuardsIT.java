package vn.edu.team11.coach.trip.infrastructure;

import java.sql.SQLException;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
class VehicleAssignmentGuardsIT {
    private static final String INSERT_TRIP = """
            INSERT INTO trip (trip_id, route_id, schedule_id, vehicle_id, departure_date, status)
            VALUES (?, ?, ?, ?, DATE '2026-12-01', 'Scheduled')
            """;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void migrationBackfillsExistingAssignments() {
        String schema = isolatedSchema("ctms22_backfill_");
        try {
            Flyway beforeA01 = Flyway.configure().dataSource(dataSource)
                    .schemas(schema).defaultSchema(schema).target("4").load();
            beforeA01.migrate();

            UUID vehicleId = UUID.randomUUID();
            UUID routeId = UUID.randomUUID();
            UUID scheduleId = UUID.randomUUID();
            insertVehicle(schema, vehicleId);
            insertRouteAndSchedule(schema, routeId, scheduleId);
            jdbc.update("INSERT INTO " + schema + ".trip "
                    + "(trip_id, route_id, schedule_id, vehicle_id, departure_date, status) "
                    + "VALUES (?, ?, ?, ?, DATE '2026-12-01', 'Scheduled')",
                    UUID.randomUUID(), routeId, scheduleId, vehicleId);

            Flyway throughV6 = Flyway.configure().dataSource(dataSource)
                    .schemas(schema).defaultSchema(schema).target("6").load();

            throughV6.migrate();

            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM " + schema
                            + ".flyway_schema_history WHERE version = '6' AND success = TRUE",
                    Integer.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT ever_assigned_to_trip FROM " + schema
                    + ".vehicle WHERE vehicle_id = ?", Boolean.class, vehicleId)).isTrue();
        } finally {
            jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
    }

    @Test
    @Transactional
    void assignmentHistoryCannotBeSetDirectly() {
        VehicleFixture vehicle = createVehicle();

        assertSqlState(() -> jdbc.update("""
                UPDATE vehicle
                SET ever_assigned_to_trip = TRUE
                WHERE vehicle_id = ?
                """, vehicle.vehicleId()), "23514");
    }

    @Test
    @Transactional
    void newTripAssignmentSetsMonotonicHistoryThatSurvivesTripDeletion() {
        VehicleFixture vehicle = createVehicle();
        TripFixture trip = createTrip(vehicle.vehicleId());

        assertThat(everAssigned(vehicle.vehicleId())).isTrue();

        jdbc.update("DELETE FROM trip WHERE trip_id = ?", trip.tripId());

        assertThat(everAssigned(vehicle.vehicleId())).isTrue();
        assertSqlState(() -> jdbc.update("UPDATE vehicle SET ever_assigned_to_trip = FALSE WHERE vehicle_id = ?",
                vehicle.vehicleId()), "23514");
    }

    @Test
    @Transactional
    void tripReassignmentRecordsHistoryForBothVehicles() {
        VehicleFixture previousVehicle = createVehicle();
        VehicleFixture newVehicle = createVehicle();
        TripFixture trip = createTrip(previousVehicle.vehicleId());

        jdbc.update("UPDATE trip SET vehicle_id = ? WHERE trip_id = ?", newVehicle.vehicleId(), trip.tripId());

        assertThat(everAssigned(previousVehicle.vehicleId())).isTrue();
        assertThat(everAssigned(newVehicle.vehicleId())).isTrue();
    }

    @Test
    @Transactional
    void inactiveVehicleCannotBeAssigned() {
        VehicleFixture vehicle = createVehicle();
        jdbc.update("UPDATE vehicle SET is_active = FALSE WHERE vehicle_id = ?", vehicle.vehicleId());
        RouteSchedule routeSchedule = createRouteAndSchedule();

        assertSqlState(() -> jdbc.update(INSERT_TRIP, UUID.randomUUID(), routeSchedule.routeId(),
                routeSchedule.scheduleId(), vehicle.vehicleId()), "23514");
    }

    @ParameterizedTest
    @ValueSource(strings = { "vehicle_type", "capacity", "layout_template", "seat_layout_id" })
    @Transactional
    void structuralVehicleChangesAreRejectedAfterAssignment(String column) {
        VehicleFixture vehicle = createVehicle();
        createTrip(vehicle.vehicleId());
        Object replacement = switch (column) {
            case "vehicle_type", "layout_template" -> "CHANGED";
            case "capacity" -> 2;
            case "seat_layout_id" -> UUID.randomUUID();
            default -> throw new IllegalArgumentException("Unexpected structural column");
        };

        assertSqlState(() -> jdbc.update("UPDATE vehicle SET " + column
                + " = ? WHERE vehicle_id = ?", replacement, vehicle.vehicleId()), "23514");
    }

    @Test
    @Transactional
    void physicalSeatInsertIsRejectedAfterAssignment() {
        VehicleFixture vehicle = createVehicle();
        createTrip(vehicle.vehicleId());

        assertSqlState(() -> jdbc.update("""
                INSERT INTO physical_seat
                    (physical_seat_id, vehicle_id, seat_code, deck, seat_row, seat_column)
                VALUES (?, ?, 'NEW', 0, 1, 0)
                """, UUID.randomUUID(), vehicle.vehicleId()), "23514");
    }

    @Test
    @Transactional
    void physicalSeatUpdateIsRejectedAfterAssignment() {
        VehicleFixture vehicle = createVehicle();
        createTrip(vehicle.vehicleId());

        assertSqlState(() -> jdbc.update("UPDATE physical_seat SET seat_code = 'CHANGED' WHERE physical_seat_id = ?",
                vehicle.physicalSeatId()), "23514");
    }

    @Test
    @Transactional
    void physicalSeatDeleteIsRejectedAfterAssignment() {
        VehicleFixture vehicle = createVehicle();
        createTrip(vehicle.vehicleId());

        assertSqlState(() -> jdbc.update("DELETE FROM physical_seat WHERE physical_seat_id = ?",
                vehicle.physicalSeatId()), "23514");
    }

    @Test
    @Transactional
    void metadataAndActivationChangesRemainAllowedAfterAssignment() {
        VehicleFixture vehicle = createVehicle();
        createTrip(vehicle.vehicleId());

        assertThat(jdbc.update("""
                UPDATE vehicle
                SET vehicle_code = ?, license_plate = ?, is_active = FALSE
                WHERE vehicle_id = ?
                """, "UPDATED-" + vehicle.vehicleId(), "PLATE-" + vehicle.vehicleId(), vehicle.vehicleId()))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT is_active FROM vehicle WHERE vehicle_id = ?",
                Boolean.class, vehicle.vehicleId())).isFalse();
        assertThat(jdbc.update("UPDATE vehicle SET is_active = TRUE WHERE vehicle_id = ?",
                vehicle.vehicleId())).isEqualTo(1);
    }

    @Test
    @Transactional
    void assignedVehicleCannotBeDeleted() {
        VehicleFixture vehicle = createVehicle();
        createTrip(vehicle.vehicleId());

        assertSqlState(() -> jdbc.update("DELETE FROM vehicle WHERE vehicle_id = ?", vehicle.vehicleId()), "23514");
    }

    @Test
    @Transactional
    void unassignedVehicleCanBeDeletedWithItsSeats() {
        VehicleFixture vehicle = createVehicle();

        assertThat(jdbc.update("DELETE FROM physical_seat WHERE vehicle_id = ?", vehicle.vehicleId())).isEqualTo(1);
        assertThat(jdbc.update("DELETE FROM vehicle WHERE vehicle_id = ?", vehicle.vehicleId())).isEqualTo(1);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentTripAssignmentSerializesBeforeStructuralUpdate() throws Exception {
        String schema = isolatedSchema("ctms22_race_");
        UUID vehicleId = UUID.randomUUID();
        UUID routeId = UUID.randomUUID();
        UUID scheduleId = UUID.randomUUID();
        UUID tripId = UUID.randomUUID();
        try {
            Flyway.configure().dataSource(dataSource).schemas(schema).defaultSchema(schema).load().migrate();
            var transactions = new TransactionTemplate(transactionManager);
            transactions.executeWithoutResult(status -> {
                useSchema(schema);
                insertVehicle(schema, vehicleId);
                insertRouteAndSchedule(schema, routeId, scheduleId);
            });

            var assignmentLockedVehicle = new CountDownLatch(1);
            var allowAssignmentCommit = new CountDownLatch(1);
            var updateStarted = new CountDownLatch(1);
            try (var executor = Executors.newFixedThreadPool(2)) {
                Future<?> assignment = executor.submit(() -> transactions.executeWithoutResult(status -> {
                    useSchema(schema);
                    jdbc.update(INSERT_TRIP, tripId, routeId, scheduleId, vehicleId);
                    assignmentLockedVehicle.countDown();
                    await(allowAssignmentCommit, "Assignment transaction release timed out");
                }));

                assertThat(assignmentLockedVehicle.await(10, TimeUnit.SECONDS)).isTrue();
                Future<Boolean> structuralUpdate = executor.submit(() -> {
                    updateStarted.countDown();
                    try {
                        transactions.executeWithoutResult(status -> {
                            useSchema(schema);
                            jdbc.execute("SET LOCAL application_name = 'ctms22_vehicle_structural_update'");
                            jdbc.update("UPDATE vehicle SET capacity = 2 WHERE vehicle_id = ?", vehicleId);
                        });
                        return false;
                    } catch (DataAccessException failure) {
                        if (!"23514".equals(sqlState(failure))) {
                            throw failure;
                        }
                        return true;
                    }
                });
                assertThat(updateStarted.await(10, TimeUnit.SECONDS)).isTrue();
                awaitStructuralUpdateLock();
                allowAssignmentCommit.countDown();

                assignment.get(15, TimeUnit.SECONDS);
                assertThat(structuralUpdate.get(15, TimeUnit.SECONDS)).isTrue();
            } finally {
                allowAssignmentCommit.countDown();
            }

            assertThat(jdbc.queryForObject("SELECT ever_assigned_to_trip FROM " + schema
                    + ".vehicle WHERE vehicle_id = ?", Boolean.class, vehicleId)).isTrue();
            assertThat(jdbc.queryForObject("SELECT capacity FROM " + schema
                    + ".vehicle WHERE vehicle_id = ?", Integer.class, vehicleId)).isEqualTo(1);
        } finally {
            jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
    }

    private VehicleFixture createVehicle() {
        UUID vehicleId = UUID.randomUUID();
        UUID seatId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO vehicle
                    (vehicle_id, vehicle_code, license_plate, vehicle_type, capacity,
                     layout_template, seat_layout_id, is_active)
                VALUES (?, ?, ?, 'TEST', 1, 'TEST_LAYOUT', ?, TRUE)
                """, vehicleId, "V-" + vehicleId, "P-" + vehicleId, UUID.randomUUID());
        jdbc.update("""
                INSERT INTO physical_seat
                    (physical_seat_id, vehicle_id, seat_code, deck, seat_row, seat_column)
                VALUES (?, ?, 'S01', 0, 0, 0)
                """, seatId, vehicleId);
        return new VehicleFixture(vehicleId, seatId);
    }

    private TripFixture createTrip(UUID vehicleId) {
        RouteSchedule routeSchedule = createRouteAndSchedule();
        UUID tripId = UUID.randomUUID();
        jdbc.update(INSERT_TRIP, tripId, routeSchedule.routeId(), routeSchedule.scheduleId(), vehicleId);
        return new TripFixture(tripId);
    }

    private RouteSchedule createRouteAndSchedule() {
        UUID routeId = UUID.randomUUID();
        UUID scheduleId = UUID.randomUUID();
        jdbc.update("INSERT INTO route (route_id, route_code, route_name) VALUES (?, ?, ?)",
                routeId, "R-" + routeId, "Test Route");
        UUID firstStop = UUID.randomUUID();
        UUID lastStop = UUID.randomUUID();
        jdbc.update("INSERT INTO stop (stop_id, stop_name, address) VALUES (?, 'First', 'Test')", firstStop);
        jdbc.update("INSERT INTO stop (stop_id, stop_name, address) VALUES (?, 'Last', 'Test')", lastStop);
        jdbc.update("INSERT INTO route_stop (route_id, stop_id, stop_order) VALUES (?, ?, 0)", routeId, firstStop);
        jdbc.update("INSERT INTO route_stop (route_id, stop_id, stop_order) VALUES (?, ?, 1)", routeId, lastStop);
        jdbc.update("""
                INSERT INTO schedule
                    (schedule_id, route_id, operating_days, first_stop_departure_time)
                VALUES (?, ?, 'DAILY', TIME '08:00')
                """, scheduleId, routeId);
        return new RouteSchedule(routeId, scheduleId);
    }

    private boolean everAssigned(UUID vehicleId) {
        return jdbc.queryForObject("SELECT ever_assigned_to_trip FROM vehicle WHERE vehicle_id = ?",
                Boolean.class, vehicleId);
    }

    private void insertVehicle(String schema, UUID vehicleId) {
        jdbc.update("INSERT INTO " + schema + ".vehicle "
                + "(vehicle_id, vehicle_code, license_plate, vehicle_type, capacity, "
                + "layout_template, seat_layout_id, is_active) "
                + "VALUES (?, ?, ?, 'TEST', 1, 'TEST_LAYOUT', ?, TRUE)",
                vehicleId, "V-" + vehicleId, "P-" + vehicleId, UUID.randomUUID());
    }

    private void insertRouteAndSchedule(String schema, UUID routeId, UUID scheduleId) {
        jdbc.update("INSERT INTO " + schema + ".route (route_id, route_code, route_name) VALUES (?, ?, ?)",
                routeId, "R-" + routeId, "Test Route");
        UUID firstStop = UUID.randomUUID();
        UUID lastStop = UUID.randomUUID();
        jdbc.update("INSERT INTO " + schema + ".stop (stop_id, stop_name, address) VALUES (?, 'First', 'Test')", firstStop);
        jdbc.update("INSERT INTO " + schema + ".stop (stop_id, stop_name, address) VALUES (?, 'Last', 'Test')", lastStop);
        jdbc.update("INSERT INTO " + schema + ".route_stop (route_id, stop_id, stop_order) VALUES (?, ?, 0)", routeId, firstStop);
        jdbc.update("INSERT INTO " + schema + ".route_stop (route_id, stop_id, stop_order) VALUES (?, ?, 1)", routeId, lastStop);
        jdbc.update("INSERT INTO " + schema
                + ".schedule (schedule_id, route_id, operating_days, first_stop_departure_time) "
                + "VALUES (?, ?, 'DAILY', TIME '08:00')",
                scheduleId, routeId);
    }

    private void useSchema(String schema) {
        jdbc.execute("SET LOCAL search_path TO " + schema + ", public");
    }

    private static String isolatedSchema(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "");
    }

    private static void await(CountDownLatch latch, String message) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException(message);
            }
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(message, failure);
        }
    }

    private void awaitStructuralUpdateLock() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            Boolean waiting = jdbc.queryForObject("""
                    SELECT EXISTS (
                        SELECT 1
                        FROM pg_stat_activity
                        WHERE application_name = 'ctms22_vehicle_structural_update'
                            AND wait_event_type = 'Lock'
                    )
                    """, Boolean.class);
            if (Boolean.TRUE.equals(waiting)) {
                return;
            }
            Thread.sleep(25);
        }
        throw new IllegalStateException("Structural update did not wait for the assignment row lock");
    }

    private void assertSqlState(Runnable write, String expectedState) {
        assertThatThrownBy(write::run)
                .isInstanceOf(DataIntegrityViolationException.class)
                .satisfies(failure -> {
                    SQLException sqlFailure = (SQLException) ((DataIntegrityViolationException) failure)
                            .getMostSpecificCause();
                    assertThat(sqlFailure.getSQLState()).isEqualTo(expectedState);
                });
    }

    private static String sqlState(DataAccessException failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sqlException) {
                return sqlException.getSQLState();
            }
        }
        throw failure;
    }

    private record VehicleFixture(UUID vehicleId, UUID physicalSeatId) {
    }

    private record TripFixture(UUID tripId) {
    }

    private record RouteSchedule(UUID routeId, UUID scheduleId) {
    }
}
