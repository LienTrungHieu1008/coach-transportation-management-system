package vn.edu.team11.coach.trip.application;

import static org.assertj.core.api.Assertions.assertThat;
import static vn.edu.team11.coach.trip.application.A03Models.*;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties = {
        "spring.flyway.schemas=a03_generation_race_it",
        "spring.flyway.default-schema=a03_generation_race_it",
        "spring.datasource.hikari.schema=a03_generation_race_it"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class A03GenerationRaceIT {
    @Autowired A03ManagementService service;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @Autowired VehicleManagementService vehicleManagement;

    @AfterAll void cleanup() { jdbc.execute("DROP SCHEMA a03_generation_race_it CASCADE"); }

    private record Candidate(UUID route, UUID first, UUID last, UUID schedule, GenerationInput input) { }

    private Candidate candidate(UUID vehicle, LocalDate date) {
        UUID route = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID last = UUID.randomUUID();
        jdbc.update("INSERT INTO route(route_id, route_code, route_name) VALUES (?, ?, 'Independent race route')",
                route, "R-" + route);
        jdbc.update("INSERT INTO stop(stop_id, stop_name, address) VALUES (?, 'A', 'A')", first);
        jdbc.update("INSERT INTO stop(stop_id, stop_name, address) VALUES (?, 'B', 'B')", last);
        jdbc.update("INSERT INTO route_stop(route_id, stop_id, stop_order) VALUES (?, ?, 0)", route, first);
        jdbc.update("INSERT INTO route_stop(route_id, stop_id, stop_order) VALUES (?, ?, 1)", route, last);
        UUID schedule = service.createSchedule(new ScheduleInput(route, date, date,
                Set.of(date.getDayOfWeek()), LocalTime.of(8, 0))).scheduleId();
        return new Candidate(route, first, last, schedule,
                new GenerationInput(schedule, vehicle, date, date,
                        List.of(new StopTiming(first, null, 0L), new StopTiming(last, 60L, null)),
                        List.of(new LegFare(first, last, 0L))));
    }

    private UUID vehicle() {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO vehicle(vehicle_id, vehicle_code, license_plate, vehicle_type, capacity,
                                    layout_template, seat_layout_id) VALUES (?, ?, ?, 'Coach', 1, 'Race', ?)
                """, id, "V-" + id, "P-" + id, UUID.randomUUID());
        jdbc.update("""
                INSERT INTO physical_seat(physical_seat_id, vehicle_id, seat_code, deck, seat_row, seat_column)
                VALUES (?, ?, '1A', 0, 0, 0)
                """, UUID.randomUUID(), id);
        return id;
    }

    @Test void independentRoutesContendOnlyOnVehicleThenRejectOverlap() throws Exception {
        UUID vehicle = vehicle();
        LocalDate date = LocalDate.of(2026, 12, 21);
        Candidate first = candidate(vehicle, date);
        Candidate second = candidate(vehicle, date);
        assertThat(first.route()).isNotEqualTo(second.route());
        assertThat(List.of(first.first(), first.last())).doesNotContain(second.first(), second.last());
        var tx = new TransactionTemplate(transactions);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.setTimeout(20);
        var vehicleHeld = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var secondStarted = new CountDownLatch(1);
        var holderPid = new AtomicInteger();
        var waiterPid = new AtomicInteger();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var holder = pool.submit(() -> tx.execute(status -> {
                holderPid.set(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                jdbc.queryForObject("SELECT route_id FROM route WHERE route_id = ? FOR UPDATE", UUID.class, first.route());
                for (UUID id : java.util.stream.Stream.of(first.first(), first.last())
                        .sorted(java.util.Comparator.comparing(UUID::toString)).toList()) {
                    jdbc.queryForObject("SELECT stop_id FROM stop WHERE stop_id = ? FOR UPDATE", UUID.class, id);
                }
                jdbc.queryForObject("SELECT schedule_id FROM schedule WHERE schedule_id = ? FOR UPDATE",
                        UUID.class, first.schedule());
                jdbc.queryForObject("SELECT vehicle_id FROM vehicle WHERE vehicle_id = ? FOR UPDATE", UUID.class, vehicle);
                vehicleHeld.countDown();
                try { assertThat(release.await(15, TimeUnit.SECONDS)).isTrue(); }
                catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw new IllegalStateException(ex); }
                return service.confirm(first.input()).size();
            }));
            assertThat(vehicleHeld.await(10, TimeUnit.SECONDS)).isTrue();
            var waiter = pool.submit(() -> {
                try {
                    return tx.execute(status -> {
                        waiterPid.set(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                        secondStarted.countDown();
                        return service.confirm(second.input()).size();
                    });
                } catch (A03Failure failure) { return failure.code(); }
            });
            assertThat(secondStarted.await(10, TimeUnit.SECONDS)).isTrue();
            boolean blockedByVehicleHolder = false;
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (System.nanoTime() < deadline && !blockedByVehicleHolder) {
                blockedByVehicleHolder = Boolean.TRUE.equals(jdbc.queryForObject(
                        "SELECT ? = ANY(pg_blocking_pids(?))", Boolean.class, holderPid.get(), waiterPid.get()));
                if (!blockedByVehicleHolder) Thread.sleep(25);
            }
            release.countDown();
            assertThat(blockedByVehicleHolder).as("Vehicle holder PID %s blocks waiter PID %s",
                    holderPid.get(), waiterPid.get()).isTrue();
            assertThat(holder.get(20, TimeUnit.SECONDS)).isEqualTo(1);
            assertThat(waiter.get(20, TimeUnit.SECONDS)).isEqualTo("VEHICLE_TIME_CONFLICT");
        } finally { release.countDown(); }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM trip WHERE schedule_id IN (?, ?)",
                Integer.class, first.schedule(), second.schedule())).isEqualTo(1);
    }

    @Test void a01DeactivationWinsVehicleLockBeforeA03Assignment() throws Exception {
        UUID vehicle = vehicleManagement.create("A03-A01-" + UUID.randomUUID(),
                "A03-PLATE-" + UUID.randomUUID(), "SEATED_29").vehicleId();
        Candidate candidate = candidate(vehicle, LocalDate.of(2026, 12, 21));
        var tx = new TransactionTemplate(transactions);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.setTimeout(20);
        var deactivated = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var assignmentStarted = new CountDownLatch(1);
        var a01Pid = new AtomicInteger();
        var a03Pid = new AtomicInteger();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a01 = pool.submit(() -> tx.execute(status -> {
                a01Pid.set(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                vehicleManagement.patch(vehicle, null, null, false, null);
                deactivated.countDown();
                try { assertThat(release.await(15, TimeUnit.SECONDS)).isTrue(); }
                catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw new IllegalStateException(ex); }
                return 1;
            }));
            assertThat(deactivated.await(10, TimeUnit.SECONDS)).isTrue();
            var a03 = pool.submit(() -> {
                try {
                    return tx.execute(status -> {
                        a03Pid.set(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                        assignmentStarted.countDown();
                        return service.confirm(candidate.input()).size();
                    });
                } catch (A03Failure failure) { return failure.code(); }
            });
            assertThat(assignmentStarted.await(10, TimeUnit.SECONDS)).isTrue();
            boolean blocked = false;
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (System.nanoTime() < deadline && !blocked) {
                blocked = Boolean.TRUE.equals(jdbc.queryForObject(
                        "SELECT ? = ANY(pg_blocking_pids(?))", Boolean.class, a01Pid.get(), a03Pid.get()));
                if (!blocked) Thread.sleep(25);
            }
            release.countDown();
            assertThat(blocked).as("A01 PID %s blocks A03 PID %s", a01Pid.get(), a03Pid.get()).isTrue();
            assertThat(a01.get(20, TimeUnit.SECONDS)).isEqualTo(1);
            assertThat(a03.get(20, TimeUnit.SECONDS)).isEqualTo("VEHICLE_INACTIVE_OR_INCOMPLETE");
        } finally { release.countDown(); }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM trip WHERE schedule_id = ?",
                Integer.class, candidate.schedule())).isZero();
    }

    @Test void competingConfirmationsSerializeOnRouteAndRejectDuplicate() throws Exception {
        UUID route = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID last = UUID.randomUUID();
        UUID vehicle = UUID.randomUUID();
        jdbc.update("INSERT INTO route(route_id, route_code, route_name) VALUES (?, ?, 'Race')", route, "R-" + route);
        jdbc.update("INSERT INTO stop(stop_id, stop_name, address) VALUES (?, 'A', 'A')", first);
        jdbc.update("INSERT INTO stop(stop_id, stop_name, address) VALUES (?, 'B', 'B')", last);
        jdbc.update("INSERT INTO route_stop(route_id, stop_id, stop_order) VALUES (?, ?, 0)", route, first);
        jdbc.update("INSERT INTO route_stop(route_id, stop_id, stop_order) VALUES (?, ?, 1)", route, last);
        jdbc.update("""
                INSERT INTO vehicle(vehicle_id, vehicle_code, license_plate, vehicle_type, capacity,
                                    layout_template, seat_layout_id) VALUES (?, ?, ?, 'Coach', 1, 'Race', ?)
                """, vehicle, "V-" + vehicle, "P-" + vehicle, UUID.randomUUID());
        jdbc.update("""
                INSERT INTO physical_seat(physical_seat_id, vehicle_id, seat_code, deck, seat_row, seat_column)
                VALUES (?, ?, '1A', 0, 0, 0)
                """, UUID.randomUUID(), vehicle);
        LocalDate date = LocalDate.of(2026, 12, 21);
        UUID schedule = service.createSchedule(new ScheduleInput(route, date, date,
                Set.of(DayOfWeek.MONDAY), LocalTime.of(8, 0))).scheduleId();
        GenerationInput input = new GenerationInput(schedule, vehicle, date, date,
                List.of(new StopTiming(first, null, 0L), new StopTiming(last, 60L, null)),
                List.of(new LegFare(first, last, 0L)));
        TransactionTemplate tx = new TransactionTemplate(transactions);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.setTimeout(20);
        CountDownLatch firstLocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch secondReady = new CountDownLatch(1);
        AtomicInteger firstPid = new AtomicInteger();
        AtomicInteger secondPid = new AtomicInteger();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var firstResult = pool.submit(() -> tx.execute(status -> {
                firstPid.set(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                jdbc.queryForObject("SELECT route_id FROM route WHERE route_id = ? FOR UPDATE", UUID.class, route);
                for (UUID stopId : java.util.stream.Stream.of(first, last)
                        .sorted(java.util.Comparator.comparing(UUID::toString)).toList()) {
                    jdbc.queryForObject("SELECT stop_id FROM stop WHERE stop_id = ? FOR UPDATE", UUID.class, stopId);
                }
                jdbc.queryForObject("SELECT schedule_id FROM schedule WHERE schedule_id = ? FOR UPDATE", UUID.class, schedule);
                firstLocked.countDown();
                try { assertThat(release.await(15, TimeUnit.SECONDS)).isTrue(); }
                catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw new IllegalStateException(ex); }
                return service.confirm(input).size();
            }));
            assertThat(firstLocked.await(10, TimeUnit.SECONDS)).isTrue();
            var secondResult = pool.submit(() -> {
                try {
                    return tx.execute(status -> {
                        secondPid.set(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                        secondReady.countDown();
                        return service.confirm(input).size();
                    });
                } catch (A03Failure failure) { return failure.code(); }
            });
            assertThat(secondReady.await(10, TimeUnit.SECONDS)).isTrue();
            boolean observed = false;
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (System.nanoTime() < deadline && !observed) {
                observed = Boolean.TRUE.equals(jdbc.queryForObject(
                        "SELECT ? = ANY(pg_blocking_pids(?))", Boolean.class, firstPid.get(), secondPid.get()));
                if (!observed) Thread.sleep(25);
            }
            release.countDown();
            assertThat(observed).as("PostgreSQL backend %s blocked by %s", secondPid, firstPid).isTrue();
            assertThat(firstResult.get(20, TimeUnit.SECONDS)).isEqualTo(1);
            assertThat(secondResult.get(20, TimeUnit.SECONDS)).isEqualTo("DUPLICATE_GENERATION");
        } finally { release.countDown(); }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM trip WHERE schedule_id = ?", Integer.class, schedule))
                .isEqualTo(1);
    }
}
