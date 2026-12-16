package vn.edu.team11.coach.trip.application;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.SqlConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.team11.coach.trip.application.RouteStopManagementService.Failure;
import vn.edu.team11.coach.trip.application.RouteStopManagementService.RouteInput;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
        "spring.flyway.schemas=a02_assignment_race_it",
        "spring.flyway.default-schema=a02_assignment_race_it",
        "spring.datasource.hikari.schema=a02_assignment_race_it"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Sql(scripts = "/fixtures/trip_demo.sql", config = @SqlConfig(transactionMode = SqlConfig.TransactionMode.ISOLATED))
@Sql(scripts = "/fixtures/a02_concurrency_cleanup.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD,
        config = @SqlConfig(transactionMode = SqlConfig.TransactionMode.ISOLATED))
class RouteAssignmentRaceIT {
    @AfterAll
    void dropOwnedSchema() { jdbc.execute("DROP SCHEMA a02_assignment_race_it CASCADE"); }
    @Autowired RouteStopManagementService service;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;

    @Test
    void tripAssignmentWinsRaceAndStructuralChangeIsRejected() throws Exception {
        UUID a = UUID.fromString("22222222-2222-4222-8222-222222222222");
        UUID b = UUID.fromString("33333333-3333-4333-8333-333333333333");
        UUID route = service.createRoute(new RouteInput("RACE-" + UUID.randomUUID(), "Race", List.of(a, b), true)).id();
        UUID schedule = UUID.randomUUID();
        jdbc.update("INSERT INTO schedule(schedule_id, route_id, operating_days, first_stop_departure_time) VALUES (?, ?, 'DAILY', TIME '09:00')",
                schedule, route);
        CountDownLatch assigned = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger writerBackendPid = new AtomicInteger();
        try (var workers = Executors.newFixedThreadPool(2)) {
            var writer = workers.submit(() -> {
                new TransactionTemplate(transactions).executeWithoutResult(status -> {
                    writerBackendPid.set(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    jdbc.update("""
                            INSERT INTO trip(trip_id, route_id, schedule_id, vehicle_id, departure_date, status)
                            SELECT ?, ?, ?, vehicle_id, departure_date, status FROM trip LIMIT 1
                            """, UUID.randomUUID(), route, schedule);
                    assigned.countDown();
                    try { assertThat(release.await(10, TimeUnit.SECONDS)).isTrue(); }
                    catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new AssertionError(e); }
                });
                return true;
            });
            AtomicInteger updaterBackendPid = new AtomicInteger();
            CountDownLatch updaterStarted = new CountDownLatch(1);
            var routeCode = service.route(route).code();
            Future<?> updater = null;
            try {
                assertThat(assigned.await(10, TimeUnit.SECONDS)).isTrue();
                updater = workers.submit(() -> new TransactionTemplate(transactions).execute(status -> {
                    updaterBackendPid.set(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    updaterStarted.countDown();
                    return service.updateRoute(route,
                            new RouteInput(routeCode, "Changed", List.of(b, a), true));
                }));
                assertThat(updaterStarted.await(10, TimeUnit.SECONDS)).isTrue();
                assertThat(awaitPostgresLockWait(updaterBackendPid.get(), writerBackendPid.get()))
                        .as("route updater must be waiting on the trip assignment transaction's PostgreSQL lock")
                        .isTrue();
            } finally {
                release.countDown();
            }
            assertThat(writer.get(10, TimeUnit.SECONDS)).isTrue();
            Future<?> completedUpdater = updater;
            assertThat(completedUpdater).isNotNull();
            assertThatThrownBy(() -> completedUpdater.get(10, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(Failure.class);
            assertThat(service.route(route).everAssigned()).isTrue();
        }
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
