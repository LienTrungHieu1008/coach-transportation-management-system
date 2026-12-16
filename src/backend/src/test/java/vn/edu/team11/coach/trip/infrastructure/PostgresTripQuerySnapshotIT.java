package vn.edu.team11.coach.trip.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.jdbc.datasource.init.ScriptStatementFailedException;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.SqlConfig;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.team11.coach.trip.contract.OperationalTripFacts;
import vn.edu.team11.coach.trip.contract.TripHistoryFacts;
import vn.edu.team11.coach.trip.contract.TripHistoryKey;
import vn.edu.team11.coach.trip.contract.TripQueryErrorCode;
import vn.edu.team11.coach.trip.contract.TripQueryException;
import vn.edu.team11.coach.trip.contract.TripQueryPort;
import vn.edu.team11.coach.trip.contract.TripStatus;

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
    private static final UUID OVERNIGHT_TRIP = UUID.fromString("11111111-1111-4111-8111-111111111112");
    private static final UUID STOP_A = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID STOP_B = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID STOP_C = UUID.fromString("99999999-9999-4999-8999-999999999999");
    private static final UUID ROUTE = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID VEHICLE = UUID.fromString("66666666-6666-4666-8666-666666666666");
    private static final TripHistoryKey DAY_JOURNEY = new TripHistoryKey(TRIP, STOP_A, STOP_B);
    private static final String DEMO_ROUTE_NAME = "Demo Route A-B-C";
    private static final TripHistoryFacts DAY_HISTORY =
            new TripHistoryFacts(DAY_JOURNEY, DEMO_ROUTE_NAME, "Demo Stop A", "Demo Stop B");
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
    void historyReturnsNamesForOneJourneyAndPreservesKeysInABatch() {
        var dayLongJourney = new TripHistoryKey(TRIP, STOP_A, STOP_C);
        var overnightJourney = new TripHistoryKey(OVERNIGHT_TRIP, STOP_B, STOP_C);
        historyReader().executeWithoutResult(status -> {
            assertThat(port.getHistoryFacts(List.of(DAY_JOURNEY)))
                    .hasSize(1).containsEntry(DAY_JOURNEY, DAY_HISTORY);
            assertThat(port.getHistoryFacts(List.of(DAY_JOURNEY, overnightJourney, dayLongJourney, DAY_JOURNEY)))
                    .hasSize(3)
                    .containsEntry(DAY_JOURNEY, DAY_HISTORY)
                    .containsEntry(dayLongJourney,
                            new TripHistoryFacts(dayLongJourney, DEMO_ROUTE_NAME, "Demo Stop A", "Demo Stop C"))
                    .containsEntry(overnightJourney,
                            new TripHistoryFacts(overnightJourney, DEMO_ROUTE_NAME, "Demo Stop B", "Demo Stop C"));
        });
    }

    @Test
    void historyOmitsMissingTripsAndStopsAndInvalidSegments() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbc.update("DELETE FROM leg_fare WHERE trip_id = ? AND to_stop_id = ?", TRIP, STOP_C);
            jdbc.update("DELETE FROM trip_stop WHERE trip_id = ? AND stop_id = ?", TRIP, STOP_C);
        });

        var missingTrip = new TripHistoryKey(UUID.randomUUID(), STOP_A, STOP_B);
        var missingStop = new TripHistoryKey(TRIP, STOP_A, UUID.randomUUID());
        var stopNotOnTrip = new TripHistoryKey(TRIP, STOP_A, STOP_C);
        var reversed = new TripHistoryKey(TRIP, STOP_B, STOP_A);
        var sameStop = new TripHistoryKey(TRIP, STOP_A, STOP_A);
        historyReader().executeWithoutResult(status ->
                assertThat(port.getHistoryFacts(List.of(
                        missingTrip, missingStop, stopNotOnTrip, reversed, sameStop, DAY_JOURNEY)))
                        .hasSize(1).containsEntry(DAY_JOURNEY, DAY_HISTORY));
    }

    @Test
    void historyOmitsTripWhenRouteCannotBeResolved() {
        // The fixture's foreign keys prevent an orphan Trip. Hide its Route from this reader only.
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbc.execute("CREATE SCHEMA a02_hidden_history_route_it");
            jdbc.execute("""
                    CREATE VIEW a02_hidden_history_route_it.route AS
                    SELECT route_id, route_name FROM a02_query_snapshot_it.route WHERE false
                    """);
        });
        try {
            historyReader().executeWithoutResult(status -> {
                jdbc.execute("SET LOCAL search_path TO a02_hidden_history_route_it, a02_query_snapshot_it");
                assertThat(port.getHistoryFacts(List.of(DAY_JOURNEY))).isEmpty();
            });
        } finally {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                jdbc.execute("DROP VIEW a02_hidden_history_route_it.route");
                jdbc.execute("DROP SCHEMA a02_hidden_history_route_it");
            });
        }
    }

    @ParameterizedTest
    @EnumSource(TripStatus.class)
    void historyReadsEveryTripStatusWithInactiveResourcesAndPastCutoff(TripStatus tripStatus) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbc.update("UPDATE trip SET status = ? WHERE trip_id = ?", tripStatus.name(), TRIP);
            jdbc.update("UPDATE vehicle SET is_active = false WHERE vehicle_id = ?", VEHICLE);
            jdbc.update("UPDATE route SET is_active = false WHERE route_id = ?", ROUTE);
            jdbc.update("UPDATE stop SET is_active = false WHERE stop_id IN (?, ?)", STOP_A, STOP_B);
            jdbc.update("""
                    UPDATE trip_stop
                    SET planned_arrival_time = planned_arrival_time - INTERVAL '30 years',
                        planned_departure_time = planned_departure_time - INTERVAL '30 years'
                    WHERE trip_id = ?
                    """, TRIP);
        });
        historyReader().executeWithoutResult(status ->
                assertThat(port.getHistoryFacts(List.of(DAY_JOURNEY)))
                        .hasSize(1).containsEntry(DAY_JOURNEY, DAY_HISTORY));
    }

    @Test
    void historyRequiresExistingReadOnlyTransaction() {
        assertThatThrownBy(() -> port.getHistoryFacts(List.of(DAY_JOURNEY)))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(
                status -> port.getHistoryFacts(List.of(DAY_JOURNEY))))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void historyReturnsEmptyWithoutQueryingAndMapsDatabaseFailureForNonemptyInput() {
        historyReader().executeWithoutResult(status -> {
            jdbc.execute("SET LOCAL search_path TO pg_catalog");
            assertThat(port.getHistoryFacts(List.of())).isEmpty();
            assertThatThrownBy(() -> port.getHistoryFacts(List.of(DAY_JOURNEY)))
                    .isInstanceOfSatisfying(TripQueryException.class, error -> {
                        assertThat(error.getCode()).isEqualTo(TripQueryErrorCode.TRIP_DATA_UNAVAILABLE);
                        assertThat(error.getCause()).isInstanceOf(DataAccessException.class);
                    });
            status.setRollbackOnly();
        });
    }

    @Test
    void callerSnapshotSurvivesConcurrentCommitAndNewTransactionSeesUpdate() {
        // No test-managed outer transaction: the fixture must be committed for both connections.
        TransactionTemplate reader = historyReader();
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
                    assertThat(jdbc.update("UPDATE route SET route_name = ? WHERE route_id = ?",
                            "Renamed Route", ROUTE)).isEqualTo(1);
                    return connectionId;
                });
            });

            try {
                reader.executeWithoutResult(status -> {
                    Integer readerConnection = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                    assertSnapshot("A1", ORIGINAL_CUTOFF);
                    assertThat(port.getHistoryFacts(List.of(DAY_JOURNEY))).containsEntry(DAY_JOURNEY, DAY_HISTORY);
                    snapshotRead.countDown();
                    assertThat(awaitCommit(writer)).as("writer uses a different PostgreSQL connection")
                            .isNotNull().isNotEqualTo(readerConnection);
                    assertSnapshot("A1", ORIGINAL_CUTOFF);
                    assertThat(port.getHistoryFacts(List.of(DAY_JOURNEY))).containsEntry(DAY_JOURNEY, DAY_HISTORY);
                });

                reader.executeWithoutResult(status -> {
                    assertSnapshot("A1", UPDATED_CUTOFF);
                    assertThat(port.getHistoryFacts(List.of(DAY_JOURNEY))).containsEntry(DAY_JOURNEY,
                            new TripHistoryFacts(DAY_JOURNEY, "Renamed Route", "Demo Stop A", "Demo Stop B"));
                });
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

    @ParameterizedTest
    @EnumSource(TripStatus.class)
    void operationalReadSupportsAllStatusesAndInactiveMasterDataWithoutLegFares(TripStatus status) {
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            jdbc.update("UPDATE trip SET status = ? WHERE trip_id = ?", status.name(), TRIP);
            jdbc.update("UPDATE route SET is_active = FALSE WHERE route_id = ?", ROUTE);
            jdbc.update("UPDATE stop SET is_active = FALSE");
            jdbc.update("UPDATE vehicle SET is_active = FALSE WHERE vehicle_id = ?", VEHICLE);
            jdbc.update("DELETE FROM leg_fare WHERE trip_id = ?", TRIP);
        });

        historyReader().executeWithoutResult(tx -> {
            OperationalTripFacts single = port.getOperationalTripFacts(TRIP);
            assertThat(single.status()).isEqualTo(status);
            assertThat(single.stops()).extracting(OperationalTripFacts.Stop::stopName)
                    .containsExactly("Demo Stop A", "Demo Stop B", "Demo Stop C");
            assertThat(port.getOperationalTripsFacts(List.of(TRIP))).containsEntry(TRIP, single);
        });
    }

    @Test
    void operationalReadReturnsOrderedStopsWithNamesAndNullableEndpointsAndBatchDeduplicates() {
        UUID missing = UUID.randomUUID();
        historyReader().executeWithoutResult(tx -> {
            OperationalTripFacts single = port.getOperationalTripFacts(TRIP);
            assertThat(single.tripId()).isEqualTo(TRIP);
            assertThat(single.status()).isEqualTo(TripStatus.Scheduled);
            assertThat(single.stops()).hasSize(3);
            assertThat(single.stops()).extracting(OperationalTripFacts.Stop::index).containsExactly(0, 1, 2);
            assertThat(single.stops()).extracting(OperationalTripFacts.Stop::stopName)
                    .containsExactly("Demo Stop A", "Demo Stop B", "Demo Stop C");
            assertThat(single.stops().get(0).plannedArrivalTime()).isNull();
            assertThat(single.stops().get(0).plannedDepartureTime())
                    .isEqualTo(Instant.parse("2026-11-20T02:00:00Z"));
            assertThat(single.stops().get(2).plannedArrivalTime())
                    .isEqualTo(Instant.parse("2026-11-20T06:00:00Z"));
            assertThat(single.stops().get(2).plannedDepartureTime()).isNull();

            assertThat(port.getOperationalTripsFacts(List.of())).isEmpty();
            var batch = port.getOperationalTripsFacts(List.of(TRIP, missing, TRIP, OVERNIGHT_TRIP));
            assertThat(batch).containsOnlyKeys(TRIP, OVERNIGHT_TRIP);
            assertThat(batch.get(TRIP)).isEqualTo(single);
            assertThat(batch.get(OVERNIGHT_TRIP).stops()).extracting(OperationalTripFacts.Stop::stopName)
                    .containsExactly("Demo Stop A", "Demo Stop B", "Demo Stop C");
        });
    }

    @Test
    void operationalReadRejectsIncompleteTripStopsInSingleAndBatch() {
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            jdbc.update("DELETE FROM leg_fare WHERE trip_id = ?", TRIP);
            jdbc.update("DELETE FROM trip_stop WHERE trip_id = ? AND stop_id = ?", TRIP, STOP_B);
        });

        historyReader().executeWithoutResult(tx -> {
            tx.setRollbackOnly();
            assertThatThrownBy(() -> port.getOperationalTripFacts(TRIP))
                    .isInstanceOf(TripQueryException.class)
                    .extracting(error -> ((TripQueryException) error).getCode())
                    .isEqualTo(TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE);
        });
        historyReader().executeWithoutResult(tx -> {
            tx.setRollbackOnly();
            assertThatThrownBy(() -> port.getOperationalTripsFacts(List.of(OVERNIGHT_TRIP, TRIP)))
                    .isInstanceOf(TripQueryException.class)
                    .extracting(error -> ((TripQueryException) error).getCode())
                    .isEqualTo(TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE);
        });
    }

    @Test
    void operationalReadPreservesRepeatableReadSnapshotWhenDepartureTimeShifts() throws InterruptedException {
        Instant originalDeparture = Instant.parse("2026-11-20T02:00:00Z");
        Instant shiftedDeparture = Instant.parse("2026-11-20T02:30:00Z");
        var reader = historyReader();
        var snapshotRead = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<Integer> writer = executor.submit(() -> {
                assertThat(snapshotRead.await(20, TimeUnit.SECONDS)).isTrue();
                var write = new TransactionTemplate(transactionManager);
                write.setTimeout(15);
                return write.execute(status -> {
                    jdbc.execute("SET LOCAL statement_timeout = '10s'");
                    Integer connectionId = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                    assertThat(jdbc.update("""
                            UPDATE trip_stop
                            SET planned_departure_time = planned_departure_time + INTERVAL '30 minutes'
                            WHERE trip_id = ? AND stop_id = ?
                            """, TRIP, STOP_A)).isEqualTo(1);
                    assertThat(jdbc.update("UPDATE trip SET status = 'Departed' WHERE trip_id = ?",
                            TRIP)).isEqualTo(1);
                    return connectionId;
                });
            });

            try {
                reader.executeWithoutResult(status -> {
                    Integer readerConnection = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                    OperationalTripFacts before = port.getOperationalTripFacts(TRIP);
                    assertThat(before.status()).isEqualTo(TripStatus.Scheduled);
                    assertThat(before.stops().get(0).plannedDepartureTime()).isEqualTo(originalDeparture);

                    snapshotRead.countDown();
                    assertThat(awaitCommit(writer)).as("writer uses a different PostgreSQL connection")
                            .isNotNull().isNotEqualTo(readerConnection);

                    OperationalTripFacts stillOld = port.getOperationalTripFacts(TRIP);
                    assertThat(stillOld.status()).isEqualTo(TripStatus.Scheduled);
                    assertThat(stillOld.stops().get(0).plannedDepartureTime()).isEqualTo(originalDeparture);
                    assertThat(port.getOperationalTripsFacts(List.of(TRIP)).get(TRIP)).isEqualTo(stillOld);
                });

                reader.executeWithoutResult(status -> {
                    OperationalTripFacts after = port.getOperationalTripFacts(TRIP);
                    assertThat(after.status()).isEqualTo(TripStatus.Departed);
                    assertThat(after.stops().get(0).plannedDepartureTime()).isEqualTo(shiftedDeparture);
                });
            } finally {
                snapshotRead.countDown();
            }
        }
    }

    private TransactionTemplate historyReader() {
        var reader = new TransactionTemplate(transactionManager);
        reader.setReadOnly(true);
        reader.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        return reader;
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
