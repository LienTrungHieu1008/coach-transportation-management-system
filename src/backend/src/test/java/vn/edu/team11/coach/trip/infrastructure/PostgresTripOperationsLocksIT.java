package vn.edu.team11.coach.trip.infrastructure;

import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.team11.coach.trip.application.VehicleManagementService;
import vn.edu.team11.coach.trip.contract.TripOperationsErrorCode;
import vn.edu.team11.coach.trip.contract.TripOperationsException;
import vn.edu.team11.coach.trip.contract.TripOperationsPort;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class PostgresTripOperationsLocksIT {
    @Autowired private DataSource dataSource;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private TripOperationsPort port;
    @Autowired private VehicleManagementService vehicleManagement;

    @Test
    void requiresNewDoesNotReuseOuterVehicleRowLock() {
        String schema = "trip_ops_" + UUID.randomUUID().toString().replace("-", "");
        UUID vehicleId = UUID.randomUUID();
        try {
            Flyway.configure().dataSource(dataSource).schemas(schema).defaultSchema(schema).load().migrate();
            inTransaction(schema, () -> insertVehicle(vehicleId));

            inTransaction(schema, () -> {
                port.lockVehicle(vehicleId);
                int outerPid = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                var inner = new TransactionTemplate(transactionManager);
                inner.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
                inner.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
                assertThatThrownBy(() -> inner.executeWithoutResult(status -> {
                    jdbc.execute("SET LOCAL search_path TO " + schema + ", public");
                    assertThat(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class))
                            .isNotEqualTo(outerPid);
                    jdbc.execute("SET LOCAL lock_timeout = '200ms'");
                    port.lockVehicle(vehicleId);
                })).isInstanceOfSatisfying(TripOperationsException.class,
                        failure -> {
                            assertThat(failure.getCode()).isEqualTo(TripOperationsErrorCode.TRIP_DATA_UNAVAILABLE);
                            assertThat(sqlState(failure)).isEqualTo("55P03");
                        });
                port.lockVehicle(vehicleId); // Resume restores the outer transaction's held row.
            });
        } finally {
            jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
    }

    @Test
    void requiresNewLocksIndependentlyAndRestoresOuterLockState() {
        String schema = "trip_ops_" + UUID.randomUUID().toString().replace("-", "");
        UUID outerVehicle = UUID.fromString("10000000-0000-4000-8000-000000000001");
        UUID innerVehicle = UUID.fromString("20000000-0000-4000-8000-000000000002");
        UUID routeId = UUID.randomUUID();
        UUID scheduleId = UUID.randomUUID();
        UUID tripId = UUID.randomUUID();
        try {
            Flyway.configure().dataSource(dataSource).schemas(schema).defaultSchema(schema).load().migrate();
            inTransaction(schema, () -> {
                insertVehicle(outerVehicle);
                insertVehicle(innerVehicle);
                jdbc.update("INSERT INTO route (route_id, route_code, route_name) VALUES (?, ?, 'Test route')",
                        routeId, "R-" + routeId);
                insertRouteStops(routeId);
                jdbc.update("""
                        INSERT INTO schedule (schedule_id, route_id, operating_days, first_stop_departure_time)
                        VALUES (?, ?, 'DAILY', TIME '08:00')
                        """, scheduleId, routeId);
                jdbc.update("""
                        INSERT INTO trip (trip_id, route_id, schedule_id, vehicle_id, departure_date, status)
                        VALUES (?, ?, ?, ?, DATE '2026-11-20', 'Scheduled')
                        """, tripId, routeId, scheduleId, outerVehicle);
            });

            var outer = new TransactionTemplate(transactionManager);
            outer.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            outer.executeWithoutResult(outerStatus -> {
                jdbc.execute("SET LOCAL search_path TO " + schema + ", public");
                port.lockVehicle(outerVehicle);
                port.lockTrip(tripId);
                int outerPid = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);

                var inner = new TransactionTemplate(transactionManager);
                inner.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
                inner.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
                assertThatThrownBy(() -> inner.executeWithoutResult(status -> {
                    jdbc.execute("SET LOCAL search_path TO " + schema + ", public");
                    assertThat(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class))
                            .isNotEqualTo(outerPid);
                    jdbc.execute("SET LOCAL lock_timeout = '200ms'");
                    port.lockTrip(tripId); // The outer transaction still owns this row.
                })).isInstanceOfSatisfying(TripOperationsException.class,
                        failure -> {
                            assertThat(failure.getCode()).isEqualTo(TripOperationsErrorCode.TRIP_DATA_UNAVAILABLE);
                            assertThat(sqlState(failure)).isEqualTo("55P03");
                        });

                inner.executeWithoutResult(status -> {
                    jdbc.execute("SET LOCAL search_path TO " + schema + ", public");
                    port.lockVehicle(innerVehicle); // Must start with a fresh ordering state.
                });
                port.lockVehicle(outerVehicle); // The restored outer state remains idempotent.
                assertThatThrownBy(() -> port.lockVehicle(innerVehicle))
                        .isInstanceOfSatisfying(TripOperationsException.class,
                                failure -> assertThat(failure.getCode())
                                        .isEqualTo(TripOperationsErrorCode.LOCK_ORDER_VIOLATION));
                outerStatus.setRollbackOnly();
            });
        } finally {
            jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
    }

    @Test
    void a01DeactivationWaitsForP08WriteAndThenClosesNewSales() throws Exception {
        String schema = "trip_ops_" + UUID.randomUUID().toString().replace("-", "");
        UUID routeId = UUID.randomUUID();
        UUID scheduleId = UUID.randomUUID();
        UUID tripId = UUID.randomUUID();
        UUID fromStopId = UUID.randomUUID();
        UUID toStopId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        UUID bookingId = UUID.randomUUID();
        UUID bookingSeatId = UUID.randomUUID();
        UUID allocationId = UUID.randomUUID();
        Instant departure = Instant.now().plus(2, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MICROS);
        var vehicleId = new AtomicReference<UUID>();
        var seatId = new AtomicReference<UUID>();
        var p08WroteHold = new CountDownLatch(1);
        var allowP08Commit = new CountDownLatch(1);
        var a01Started = new CountDownLatch(1);
        var p08Pid = new AtomicInteger();
        var a01Pid = new AtomicInteger();
        try {
            Flyway.configure().dataSource(dataSource).schemas(schema).defaultSchema(schema).load().migrate();
            inTransaction(schema, () -> {
                var vehicle = vehicleManagement.create("P08-LOCK-" + tripId,
                        "P08-PLATE-" + tripId, "SEATED_29");
                vehicleId.set(vehicle.vehicleId());
                seatId.set(vehicle.physicalSeats().getFirst().physicalSeatId());
                jdbc.update("INSERT INTO route (route_id, route_code, route_name) VALUES (?, ?, 'Test route')",
                        routeId, "R-" + routeId);
                jdbc.update("INSERT INTO stop (stop_id, stop_name, address) VALUES (?, 'Board', 'Test')",
                        fromStopId);
                jdbc.update("INSERT INTO stop (stop_id, stop_name, address) VALUES (?, 'Alight', 'Test')",
                        toStopId);
                jdbc.update("INSERT INTO route_stop (route_id, stop_id, stop_order) VALUES (?, ?, 0)",
                        routeId, fromStopId);
                jdbc.update("INSERT INTO route_stop (route_id, stop_id, stop_order) VALUES (?, ?, 1)",
                        routeId, toStopId);
                jdbc.update("""
                        INSERT INTO schedule (schedule_id, route_id, operating_days, first_stop_departure_time)
                        VALUES (?, ?, 'DAILY', TIME '08:00')
                        """, scheduleId, routeId);
                jdbc.update("""
                        INSERT INTO trip (trip_id, route_id, schedule_id, vehicle_id, departure_date, status)
                        VALUES (?, ?, ?, ?, ?, 'Scheduled')
                        """, tripId, routeId, scheduleId, vehicleId.get(),
                        java.sql.Date.valueOf(departure.atZone(java.time.ZoneOffset.UTC).toLocalDate()));
                jdbc.update("""
                        INSERT INTO trip_stop (trip_id, route_id, stop_id, planned_departure_time)
                        VALUES (?, ?, ?, ?)
                        """, tripId, routeId, fromStopId, java.sql.Timestamp.from(departure));
                jdbc.update("""
                        INSERT INTO trip_stop (trip_id, route_id, stop_id, planned_arrival_time)
                        VALUES (?, ?, ?, ?)
                        """, tripId, routeId, toStopId,
                        java.sql.Timestamp.from(departure.plus(2, ChronoUnit.HOURS)));
                jdbc.update("""
                        INSERT INTO leg_fare (trip_id, from_stop_id, to_stop_id, fare_amount_vnd)
                        VALUES (?, ?, ?, 100000)
                        """, tripId, fromStopId, toStopId);
                jdbc.update("""
                        INSERT INTO identity_account (account_id, email, password_hash, full_name,
                            phone, role, status)
                        VALUES (?, ?, 'test-hash', 'Test passenger', '0000000000', 'PASSENGER', 'ACTIVE')
                        """, accountId, "p08-" + accountId + "@example.test");
            });
            try (var executor = Executors.newFixedThreadPool(2)) {
                var p08 = executor.submit(() -> inTransaction(schema, () -> {
                    p08Pid.set(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    UUID discovered = port.discoverAssignedVehicleId(tripId);
                    assertThat(discovered).isEqualTo(vehicleId.get());
                    port.lockVehicle(discovered);
                    port.lockTrip(tripId);
                    Instant asOf = Instant.now().truncatedTo(ChronoUnit.MICROS);
                    var facts = port.verifyNewSaleAfterLocks(tripId, discovered, fromStopId,
                            toStopId, List.of(seatId.get()), asOf);
                    assertThat(facts.segmentFareAmountVnd()).isEqualTo(100000);
                    Instant expiresAt = asOf.plus(10, ChronoUnit.MINUTES);
                    jdbc.update("""
                            INSERT INTO booking (booking_id, passenger_account_id, trip_id,
                                from_stop_id, to_stop_id, from_stop_index, to_stop_index, status,
                                total_amount_vnd, hold_created_at, expires_at)
                            VALUES (?, ?, ?, ?, ?, 0, 1, 'Pending', 100000, ?, ?)
                            """, bookingId, accountId, tripId, fromStopId, toStopId,
                            java.sql.Timestamp.from(asOf), java.sql.Timestamp.from(expiresAt));
                    jdbc.update("""
                            INSERT INTO booking_seat (booking_seat_id, booking_id, physical_seat_id,
                                traveller_name, fare_amount_vnd)
                            VALUES (?, ?, ?, 'Test passenger', 100000)
                            """, bookingSeatId, bookingId, seatId.get());
                    jdbc.update("""
                            INSERT INTO seat_allocation (seat_allocation_id, booking_seat_id,
                                booking_id, trip_id, physical_seat_id, from_stop_index,
                                to_stop_index, kind, expires_at)
                            VALUES (?, ?, ?, ?, ?, 0, 1, 'Hold', ?)
                            """, allocationId, bookingSeatId, bookingId, tripId, seatId.get(),
                            java.sql.Timestamp.from(expiresAt));
                    p08WroteHold.countDown();
                    await(allowP08Commit);
                }));
                try {
                    assertThat(p08WroteHold.await(10, TimeUnit.SECONDS)).isTrue();
                    var a01 = executor.submit(() -> inTransaction(schema, () -> {
                        a01Pid.set(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                        a01Started.countDown();
                        vehicleManagement.patch(vehicleId.get(), null, null, false, null);
                    }));
                    assertThat(a01Started.await(10, TimeUnit.SECONDS)).isTrue();
                    awaitBlockedByP08(a01Pid.get(), p08Pid.get());
                    assertThat(a01.isDone()).isFalse();
                    inTransaction(schema, () -> assertThat(jdbc.queryForObject(
                            "SELECT is_active FROM vehicle WHERE vehicle_id = ?", Boolean.class,
                            vehicleId.get())).isTrue());
                    allowP08Commit.countDown();
                    p08.get(10, TimeUnit.SECONDS);
                    a01.get(10, TimeUnit.SECONDS);
                } finally {
                    allowP08Commit.countDown();
                }
            }
            inTransaction(schema, () -> {
                assertThat(jdbc.queryForObject("SELECT is_active FROM vehicle WHERE vehicle_id = ?",
                        Boolean.class, vehicleId.get())).isFalse();
                assertThat(jdbc.queryForObject("SELECT count(*) FROM booking WHERE booking_id = ?",
                        Long.class, bookingId)).isEqualTo(1);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM seat_allocation WHERE seat_allocation_id = ?",
                        Long.class, allocationId)).isEqualTo(1);
            });
            assertThatThrownBy(() -> inTransaction(schema, () -> {
                port.lockVehicle(vehicleId.get());
                port.lockTrip(tripId);
                port.verifyNewSaleAfterLocks(tripId, vehicleId.get(), fromStopId,
                        toStopId, List.of(seatId.get()), Instant.now().truncatedTo(ChronoUnit.MICROS));
            })).isInstanceOfSatisfying(TripOperationsException.class,
                    failure -> assertThat(failure.getCode())
                            .isEqualTo(TripOperationsErrorCode.VEHICLE_INACTIVE_FOR_NEW_SALE));
        } finally {
            jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
    }

    @Test
    void reassignmentAfterPreliminaryReadAbortsWholeTransaction() throws Exception {
        String schema = "trip_ops_" + UUID.randomUUID().toString().replace("-", "");
        UUID oldVehicle = UUID.fromString("10000000-0000-4000-8000-000000000001");
        UUID newVehicle = UUID.fromString("20000000-0000-4000-8000-000000000002");
        UUID routeId = UUID.randomUUID();
        UUID scheduleId = UUID.randomUUID();
        UUID tripId = UUID.randomUUID();
        UUID marker = UUID.randomUUID();
        var discovered = new CountDownLatch(1);
        var reassignmentCommitted = new CountDownLatch(1);
        var connectionA = new AtomicInteger();
        try {
            Flyway.configure().dataSource(dataSource).schemas(schema).defaultSchema(schema).load().migrate();
            inTransaction(schema, () -> {
                insertVehicle(oldVehicle);
                insertVehicle(newVehicle);
                jdbc.update("INSERT INTO route (route_id, route_code, route_name) VALUES (?, ?, 'Test route')",
                        routeId, "R-" + routeId);
                insertRouteStops(routeId);
                jdbc.update("""
                        INSERT INTO schedule (schedule_id, route_id, operating_days, first_stop_departure_time)
                        VALUES (?, ?, 'DAILY', TIME '08:00')
                        """, scheduleId, routeId);
                jdbc.update("""
                        INSERT INTO trip (trip_id, route_id, schedule_id, vehicle_id, departure_date, status)
                        VALUES (?, ?, ?, ?, DATE '2026-11-20', 'Scheduled')
                        """, tripId, routeId, scheduleId, oldVehicle);
            });
            try (var executor = Executors.newSingleThreadExecutor()) {
                var attempt = executor.submit(() -> {
                    try {
                        inTransaction(schema, () -> {
                            connectionA.set(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                            UUID preliminary = port.discoverAssignedVehicleId(tripId);
                            assertThat(preliminary).isEqualTo(oldVehicle);
                            discovered.countDown();
                            await(reassignmentCommitted);
                            jdbc.update("INSERT INTO stop (stop_id, stop_name, address) "
                                    + "VALUES (?, 'Rollback marker', 'Test')", marker);
                            port.lockVehicle(preliminary);
                            port.lockTrip(tripId);
                            port.verifyNewSaleAfterLocks(tripId, preliminary, UUID.randomUUID(),
                                    UUID.randomUUID(), List.of(UUID.randomUUID()),
                                    Instant.parse("2026-11-20T00:00:00Z"));
                        });
                        throw new AssertionError("Assignment drift was accepted");
                    } catch (TripOperationsException failure) {
                        return failure.getCode();
                    }
                });
                try {
                    assertThat(discovered.await(10, TimeUnit.SECONDS)).isTrue();
                    inTransaction(schema, () -> {
                        int connectionB = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                        assertThat(connectionB).isNotEqualTo(connectionA.get());
                        List.of(oldVehicle, newVehicle).stream()
                                .sorted(Comparator.comparing(UUID::toString))
                                .forEach(port::lockVehicle);
                        port.lockTrip(tripId);
                        assertThat(jdbc.update("UPDATE trip SET vehicle_id = ? WHERE trip_id = ?",
                                newVehicle, tripId)).isEqualTo(1);
                    });
                } finally {
                    reassignmentCommitted.countDown();
                }
                assertThat(attempt.get(10, TimeUnit.SECONDS)).isEqualTo(TripOperationsErrorCode.STALE_DISCOVERY);
            }
            inTransaction(schema, () -> {
                assertThat(jdbc.queryForObject("SELECT vehicle_id FROM trip WHERE trip_id = ?",
                        UUID.class, tripId)).isEqualTo(newVehicle);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM stop WHERE stop_id = ?",
                        Long.class, marker)).isZero();
            });
        } finally {
            jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
    }

    @Test
    void newSaleLocksVehicleThenTripAndExistingBookingLocksTripAlone() throws Exception {
        String schema = "trip_ops_" + UUID.randomUUID().toString().replace("-", "");
        UUID vehicleId = UUID.randomUUID();
        UUID routeId = UUID.randomUUID();
        UUID scheduleId = UUID.randomUUID();
        UUID tripId = UUID.randomUUID();
        try {
            Flyway.configure().dataSource(dataSource).schemas(schema).defaultSchema(schema).load().migrate();
            inTransaction(schema, () -> {
                jdbc.update("""
                        INSERT INTO vehicle (vehicle_id, vehicle_code, license_plate, vehicle_type,
                            capacity, layout_template, seat_layout_id)
                        VALUES (?, ?, ?, 'Test', 1, 'TEST_LAYOUT', ?)
                        """, vehicleId, "V-" + vehicleId, "P-" + vehicleId, UUID.randomUUID());
                jdbc.update("INSERT INTO route (route_id, route_code, route_name) VALUES (?, ?, 'Test route')",
                        routeId, "R-" + routeId);
                insertRouteStops(routeId);
                jdbc.update("""
                        INSERT INTO schedule (schedule_id, route_id, operating_days, first_stop_departure_time)
                        VALUES (?, ?, 'DAILY', TIME '08:00')
                        """, scheduleId, routeId);
                jdbc.update("""
                        INSERT INTO trip (trip_id, route_id, schedule_id, vehicle_id, departure_date, status)
                        VALUES (?, ?, ?, ?, DATE '2026-11-20', 'Scheduled')
                        """, tripId, routeId, scheduleId, vehicleId);
            });

            var vehicleHeld = new CountDownLatch(1);
            var continueToTrip = new CountDownLatch(1);
            var tripHeld = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            try (var executor = Executors.newSingleThreadExecutor()) {
                var writer = executor.submit(() -> inTransaction(schema, () -> {
                    port.lockVehicle(vehicleId);
                    vehicleHeld.countDown();
                    await(continueToTrip);
                    port.lockTrip(tripId);
                    tripHeld.countDown();
                    await(release);
                }));
                try {
                    assertThat(vehicleHeld.await(10, TimeUnit.SECONDS)).isTrue();
                    assertNowaitBlocked(schema, "vehicle", "vehicle_id", vehicleId);
                    continueToTrip.countDown();
                    assertThat(tripHeld.await(10, TimeUnit.SECONDS)).isTrue();
                    assertNowaitBlocked(schema, "trip", "trip_id", tripId);
                } finally {
                    continueToTrip.countDown();
                    release.countDown();
                }
                writer.get(10, TimeUnit.SECONDS);

                var existingHeld = new CountDownLatch(1);
                var releaseExisting = new CountDownLatch(1);
                var existing = executor.submit(() -> inTransaction(schema, () -> {
                    port.lockTrip(tripId);
                    existingHeld.countDown();
                    await(releaseExisting);
                }));
                try {
                    assertThat(existingHeld.await(10, TimeUnit.SECONDS)).isTrue();
                    assertNowaitBlocked(schema, "trip", "trip_id", tripId);
                    inTransaction(schema, () -> assertThat(jdbc.queryForObject(
                            "SELECT vehicle_id FROM vehicle WHERE vehicle_id = ? FOR UPDATE NOWAIT",
                            UUID.class, vehicleId)).isEqualTo(vehicleId));
                } finally {
                    releaseExisting.countDown();
                }
                existing.get(10, TimeUnit.SECONDS);
            }
        } finally {
            jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
    }

    private void assertNowaitBlocked(String schema, String table, String key, UUID id) {
        assertThatThrownBy(() -> inTransaction(schema, () -> jdbc.queryForObject(
                "SELECT " + key + " FROM " + table + " WHERE " + key + " = ? FOR UPDATE NOWAIT",
                UUID.class, id)))
                .isInstanceOf(DataAccessException.class)
                .satisfies(failure -> assertThat(sqlState(failure)).isEqualTo("55P03"));
    }

    private void inTransaction(String schema, Runnable action) {
        var transaction = new TransactionTemplate(transactionManager);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        transaction.executeWithoutResult(status -> {
            jdbc.execute("SET LOCAL search_path TO " + schema + ", public");
            action.run();
        });
    }

    private void insertVehicle(UUID vehicleId) {
        jdbc.update("""
                INSERT INTO vehicle (vehicle_id, vehicle_code, license_plate, vehicle_type,
                    capacity, layout_template, seat_layout_id)
                VALUES (?, ?, ?, 'Test', 1, 'TEST_LAYOUT', ?)
                """, vehicleId, "V-" + vehicleId, "P-" + vehicleId, UUID.randomUUID());
    }

    private void insertRouteStops(UUID routeId) {
        UUID firstStop = UUID.randomUUID();
        UUID lastStop = UUID.randomUUID();
        jdbc.update("INSERT INTO stop (stop_id, stop_name, address) VALUES (?, 'First', 'Test')", firstStop);
        jdbc.update("INSERT INTO stop (stop_id, stop_name, address) VALUES (?, 'Last', 'Test')", lastStop);
        jdbc.update("INSERT INTO route_stop (route_id, stop_id, stop_order) VALUES (?, ?, 0)", routeId, firstStop);
        jdbc.update("INSERT INTO route_stop (route_id, stop_id, stop_order) VALUES (?, ?, 1)", routeId, lastStop);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Lock test timed out");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }

    private void awaitBlockedByP08(int a01Pid, int p08Pid) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            Boolean blockedByP08 = jdbc.queryForObject("""
                    SELECT EXISTS (SELECT 1 FROM pg_stat_activity
                                   WHERE pid = ? AND wait_event_type = 'Lock'
                                     AND ? = ANY(pg_blocking_pids(pid)))
                    """, Boolean.class, a01Pid, p08Pid);
            if (Boolean.TRUE.equals(blockedByP08)) return;
            Thread.yield();
        }
        throw new IllegalStateException("A01 did not wait for the P08 Vehicle lock");
    }

    private static String sqlState(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql) return sql.getSQLState();
        }
        throw new IllegalStateException("Missing PostgreSQL SQLSTATE", failure);
    }
}
