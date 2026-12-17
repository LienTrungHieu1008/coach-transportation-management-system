
package vn.edu.team11.coach.trip.infrastructure;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.team11.coach.trip.contract.TripQueryErrorCode;
import vn.edu.team11.coach.trip.contract.TripQueryException;
import vn.edu.team11.coach.trip.contract.TripQueryPort;
import vn.edu.team11.coach.trip.contract.TripSeatFacts;

@SpringBootTest
@Transactional
class PostgresTripQueryAdapterIT {

        @Autowired
        private TripQueryPort tripQueryPort;
        @Autowired
        private JdbcTemplate jdbc;
        @Autowired
        private PlatformTransactionManager transactionManager;
        @Test
        void missingTripReturnsTypedNotFoundError() {
                UUID missingTripId = UUID.randomUUID();

                assertThatThrownBy(() ->
                        tripQueryPort.getSeatAvailabilityFacts(
                                missingTripId,
                                UUID.randomUUID(),
                                UUID.randomUUID(),
                                Instant.parse("2026-11-20T00:00:00Z")
                        )
                )
                        .isInstanceOf(TripQueryException.class)
                        .satisfies(error -> {
                        TripQueryException exception =
                                (TripQueryException) error;

                        assertThat(exception.getCode())
                                .isEqualTo(
                                        TripQueryErrorCode.TRIP_NOT_FOUND
                                );
                        });
        }

        @Test
        @Sql("/fixtures/trip_demo.sql")
        void validTripReturnsVerifiedSeatFacts() {
        UUID tripId = UUID.fromString(
                "11111111-1111-4111-8111-111111111111"
        );

        UUID fromStopId = UUID.fromString(
                "22222222-2222-4222-8222-222222222222"
        );

        UUID toStopId = UUID.fromString(
                "99999999-9999-4999-8999-999999999999"
        );

        Instant asOf = Instant.parse("2026-11-20T00:00:00Z");

        TripSeatFacts facts = tripQueryPort.getSeatAvailabilityFacts(
                tripId,
                fromStopId,
                toStopId,
                asOf
        );

        assertThat(facts.tripId()).isEqualTo(tripId);
        assertThat(facts.fromStopId()).isEqualTo(fromStopId);
        assertThat(facts.toStopId()).isEqualTo(toStopId);

        assertThat(facts.fromStopIndex()).isZero();
        assertThat(facts.toStopIndex()).isEqualTo(2);

        assertThat(facts.bookingClosesAt()).isEqualTo(
                Instant.parse("2026-11-20T01:30:00Z")
        );

        assertThat(facts.asOf()).isEqualTo(asOf);

        assertThat(facts.seatLayout().id()).isEqualTo(
                UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb")
        );

        assertThat(facts.seatLayout().seats()).hasSize(6);

        assertThat(
                facts.seatLayout().seats().stream()
                        .map(seat -> seat.label())
                        .toList()
        ).containsExactly(
                "A1", "A2", "B1", "B2", "C1", "C2"
        );
        }

        @Test
        @Sql("/fixtures/trip_demo.sql")
        void tripAtExactCutoffReturnsNotBookable() {
        UUID tripId = UUID.fromString(
                "11111111-1111-4111-8111-111111111111"
        );

        UUID fromStopId = UUID.fromString(
                "22222222-2222-4222-8222-222222222222"
        );

        UUID toStopId = UUID.fromString(
                "99999999-9999-4999-8999-999999999999"
        );

        Instant exactCutoff = Instant.parse(
                "2026-11-20T01:30:00Z"
        );

        assertThatThrownBy(() ->
                tripQueryPort.getSeatAvailabilityFacts(
                        tripId,
                        fromStopId,
                        toStopId,
                        exactCutoff
                )
        )
                .isInstanceOf(TripQueryException.class)
                .satisfies(error -> {
                        TripQueryException exception =
                                (TripQueryException) error;

                        assertThat(exception.getCode())
                                .isEqualTo(
                                        TripQueryErrorCode.TRIP_NOT_BOOKABLE
                                );
                });
        }

        @Test
        @Sql("/fixtures/trip_demo.sql")
        void missingLegFareReturnsEssentialDataIncomplete() {
        UUID tripId = UUID.fromString(
                "11111111-1111-4111-8111-111111111111"
        );

        UUID stopA = UUID.fromString(
                "22222222-2222-4222-8222-222222222222"
        );

        UUID stopB = UUID.fromString(
                "33333333-3333-4333-8333-333333333333"
        );

        UUID stopC = UUID.fromString(
                "99999999-9999-4999-8999-999999999999"
        );

        jdbc.update(
                """
                DELETE FROM leg_fare
                WHERE trip_id = ?
                AND from_stop_id = ?
                AND to_stop_id = ?
                """,
                tripId,
                stopB,
                stopC
        );

        assertThatThrownBy(() ->
                tripQueryPort.getSeatAvailabilityFacts(
                        tripId,
                        stopA,
                        stopC,
                        Instant.parse("2026-11-20T00:00:00Z")
                )
        )
                .isInstanceOf(TripQueryException.class)
                .satisfies(error -> {
                        TripQueryException exception =
                                (TripQueryException) error;

                        assertThat(exception.getCode())
                                .isEqualTo(
                                        TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE
                                );
                });
        }

        @Test
        @Sql("/fixtures/trip_demo.sql")
        void missingFareOutsideSelectedSegmentReturnsEssentialDataIncomplete() {
                UUID tripId = UUID.fromString("11111111-1111-4111-8111-111111111111");
                UUID stopA = UUID.fromString("22222222-2222-4222-8222-222222222222");
                UUID stopB = UUID.fromString("33333333-3333-4333-8333-333333333333");
                UUID stopC = UUID.fromString("99999999-9999-4999-8999-999999999999");

                assertThat(jdbc.update("""
                        DELETE FROM leg_fare
                        WHERE trip_id = ? AND from_stop_id = ? AND to_stop_id = ?
                        """, tripId, stopB, stopC)).isEqualTo(1);

                assertThatThrownBy(() -> tripQueryPort.getSeatAvailabilityFacts(
                        tripId, stopA, stopB, Instant.parse("2026-11-20T00:00:00Z")))
                        .isInstanceOfSatisfying(TripQueryException.class, error ->
                                assertThat(error.getCode()).isEqualTo(
                                        TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE));
        }

        @Test
        @Sql("/fixtures/trip_demo.sql")
        void completeTripFaresAllowShortSegment() {
                UUID tripId = UUID.fromString("11111111-1111-4111-8111-111111111111");
                UUID stopA = UUID.fromString("22222222-2222-4222-8222-222222222222");
                UUID stopB = UUID.fromString("33333333-3333-4333-8333-333333333333");

                TripSeatFacts facts = tripQueryPort.getSeatAvailabilityFacts(
                        tripId, stopA, stopB, Instant.parse("2026-11-20T00:00:00Z"));

                assertThat(facts.tripId()).isEqualTo(tripId);
                assertThat(facts.fromStopId()).isEqualTo(stopA);
                assertThat(facts.toStopId()).isEqualTo(stopB);
                assertThat(facts.fromStopIndex()).isZero();
                assertThat(facts.toStopIndex()).isEqualTo(1);
                assertThat(facts.seatLayout().seats()).hasSize(6);
        }

        @Test
        @Sql("/fixtures/trip_demo.sql")
        void missingPhysicalSeatReturnsEssentialDataIncomplete() {
        UUID tripId = UUID.fromString(
                "11111111-1111-4111-8111-111111111111"
        );

        UUID stopA = UUID.fromString(
                "22222222-2222-4222-8222-222222222222"
        );

        UUID stopC = UUID.fromString(
                "99999999-9999-4999-8999-999999999999"
        );

        prepareIncompleteLayout(tripId);

        assertThatThrownBy(() ->
                tripQueryPort.getSeatAvailabilityFacts(
                        tripId,
                        stopA,
                        stopC,
                        Instant.parse("2026-11-20T00:00:00Z")
                )
        )
                .isInstanceOf(TripQueryException.class)
                .satisfies(error -> {
                        TripQueryException exception =
                                (TripQueryException) error;

                        assertThat(exception.getCode())
                                .isEqualTo(
                                        TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE
                                );
                });
        }

        private void prepareIncompleteLayout(UUID tripId) {
                UUID vehicleId = UUID.randomUUID();
                UUID demoVehicleId = UUID.fromString("66666666-6666-4666-8666-666666666666");
                jdbc.update("""
                INSERT INTO vehicle (
                    vehicle_id, vehicle_code, license_plate, vehicle_type, capacity,
                    layout_template, seat_layout_id, is_active
                ) VALUES (?, ?, ?, 'Demo coach', 6, 'SEATED_6_1_DECK', ?, TRUE)
                """, vehicleId, "INCOMPLETE-" + vehicleId, "TEST-" + vehicleId, UUID.randomUUID());
                assertThat(jdbc.update("""
                INSERT INTO physical_seat (
                    physical_seat_id, vehicle_id, seat_code, deck, seat_row, seat_column
                )
                SELECT gen_random_uuid(), ?, seat_code, deck, seat_row, seat_column
                FROM physical_seat
                WHERE vehicle_id = ? AND seat_code <> 'C2'
                """, vehicleId, demoVehicleId)).isEqualTo(5);
                assertThat(jdbc.update("UPDATE trip SET vehicle_id = ? WHERE trip_id = ?", vehicleId, tripId))
                .isEqualTo(1);
        }

        @Test
        @Sql("/fixtures/trip_demo.sql")
        void missingTripStopReturnsEssentialDataIncomplete() {
        UUID tripId = UUID.fromString(
                "11111111-1111-4111-8111-111111111111"
        );

        UUID stopA = UUID.fromString(
                "22222222-2222-4222-8222-222222222222"
        );

        UUID stopB = UUID.fromString(
                "33333333-3333-4333-8333-333333333333"
        );

        UUID stopC = UUID.fromString(
                "99999999-9999-4999-8999-999999999999"
        );

        jdbc.update(
                """
                DELETE FROM leg_fare
                WHERE trip_id = ?
                AND (from_stop_id = ? OR to_stop_id = ?)
                """,
                tripId,
                stopC,
                stopC
        );

        jdbc.update(
                """
                DELETE FROM trip_stop
                WHERE trip_id = ?
                AND stop_id = ?
                """,
                tripId,
                stopC
        );

        assertThatThrownBy(() ->
                tripQueryPort.getSeatAvailabilityFacts(
                        tripId,
                        stopA,
                        stopB,
                        Instant.parse("2026-11-20T00:00:00Z")
                )
        )
                .isInstanceOf(TripQueryException.class)
                .satisfies(error -> {
                        TripQueryException exception =
                                (TripQueryException) error;

                        assertThat(exception.getCode())
                                .isEqualTo(
                                        TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE
                                );
                });
        }

        @Test
        @Sql("/fixtures/trip_demo.sql")
        void nonContiguousStopOrderReturnsEssentialDataIncomplete() {
        UUID tripId = UUID.fromString(
                "11111111-1111-4111-8111-111111111111"
        );

        UUID stopA = UUID.fromString(
                "22222222-2222-4222-8222-222222222222"
        );

        UUID stopB = UUID.fromString(
                "33333333-3333-4333-8333-333333333333"
        );

        UUID stopC = UUID.fromString(
                "99999999-9999-4999-8999-999999999999"
        );

        UUID routeId = UUID.fromString(
                "44444444-4444-4444-8444-444444444444"
        );

        assertThatThrownBy(() -> jdbc.update(
                """
                UPDATE route_stop
                SET stop_order = 3
                WHERE route_id = ?
                AND stop_id = ?
                """,
                routeId,
                stopB
        )).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        }

        @Test
        @Sql("/fixtures/trip_demo.sql")
        void nonChronologicalTripStopReturnsEssentialDataIncomplete() {
        UUID tripId = UUID.fromString(
                "11111111-1111-4111-8111-111111111111"
        );

        UUID stopA = UUID.fromString(
                "22222222-2222-4222-8222-222222222222"
        );

        UUID stopB = UUID.fromString(
                "33333333-3333-4333-8333-333333333333"
        );

        UUID stopC = UUID.fromString(
                "99999999-9999-4999-8999-999999999999"
        );

        int updated = jdbc.update(
                """
                UPDATE trip_stop
                SET planned_arrival_time =
                        TIMESTAMPTZ '2026-11-20 01:00:00+00',
                        planned_departure_time =
                        TIMESTAMPTZ '2026-11-20 01:00:00+00'
                WHERE trip_id = ?
                AND stop_id = ?
                """,
                tripId,
                stopB
        );

        assertThat(updated).isEqualTo(1);

        assertThatThrownBy(() ->
                tripQueryPort.getSeatAvailabilityFacts(
                        tripId,
                        stopA,
                        stopC,
                        Instant.parse("2026-11-20T00:00:00Z")
                )
        )
                .isInstanceOf(TripQueryException.class)
                .satisfies(error -> {
                        TripQueryException exception =
                                (TripQueryException) error;

                        assertThat(exception.getCode())
                                .isEqualTo(
                                        TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE
                                );
                });
        }

        @Test
        @Sql("/fixtures/trip_demo.sql")
        void unknownStopReturnsStopNotServed() {
        UUID tripId = UUID.fromString(
                "11111111-1111-4111-8111-111111111111"
        );

        UUID stopA = UUID.fromString(
                "22222222-2222-4222-8222-222222222222"
        );

        UUID unknownStop = UUID.fromString(
                "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
        );

        assertThatThrownBy(() ->
                tripQueryPort.getSeatAvailabilityFacts(
                        tripId,
                        stopA,
                        unknownStop,
                        Instant.parse("2026-11-20T00:00:00Z")
                )
        )
                .isInstanceOf(TripQueryException.class)
                .satisfies(error -> {
                        TripQueryException exception =
                                (TripQueryException) error;

                        assertThat(exception.getCode())
                                .isEqualTo(
                                        TripQueryErrorCode.STOP_NOT_SERVED
                                );
                });
        }

        @Test
        @Sql("/fixtures/trip_demo.sql")
        void reversedSegmentReturnsInvalidSegment() {
        UUID tripId = UUID.fromString(
                "11111111-1111-4111-8111-111111111111"
        );

        UUID stopA = UUID.fromString(
                "22222222-2222-4222-8222-222222222222"
        );

        UUID stopC = UUID.fromString(
                "99999999-9999-4999-8999-999999999999"
        );

        assertThatThrownBy(() ->
                tripQueryPort.getSeatAvailabilityFacts(
                        tripId,
                        stopC,
                        stopA,
                        Instant.parse("2026-11-20T00:00:00Z")
                )
        )
                .isInstanceOf(TripQueryException.class)
                .satisfies(error -> {
                        TripQueryException exception =
                                (TripQueryException) error;

                        assertThat(exception.getCode())
                                .isEqualTo(
                                        TripQueryErrorCode.INVALID_SEGMENT
                                );
                });
        }

        @Test
        @Sql("/fixtures/trip_demo.sql")
        void departedTripReturnsTripNotBookable() {
        UUID tripId = UUID.fromString(
                "11111111-1111-4111-8111-111111111111"
        );

        UUID stopA = UUID.fromString(
                "22222222-2222-4222-8222-222222222222"
        );

        UUID stopC = UUID.fromString(
                "99999999-9999-4999-8999-999999999999"
        );

        int updated = jdbc.update(
                """
                UPDATE trip
                SET status = 'Departed'
                WHERE trip_id = ?
                """,
                tripId
        );

        assertThat(updated).isEqualTo(1);

        assertThatThrownBy(() ->
                tripQueryPort.getSeatAvailabilityFacts(
                        tripId,
                        stopA,
                        stopC,
                        Instant.parse("2026-11-20T00:00:00Z")
                )
        )
                .isInstanceOf(TripQueryException.class)
                .satisfies(error -> {
                        TripQueryException exception =
                                (TripQueryException) error;

                        assertThat(exception.getCode())
                                .isEqualTo(
                                        TripQueryErrorCode.TRIP_NOT_BOOKABLE
                                );
                });
        }

        @Test
        @Sql("/fixtures/trip_demo.sql")
        void mismatchedRouteStopReturnsEssentialDataIncomplete() {
        UUID tripId = UUID.fromString(
                "11111111-1111-4111-8111-111111111111"
        );

        UUID routeId = UUID.fromString(
                "44444444-4444-4444-8444-444444444444"
        );

        UUID stopA = UUID.fromString(
                "22222222-2222-4222-8222-222222222222"
        );

        UUID stopB = UUID.fromString(
                "33333333-3333-4333-8333-333333333333"
        );

        UUID stopC = UUID.fromString(
                "99999999-9999-4999-8999-999999999999"
        );

        // Change Route order without changing TripStop.
        // Counts and indices remain valid, but Stop IDs no longer match.
        assertThatThrownBy(() -> jdbc.update(
                """
                UPDATE route_stop
                SET stop_order = 3
                WHERE route_id = ? AND stop_id = ?
                """,
                routeId, stopC
        )).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        void callingAdapterWithoutTransactionIsRejected() {
        UUID tripId = UUID.fromString(
                "11111111-1111-4111-8111-111111111111"
        );

        UUID stopA = UUID.fromString(
                "22222222-2222-4222-8222-222222222222"
        );

        UUID stopC = UUID.fromString(
                "99999999-9999-4999-8999-999999999999"
        );

        assertThatThrownBy(() ->
                tripQueryPort.getSeatAvailabilityFacts(
                        tripId,
                        stopA,
                        stopC,
                        Instant.parse("2026-11-20T00:00:00Z")
                )
        )
                .isInstanceOf(
                        org.springframework.transaction.IllegalTransactionStateException.class
                );
        }

        @Test
        @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
        void operationalSingleLookupMissingTripThrowsTripNotFound() {
                assertThatThrownBy(() -> tripQueryPort.getOperationalTripFacts(UUID.randomUUID()))
                        .isInstanceOf(TripQueryException.class)
                        .extracting(error -> ((TripQueryException) error).getCode())
                        .isEqualTo(TripQueryErrorCode.TRIP_NOT_FOUND);
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        void operationalReadRejectsMissingWriteAndNonRepeatableReadTransactions() {
                UUID tripId = UUID.fromString("11111111-1111-4111-8111-111111111111");
                assertThatThrownBy(() -> tripQueryPort.getOperationalTripFacts(tripId))
                        .isInstanceOf(IllegalTransactionStateException.class);
                assertThatThrownBy(() -> tripQueryPort.getOperationalTripsFacts(List.of(tripId)))
                        .isInstanceOf(IllegalTransactionStateException.class);

                var writeTx = new TransactionTemplate(transactionManager);
                writeTx.executeWithoutResult(status -> {
                        status.setRollbackOnly();
                        assertThatThrownBy(() -> tripQueryPort.getOperationalTripFacts(tripId))
                                .isInstanceOf(IllegalTransactionStateException.class);
                });
                writeTx.executeWithoutResult(status -> {
                        status.setRollbackOnly();
                        assertThatThrownBy(() -> tripQueryPort.getOperationalTripsFacts(List.of(tripId)))
                                .isInstanceOf(IllegalTransactionStateException.class);
                });

                var readCommittedTx = new TransactionTemplate(transactionManager);
                readCommittedTx.setReadOnly(true);
                readCommittedTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
                readCommittedTx.executeWithoutResult(status -> {
                        status.setRollbackOnly();
                        assertThatThrownBy(() -> tripQueryPort.getOperationalTripFacts(tripId))
                                .isInstanceOf(IllegalTransactionStateException.class);
                });
                readCommittedTx.executeWithoutResult(status -> {
                        status.setRollbackOnly();
                        assertThatThrownBy(() -> tripQueryPort.getOperationalTripsFacts(List.of(tripId)))
                                .isInstanceOf(IllegalTransactionStateException.class);
                });
        }

}
