package vn.edu.team11.coach.trip.infrastructure;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.team11.coach.trip.contract.ExistingTripFacts;
import vn.edu.team11.coach.trip.contract.TripOperationsErrorCode;
import vn.edu.team11.coach.trip.contract.TripOperationsException;
import vn.edu.team11.coach.trip.contract.TripOperationsPort;
import vn.edu.team11.coach.trip.contract.TripQueryPort;
import vn.edu.team11.coach.trip.contract.TripStatus;
import vn.edu.team11.coach.trip.domain.TripSearchPolicy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class PostgresTripOperationsAdapterIT {
    private static final UUID TRIP = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID VEHICLE = UUID.fromString("66666666-6666-4666-8666-666666666666");
    private static final UUID VEHICLE_B = UUID.fromString("eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee");
    private static final UUID TRIP_B = UUID.fromString("11111111-1111-4111-8111-111111111112");
    private static final UUID FROM = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID TO = UUID.fromString("99999999-9999-4999-8999-999999999999");
    private static final UUID MIDDLE = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID SEAT = UUID.fromString("77777777-7777-4777-8777-777777777777");
    private static final UUID SEAT_A2 = UUID.fromString("88888888-8888-4888-8888-888888888888");
    private static final UUID FOREIGN_SEAT = UUID.fromString("88888888-8888-4888-8888-888888888889");
    private static final Instant BEFORE_CUTOFF = Instant.parse("2026-11-20T00:00:00Z");
    private static final Instant AFTER_CUTOFF = Instant.parse("2026-11-20T02:00:00Z");

    @Autowired private TripOperationsPort port;
    @Autowired private TripQueryPort readPort;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactionManager;

    @Test
    @Sql("/fixtures/trip_demo.sql")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    void newSaleUsesVehicleThenTripAndVerifiesSeatFareAndTime() {
        assertThat(port.discoverAssignedVehicleId(TRIP)).isEqualTo(VEHICLE);
        port.lockVehicle(VEHICLE);
        port.lockTrip(TRIP);
        var facts = port.verifyNewSaleAfterLocks(TRIP, VEHICLE, FROM, TO, List.of(SEAT), BEFORE_CUTOFF);
        assertThat(facts.vehicleId()).isEqualTo(VEHICLE);
        assertThat(facts.selectedSeatIds()).containsExactly(SEAT);
        assertThat(facts.boardingTime()).isEqualTo(Instant.parse("2026-11-20T02:00:00Z"));
        assertThat(facts.alightingTime()).isEqualTo(Instant.parse("2026-11-20T06:00:00Z"));
        assertThat(facts.selectedSeats()).extracting("physicalSeatId").containsExactly(SEAT);
        assertThat(facts.selectedSeats()).extracting("label").containsExactly("A1");
        assertThat(facts.fromStopIndex()).isZero();
        assertThat(facts.toStopIndex()).isEqualTo(2);
        assertThat(facts.segmentFareAmountVnd()).isEqualTo(250000);
        assertThat(facts.asOf()).isEqualTo(BEFORE_CUTOFF);
        assertThat(facts.bookingClosesAt()).isEqualTo(Instant.parse("2026-11-20T01:30:00Z"));
    }

    @Test
    @Sql("/fixtures/trip_demo.sql")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    void selectedSeatFactsFollowRequestedOrderAndAreImmutable() {
        lockForNewSale();
        var facts = port.verifyNewSaleAfterLocks(TRIP, VEHICLE, FROM, TO,
                List.of(SEAT_A2, SEAT), BEFORE_CUTOFF);
        assertThat(facts.selectedSeatIds()).containsExactly(SEAT_A2, SEAT);
        assertThat(facts.selectedSeats()).extracting("physicalSeatId").containsExactly(SEAT_A2, SEAT);
        assertThat(facts.selectedSeats()).extracting("label").containsExactly("A2", "A1");
        assertThatThrownBy(() -> facts.selectedSeatIds().clear())
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> facts.selectedSeats().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @Sql("/fixtures/trip_demo.sql")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    void cutoffStillRejectsNewSaleAtBoundary() {
        lockForNewSale();
        assertCode(TripOperationsErrorCode.TRIP_NOT_OPEN_FOR_NEW_SALE,
                () -> port.verifyNewSaleAfterLocks(TRIP, VEHICLE, FROM, TO,
                        List.of(SEAT), Instant.parse("2026-11-20T01:30:00Z")));
    }

    @Test
    @Sql("/fixtures/trip_demo.sql")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    void tripLockAloneSupportsExistingBookingWhenVehicleInactiveAndCutoffPassed() {
        jdbc.update("UPDATE vehicle SET is_active = false WHERE vehicle_id = ?", VEHICLE);
        port.lockTrip(TRIP);
        var facts = port.readExistingBookingTripAfterLock(TRIP, AFTER_CUTOFF);
        assertThat(facts.vehicleId()).isEqualTo(VEHICLE);
        assertThat(facts.stops()).hasSize(3);
    }

    @Test
    @Sql("/fixtures/trip_demo.sql")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    void inactiveVehicleRejectsNewSale() {
        jdbc.update("UPDATE vehicle SET is_active = false WHERE vehicle_id = ?", VEHICLE);
        port.lockVehicle(VEHICLE);
        port.lockTrip(TRIP);
        assertCode(TripOperationsErrorCode.VEHICLE_INACTIVE_FOR_NEW_SALE,
                () -> port.verifyNewSaleAfterLocks(TRIP, VEHICLE, FROM, TO, List.of(SEAT), BEFORE_CUTOFF));
    }

    @Test
    @Sql("/fixtures/trip_demo.sql")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    void foreignSeatRejectsNewSale() {
        insertUnassignedVehicleB();
        jdbc.update("""
                INSERT INTO physical_seat (physical_seat_id, vehicle_id, seat_code,
                    deck, seat_row, seat_column) VALUES (?, ?, 'X1', 0, 0, 0)
                """, FOREIGN_SEAT, VEHICLE_B);
        port.lockVehicle(VEHICLE);
        port.lockTrip(TRIP);
        assertCode(TripOperationsErrorCode.SEAT_NOT_ON_ASSIGNED_VEHICLE,
                () -> port.verifyNewSaleAfterLocks(TRIP, VEHICLE, FROM, TO,
                        List.of(FOREIGN_SEAT), BEFORE_CUTOFF));
    }

    @Test
    @Sql("/fixtures/trip_demo.sql")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    void negativeLegFareReturnsTypedFailure() {
        // V3 normally rejects this value; remove its check only in this rolled-back test transaction.
        jdbc.execute("ALTER TABLE leg_fare DROP CONSTRAINT leg_fare_amount_nonnegative");
        setFare(FROM, MIDDLE, -1);
        lockForNewSale();
        assertInvalidFare();
    }

    @Test
    @Sql("/fixtures/trip_demo.sql")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    void legFareAboveMaxSafeIntegerReturnsTypedFailure() {
        setFare(FROM, MIDDLE, TripSearchPolicy.MAX_SAFE_INTEGER + 1);
        lockForNewSale();
        assertInvalidFare();
    }

    @Test
    @Sql("/fixtures/trip_demo.sql")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    void aggregateFareAboveMaxSafeIntegerReturnsTypedFailure() {
        setFare(FROM, MIDDLE, TripSearchPolicy.MAX_SAFE_INTEGER);
        setFare(MIDDLE, TO, 1);
        lockForNewSale();
        assertInvalidFare();
    }

    @Test
    @Sql("/fixtures/trip_demo.sql")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    void exactMaxSafeIntegerSegmentFareIsAccepted() {
        setFare(FROM, MIDDLE, TripSearchPolicy.MAX_SAFE_INTEGER);
        setFare(MIDDLE, TO, 0);
        lockForNewSale();
        var facts = port.verifyNewSaleAfterLocks(TRIP, VEHICLE, FROM, TO,
                List.of(SEAT), BEFORE_CUTOFF);
        assertThat(facts.segmentFareAmountVnd()).isEqualTo(TripSearchPolicy.MAX_SAFE_INTEGER);
    }

    @Test
    @Sql("/fixtures/trip_demo.sql")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    void missingIntermediateDepartureReturnsTypedFailure() {
        jdbc.update("UPDATE trip_stop SET planned_departure_time = NULL WHERE trip_id = ? AND stop_id = ?",
                TRIP, MIDDLE);
        assertInvalidStopTimes();
    }

    @Test
    @Sql("/fixtures/trip_demo.sql")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    void missingIntermediateArrivalReturnsTypedFailure() {
        jdbc.update("UPDATE trip_stop SET planned_arrival_time = NULL WHERE trip_id = ? AND stop_id = ?",
                TRIP, MIDDLE);
        assertInvalidStopTimes();
    }

    @Test
    @Sql("/fixtures/trip_demo.sql")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    void arrivalAtPreviousDepartureReturnsTypedFailure() {
        jdbc.update("""
                UPDATE trip_stop SET planned_arrival_time =
                    (SELECT planned_departure_time FROM trip_stop WHERE trip_id = ? AND stop_id = ?)
                WHERE trip_id = ? AND stop_id = ?
                """, TRIP, FROM, TRIP, MIDDLE);
        assertInvalidStopTimes();
    }

    @Test
    @Sql("/fixtures/trip_demo.sql")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    void firstArrivalAndTerminalDepartureMayBeNull() {
        lockForNewSale();
        var sale = port.verifyNewSaleAfterLocks(TRIP, VEHICLE, FROM, TO,
                List.of(SEAT), BEFORE_CUTOFF);
        var journey = port.readExistingBookingTripAfterLock(TRIP, BEFORE_CUTOFF);
        assertThat(sale.fromStopIndex()).isZero();
        assertThat(sale.toStopIndex()).isEqualTo(2);
        assertThat(journey.stops().get(0).plannedArrivalTime()).isNull();
        assertThat(journey.stops().get(2).plannedDepartureTime()).isNull();
    }

    @Test
    @Sql("/fixtures/trip_demo.sql")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    void reassignmentAfterDiscoveryReturnsTypedStaleFailure() {
        UUID replacement = UUID.fromString("ffffffff-ffff-4fff-8fff-ffffffffffff");
        jdbc.update("""
                INSERT INTO vehicle (vehicle_id, vehicle_code, license_plate, vehicle_type,
                    capacity, layout_template, seat_layout_id, is_active)
                VALUES (?, 'REASSIGN-TEST', 'REASSIGN-PLATE', 'Test', 1, 'TEST_LAYOUT', ?, true)
                """, replacement, UUID.randomUUID());
        jdbc.update("""
                INSERT INTO physical_seat (physical_seat_id, vehicle_id, seat_code,
                    deck, seat_row, seat_column) VALUES (?, ?, 'S01', 0, 0, 0)
                """, UUID.randomUUID(), replacement);
        UUID discovered = port.discoverAssignedVehicleId(TRIP);
        port.lockVehicle(discovered);
        port.lockTrip(TRIP);
        jdbc.update("UPDATE trip SET vehicle_id = ? WHERE trip_id = ?", replacement, TRIP);
        assertCode(TripOperationsErrorCode.STALE_DISCOVERY,
                () -> port.verifyNewSaleAfterLocks(TRIP, discovered, FROM, TO,
                        List.of(SEAT), BEFORE_CUTOFF));
    }

    @Test
    @Sql("/fixtures/trip_demo.sql")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    void tripBeforeVehicleViolatesLockHierarchy() {
        port.lockTrip(TRIP);
        assertCode(TripOperationsErrorCode.LOCK_ORDER_VIOLATION, () -> port.lockVehicle(VEHICLE));
    }

    @Test
    @Sql("/fixtures/trip_demo.sql")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    void vehicleLocksAreIdempotentAfterLaterVehicleLock() {
        insertUnassignedVehicleB();
        port.lockVehicle(VEHICLE);
        port.lockVehicle(VEHICLE_B);
        port.lockVehicle(VEHICLE);
    }

    @Test
    @Sql("/fixtures/trip_demo.sql")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    void tripLocksAreIdempotentAfterLaterTripLock() {
        port.lockTrip(TRIP);
        port.lockTrip(TRIP_B);
        port.lockTrip(TRIP);
    }

    @Test
    @Sql("/fixtures/trip_demo.sql")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    void newlyAcquiredVehicleMustStillFollowUuidOrder() {
        insertUnassignedVehicleB();
        port.lockVehicle(VEHICLE_B);
        assertCode(TripOperationsErrorCode.LOCK_ORDER_VIOLATION, () -> port.lockVehicle(VEHICLE));
    }

    @Test
    @Sql("/fixtures/trip_demo.sql")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    void newlyAcquiredTripMustStillFollowUuidOrder() {
        port.lockTrip(TRIP_B);
        assertCode(TripOperationsErrorCode.LOCK_ORDER_VIOLATION, () -> port.lockTrip(TRIP));
    }

    @Test
    @Sql("/fixtures/trip_demo.sql")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    void relockingHeldVehicleAfterTripDoesNotIssueAnotherRowLock() {
        insertUnassignedVehicleB();
        port.lockVehicle(VEHICLE_B);
        jdbc.update("DELETE FROM vehicle WHERE vehicle_id = ?", VEHICLE_B);
        port.lockTrip(TRIP);
        port.lockVehicle(VEHICLE_B); // A second SELECT FOR UPDATE would report VEHICLE_NOT_FOUND.
        assertCode(TripOperationsErrorCode.LOCK_ORDER_VIOLATION, () -> port.lockVehicle(VEHICLE));
    }

    @Test
    @Transactional(isolation = Isolation.REPEATABLE_READ)
    void repeatableReadIsRejectedBeforeLock() {
        assertCode(TripOperationsErrorCode.INVALID_TRANSACTION, () -> port.lockTrip(TRIP));
    }

    @Test
    @Sql("/fixtures/trip_demo.sql")
    @Transactional(isolation = Isolation.REPEATABLE_READ)
    void p07ReadPortStillWorksInRepeatableReadSnapshot() {
        var facts = readPort.getSeatAvailabilityFacts(TRIP, FROM, TO, BEFORE_CUTOFF);
        assertThat(facts.tripId()).isEqualTo(TRIP);
        assertThat(facts.seatLayout().seats()).hasSize(6);
    }

    @Test
    @Transactional(readOnly = true)
    void readOnlyTransactionIsRejectedBeforeLock() {
        assertCode(TripOperationsErrorCode.INVALID_TRANSACTION, () -> port.lockTrip(TRIP));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void missingCallerTransactionIsRejectedByMandatoryPropagation() {
        assertThatThrownBy(() -> port.lockTrip(TRIP))
                .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void validationFailureRollsBackCallerWrite() {
        UUID marker = UUID.randomUUID();
        var tx = new TransactionTemplate(transactionManager);
        assertCode(TripOperationsErrorCode.TRIP_NOT_FOUND, () -> tx.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO stop (stop_id, stop_name, address) VALUES (?, 'Rollback marker', 'Test')",
                    marker);
            port.lockTrip(UUID.randomUUID());
        }));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stop WHERE stop_id = ?", Long.class, marker))
                .isZero();
    }

    @ParameterizedTest
    @EnumSource(TripStatus.class)
    @Sql("/fixtures/trip_demo.sql")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    void readExistingBookingTripAfterLockReturnsStopNamesAcrossAllStatuses(TripStatus status) {
        jdbc.update("UPDATE trip SET status = ? WHERE trip_id = ?", status.name(), TRIP);
        port.lockTrip(TRIP);
        ExistingTripFacts facts = port.readExistingBookingTripAfterLock(TRIP, AFTER_CUTOFF);

        assertThat(facts.tripId()).isEqualTo(TRIP);
        assertThat(facts.status()).isEqualTo(status);
        assertThat(facts.stops()).extracting(ExistingTripFacts.Stop::index).containsExactly(0, 1, 2);
        assertThat(facts.stops()).extracting(ExistingTripFacts.Stop::stopName)
                .containsExactly("Demo Stop A", "Demo Stop B", "Demo Stop C");
        assertThat(facts.stops().get(0).plannedArrivalTime()).isNull();
        assertThat(facts.stops().get(0).plannedDepartureTime()).isEqualTo(Instant.parse("2026-11-20T02:00:00Z"));
        assertThat(facts.stops().get(2).plannedDepartureTime()).isNull();
    }

    private static void assertCode(TripOperationsErrorCode code, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOf(TripOperationsException.class)
                .extracting(error -> ((TripOperationsException) error).getCode()).isEqualTo(code);
    }

    private void insertUnassignedVehicleB() {
        jdbc.update("""
                INSERT INTO vehicle (vehicle_id, vehicle_code, license_plate, vehicle_type,
                    capacity, layout_template, seat_layout_id, is_active)
                VALUES (?, 'LOCK-TEST-B', 'LOCK-PLATE-B', 'Test', 1, 'TEST_LAYOUT', ?, true)
                """, VEHICLE_B, UUID.randomUUID());
    }

    private void setFare(UUID from, UUID to, long amount) {
        assertThat(jdbc.update("""
                UPDATE leg_fare SET fare_amount_vnd = ?
                WHERE trip_id = ? AND from_stop_id = ? AND to_stop_id = ?
                """, amount, TRIP, from, to)).isEqualTo(1);
    }

    private void lockForNewSale() {
        port.lockVehicle(VEHICLE);
        port.lockTrip(TRIP);
    }

    private void assertInvalidFare() {
        assertCode(TripOperationsErrorCode.ESSENTIAL_DATA_INCOMPLETE,
                () -> port.verifyNewSaleAfterLocks(TRIP, VEHICLE, FROM, TO,
                        List.of(SEAT), BEFORE_CUTOFF));
    }

    private void assertInvalidStopTimes() {
        lockForNewSale();
        assertCode(TripOperationsErrorCode.ESSENTIAL_DATA_INCOMPLETE,
                () -> port.verifyNewSaleAfterLocks(TRIP, VEHICLE, FROM, TO,
                        List.of(SEAT), BEFORE_CUTOFF));
    }
}
