package vn.edu.team11.coach.trip.application;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.SqlConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.team11.coach.trip.application.RouteStopManagementService.RouteInput;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
        "spring.flyway.schemas=a02_stop_concurrency_it",
        "spring.flyway.default-schema=a02_stop_concurrency_it",
        "spring.datasource.hikari.schema=a02_stop_concurrency_it"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Sql(scripts = "/fixtures/trip_demo.sql", config = @SqlConfig(transactionMode = SqlConfig.TransactionMode.ISOLATED))
@Sql(scripts = "/fixtures/a02_concurrency_cleanup.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD,
        config = @SqlConfig(transactionMode = SqlConfig.TransactionMode.ISOLATED))
class RouteStopConcurrencyIT {
    @AfterAll
    void dropOwnedSchema() { jdbc.execute("DROP SCHEMA a02_stop_concurrency_it CASCADE"); }
    private static final UUID ROUTE = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID STOP_A = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID STOP_B = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID DAY_TRIP = UUID.fromString("11111111-1111-4111-8111-111111111111");

    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @Autowired RouteStopManagementService service;

    @Test
    void tripAssignmentWaitsForStopDeactivationThenRejectsIt() throws Exception {
        UUID newTrip = UUID.randomUUID();
        assignmentWaitsForStopDeactivation("""
                INSERT INTO trip(trip_id, route_id, schedule_id, vehicle_id, departure_date, status)
                SELECT ?, route_id, schedule_id, vehicle_id, departure_date, status
                FROM trip WHERE trip_id = ?
                """, newTrip, DAY_TRIP);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM trip WHERE trip_id = ?", Long.class, newTrip)).isZero();
    }

    @Test
    void scheduleAssignmentWaitsForStopDeactivationThenRejectsIt() throws Exception {
        UUID newSchedule = UUID.randomUUID();
        assignmentWaitsForStopDeactivation("""
                INSERT INTO schedule(schedule_id, route_id, operating_days, first_stop_departure_time)
                VALUES (?, ?, 'DAILY', TIME '09:00')
                """, newSchedule, ROUTE);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM schedule WHERE schedule_id = ?", Long.class, newSchedule)).isZero();
    }

    private void assignmentWaitsForStopDeactivation(String assignmentSql, Object... values) throws Exception {
        CountDownLatch deactivated = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch assignmentStarted = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            AtomicInteger retireBackendPid = new AtomicInteger();
            Future<?> retire = workers.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
                retireBackendPid.set(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                jdbc.update("UPDATE stop SET is_active = FALSE WHERE stop_id = ?", STOP_B);
                deactivated.countDown();
                await(release);
            }));
            AtomicInteger assignmentBackendPid = new AtomicInteger();
            Future<?> assign = null;
            try {
                assertThat(deactivated.await(10, TimeUnit.SECONDS)).isTrue();
                assign = workers.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
                    assignmentBackendPid.set(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    assignmentStarted.countDown();
                    jdbc.update(assignmentSql, values);
                }));
                assertThat(assignmentStarted.await(10, TimeUnit.SECONDS)).isTrue();
                assertThat(awaitPostgresLockWait(assignmentBackendPid.get(), retireBackendPid.get()))
                        .as("assignment must be waiting on the stop deactivation transaction's PostgreSQL lock")
                        .isTrue();
            } finally {
                release.countDown();
            }
            retire.get(10, TimeUnit.SECONDS);
            Future<?> completedAssignment = assign;
            assertThat(completedAssignment).isNotNull();
            assertThatThrownBy(() -> completedAssignment.get(10, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .hasCauseInstanceOf(DataIntegrityViolationException.class);
        }
    }

    @Test
    void tripAssignmentWaitsForRouteStopUpdateThenRejectsNoncontiguousOrder() throws Exception {
        UUID route = service.createRoute(new RouteInput("RACE-" + UUID.randomUUID(), "Race", List.of(STOP_A, STOP_B), true)).id();
        UUID schedule = UUID.randomUUID();
        UUID newTrip = UUID.randomUUID();
        jdbc.update("INSERT INTO schedule(schedule_id, route_id, operating_days, first_stop_departure_time) VALUES (?, ?, 'DAILY', TIME '09:00')",
                schedule, route);
        CountDownLatch changed = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch assignmentStarted = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            AtomicInteger updateBackendPid = new AtomicInteger();
            Future<?> update = workers.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
                updateBackendPid.set(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                jdbc.update("UPDATE route_stop SET stop_order = 2 WHERE route_id = ? AND stop_id = ?", route, STOP_B);
                changed.countDown();
                await(release);
            }));
            AtomicInteger assignmentBackendPid = new AtomicInteger();
            Future<?> assign = null;
            try {
                assertThat(changed.await(10, TimeUnit.SECONDS)).isTrue();
                assign = workers.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
                    assignmentBackendPid.set(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    assignmentStarted.countDown();
                    jdbc.update("""
                            INSERT INTO trip(trip_id, route_id, schedule_id, vehicle_id, departure_date, status)
                            SELECT ?, ?, ?, vehicle_id, departure_date, status FROM trip WHERE trip_id = ?
                            """, newTrip, route, schedule, DAY_TRIP);
                }));
                assertThat(assignmentStarted.await(10, TimeUnit.SECONDS)).isTrue();
                assertThat(awaitPostgresLockWait(assignmentBackendPid.get(), updateBackendPid.get()))
                        .as("trip assignment must be waiting on the route-stop update's PostgreSQL lock")
                        .isTrue();
            } finally {
                release.countDown();
            }
            update.get(10, TimeUnit.SECONDS);
            Future<?> completedAssignment = assign;
            assertThat(completedAssignment).isNotNull();
            assertThatThrownBy(() -> completedAssignment.get(10, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .hasCauseInstanceOf(DataIntegrityViolationException.class);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM trip WHERE trip_id = ?", Long.class, newTrip)).isZero();
        }
    }

    @Test
    void reversedStopInputLocksLowestCanonicalUuidBeforeHigherStop() throws Exception {
        CountDownLatch stopALocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch createStarted = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            AtomicInteger holderPid = new AtomicInteger();
            Future<?> holder = workers.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
                holderPid.set(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                jdbc.queryForObject("SELECT stop_id FROM stop WHERE stop_id = ? FOR UPDATE", UUID.class, STOP_A);
                stopALocked.countDown();
                await(release);
            }));

            AtomicInteger creatorPid = new AtomicInteger();
            Future<RouteStopManagementService.RouteView> created = null;
            try {
                assertThat(stopALocked.await(10, TimeUnit.SECONDS)).isTrue();
                created = workers.submit(() -> new TransactionTemplate(transactions).execute(status -> {
                    creatorPid.set(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    createStarted.countDown();
                    return service.createRoute(new RouteInput(
                            "REV-" + UUID.randomUUID(), "Reversed", List.of(STOP_B, STOP_A), true));
                }));
                assertThat(createStarted.await(10, TimeUnit.SECONDS)).isTrue();
                assertThat(awaitPostgresLockWait(creatorPid.get(), holderPid.get()))
                        .as("createRoute with [STOP_B, STOP_A] must block on STOP_A before locking STOP_B")
                        .isTrue();

                // Prove STOP_B is not locked while createRoute is waiting on STOP_A.
                UUID unlockedStopB = new TransactionTemplate(transactions).execute(status ->
                        jdbc.queryForObject("SELECT stop_id FROM stop WHERE stop_id = ? FOR UPDATE NOWAIT",
                                UUID.class, STOP_B));
                assertThat(unlockedStopB).isEqualTo(STOP_B);
            } finally {
                release.countDown();
            }

            holder.get(10, TimeUnit.SECONDS);
            RouteStopManagementService.RouteView routeView = created.get(10, TimeUnit.SECONDS);
            assertThat(routeView.stops())
                    .extracting(RouteStopManagementService.RouteStopView::id)
                    .containsExactly(STOP_B, STOP_A);
            assertThat(routeView.stops())
                    .extracting(RouteStopManagementService.RouteStopView::order)
                    .containsExactly(0, 1);
        }
    }

    @Test
    void concurrentReversedStopUpdatesCompleteWithoutDeadlock() throws Exception {
        UUID extraStop = service.createStop(new RouteStopManagementService.StopInput("Extra", "Addr", true)).id();
        UUID routeOne = service.createRoute(new RouteInput(
                "CONC-1-" + UUID.randomUUID(), "Route 1", List.of(STOP_A, extraStop), true)).id();
        UUID routeTwo = service.createRoute(new RouteInput(
                "CONC-2-" + UUID.randomUUID(), "Route 2", List.of(extraStop, STOP_B), true)).id();

        try (var workers = Executors.newFixedThreadPool(2)) {
            for (int round = 0; round < 5; round++) {
                List<UUID> orderOne = round % 2 == 0 ? List.of(STOP_A, STOP_B) : List.of(STOP_B, STOP_A);
                List<UUID> orderTwo = round % 2 == 0 ? List.of(STOP_B, STOP_A) : List.of(STOP_A, STOP_B);
                CyclicBarrier startTogether = new CyclicBarrier(2);

                Future<RouteStopManagementService.RouteView> f1 = workers.submit(() -> {
                    startTogether.await(10, TimeUnit.SECONDS);
                    return service.updateRoute(routeOne, new RouteInput("CONC-1", "Route 1", orderOne, true));
                });
                Future<RouteStopManagementService.RouteView> f2 = workers.submit(() -> {
                    startTogether.await(10, TimeUnit.SECONDS);
                    return service.updateRoute(routeTwo, new RouteInput("CONC-2", "Route 2", orderTwo, true));
                });

                RouteStopManagementService.RouteView r1 = f1.get(10, TimeUnit.SECONDS);
                RouteStopManagementService.RouteView r2 = f2.get(10, TimeUnit.SECONDS);
                assertThat(r1.stops()).extracting(RouteStopManagementService.RouteStopView::id)
                        .containsExactlyElementsOf(orderOne);
                assertThat(r2.stops()).extracting(RouteStopManagementService.RouteStopView::id)
                        .containsExactlyElementsOf(orderTwo);
            }
        }
    }

    private static void await(CountDownLatch release) {
        try { assertThat(release.await(10, TimeUnit.SECONDS)).isTrue(); }
        catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new AssertionError(error); }
    }

    private boolean awaitPostgresLockWait(int backendPid, int expectedBlockingBackendPid) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        do {
            Boolean waiting = jdbc.queryForObject("""
                    SELECT EXISTS (
                        SELECT 1 FROM pg_stat_activity
                        WHERE pid = ?
                          AND wait_event_type = 'Lock'
                          AND ? = ANY(pg_blocking_pids(pid))
                    )
                    """, Boolean.class, backendPid, expectedBlockingBackendPid);
            if (Boolean.TRUE.equals(waiting)) return true;
            try {
                TimeUnit.MILLISECONDS.sleep(10);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while awaiting PostgreSQL lock contention", exception);
            }
        } while (System.nanoTime() < deadline);
        return false;
    }
}
