package vn.edu.team11.coach.trip.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.jdbc.datasource.init.ScriptStatementFailedException;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.SqlConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.team11.coach.trip.contract.TripQueryPort;

/** Tests the Trip adapter's participation in a caller snapshot, not Booking integration. */
@SpringBootTest(properties = {
        "spring.flyway.schemas=a02_query_snapshot_it",
        "spring.flyway.default-schema=a02_query_snapshot_it",
        "spring.datasource.hikari.schema=a02_query_snapshot_it"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Sql(scripts = "/fixtures/trip_demo.sql",
        config = @SqlConfig(transactionMode = SqlConfig.TransactionMode.ISOLATED))
@Sql(scripts = "/fixtures/trip_snapshot_cleanup.sql",
        executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD,
        config = @SqlConfig(transactionMode = SqlConfig.TransactionMode.ISOLATED))
class PostgresTripQuerySnapshotIT {
    @AfterAll
    void dropOwnedSchema() { jdbc.execute("DROP SCHEMA a02_query_snapshot_it CASCADE"); }

    private static final UUID TRIP = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID STOP_A = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID STOP_B = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID SEAT_A1 = UUID.fromString("77777777-7777-4777-8777-777777777777");
    private static final Instant AS_OF = Instant.parse("2026-11-20T00:00:00Z");
    private static final Instant ORIGINAL_CUTOFF = Instant.parse("2026-11-20T01:30:00Z");
    private static final Instant UPDATED_CUTOFF = Instant.parse("2026-11-20T02:30:00Z");

    @Autowired
    private TripQueryPort port;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void callerSnapshotSurvivesConcurrentCommitAndNewTransactionSeesUpdate() {
        // No test-managed outer transaction: the fixture must be committed for both connections.
        TransactionTemplate reader = new TransactionTemplate(transactionManager);
        reader.setReadOnly(true);
        reader.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        reader.setTimeout(30);
        CountDownLatch snapshotRead = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<Integer> writer = executor.submit(() -> {
                assertThat(snapshotRead.await(15, TimeUnit.SECONDS))
                        .as("reader must establish the snapshot before writer updates").isTrue();
                TransactionTemplate write = new TransactionTemplate(transactionManager);
                write.setTimeout(15);
                // Completion of execute means the write has COMMITTED, not just issued UPDATE.
                return write.execute(status -> {
                    jdbc.execute("SET LOCAL statement_timeout = '10s'");
                    Integer connectionId = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                    assertThat(jdbc.update("""
                            UPDATE trip_stop
                            SET planned_departure_time = planned_departure_time + INTERVAL '1 hour'
                            WHERE trip_id = ? AND stop_id = ?
                            """, TRIP, STOP_A)).isEqualTo(1);
                    return connectionId;
                });
            });

            try {
                reader.executeWithoutResult(status -> {
                    Integer readerConnection = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                    assertSnapshot("A1", ORIGINAL_CUTOFF);
                    snapshotRead.countDown();
                    assertThat(awaitCommit(writer)).as("writer uses a different PostgreSQL connection")
                            .isNotNull().isNotEqualTo(readerConnection);
                    assertSnapshot("A1", ORIGINAL_CUTOFF);
                });

                reader.executeWithoutResult(status -> assertSnapshot("A1", UPDATED_CUTOFF));
            } finally {
                // Unblock the worker on an early assertion failure before executor.close joins it.
                snapshotRead.countDown();
            }
        }
    }

    @Test
    void cleanupAbortsWithoutDeletingFixtureOrUnrelatedData() {
        UUID unrelatedStop = UUID.randomUUID();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbc.update("INSERT INTO stop(stop_id, stop_name, address) VALUES (?, 'Unrelated', 'Must remain')",
                    unrelatedStop);
            jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) connection -> {
                var savepoint = connection.setSavepoint();
                try {
                    assertThatThrownBy(() -> ScriptUtils.executeSqlScript(connection,
                            new EncodedResource(new ClassPathResource("fixtures/trip_snapshot_cleanup.sql"))))
                            .isInstanceOf(ScriptStatementFailedException.class);
                } finally {
                    connection.rollback(savepoint);
                    connection.releaseSavepoint(savepoint);
                }
                return null;
            });

            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trip", Integer.class)).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM physical_seat", Integer.class)).isEqualTo(6);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM stop WHERE stop_id = ?",
                    Integer.class, unrelatedStop)).isEqualTo(1);
            jdbc.update("DELETE FROM stop WHERE stop_id = ?", unrelatedStop);
        });
    }

    private void assertSnapshot(String label, Instant cutoff) {
        var facts = port.getSeatAvailabilityFacts(TRIP, STOP_A, STOP_B, AS_OF);
        assertThat(facts.seatLayout().seats())
                .filteredOn(seat -> seat.physicalSeatId().equals(SEAT_A1))
                .extracting(seat -> seat.label())
                .containsExactly(label);
        assertThat(facts.bookingClosesAt()).isEqualTo(cutoff);
    }

    private static Integer awaitCommit(Future<Integer> writer) {
        try {
            return writer.get(20, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while awaiting writer commit", exception);
        } catch (ExecutionException | TimeoutException exception) {
            throw new AssertionError("Writer did not commit successfully", exception);
        }
    }
}
