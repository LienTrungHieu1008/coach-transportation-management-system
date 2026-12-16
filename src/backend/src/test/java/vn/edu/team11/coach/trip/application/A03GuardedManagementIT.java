package vn.edu.team11.coach.trip.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static vn.edu.team11.coach.trip.application.A03Models.*;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.team11.coach.trip.contract.BookingTripGuardPort;

@SpringBootTest
@Transactional
class A03GuardedManagementIT {
    @Autowired A03ManagementService service;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean BookingTripGuardPort guard;
    UUID route = UUID.randomUUID();
    UUID first = UUID.randomUUID();
    UUID last = UUID.randomUUID();
    UUID vehicle = UUID.randomUUID();
    UUID otherVehicle = UUID.randomUUID();
    LocalDate date = LocalDate.of(2026, 12, 21);
    UUID scheduleId;
    TripView trip;

    @BeforeEach void fixtures() {
        jdbc.update("INSERT INTO route(route_id, route_code, route_name) VALUES (?, ?, 'Guard Route')",
                route, "GUARD-" + route);
        jdbc.update("INSERT INTO stop(stop_id, stop_name, address) VALUES (?, 'A', 'A')", first);
        jdbc.update("INSERT INTO stop(stop_id, stop_name, address) VALUES (?, 'B', 'B')", last);
        jdbc.update("INSERT INTO route_stop(route_id, stop_id, stop_order) VALUES (?, ?, 0)", route, first);
        jdbc.update("INSERT INTO route_stop(route_id, stop_id, stop_order) VALUES (?, ?, 1)", route, last);
        for (UUID id : List.of(vehicle, otherVehicle)) {
            jdbc.update("""
                    INSERT INTO vehicle(vehicle_id, vehicle_code, license_plate, vehicle_type, capacity,
                                        layout_template, seat_layout_id)
                    VALUES (?, ?, ?, 'Coach', 1, 'Guard', ?)
                    """, id, "GUARD-" + id, "GUARD-" + id, UUID.randomUUID());
            jdbc.update("""
                    INSERT INTO physical_seat(physical_seat_id, vehicle_id, seat_code, deck, seat_row, seat_column)
                    VALUES (?, ?, '1A', 0, 0, 0)
                    """, UUID.randomUUID(), id);
        }
        scheduleId = service.createSchedule(new ScheduleInput(route, date, date,
                Set.of(DayOfWeek.MONDAY), LocalTime.of(8, 0))).scheduleId();
        trip = service.confirm(new GenerationInput(scheduleId, vehicle, date, date, originalStops(), originalFares())).getFirst();
    }

    private List<StopTiming> originalStops() {
        return List.of(new StopTiming(first, null, 0L), new StopTiming(last, 60L, null));
    }

    private List<LegFare> originalFares() { return List.of(new LegFare(first, last, 0L)); }

    private void guard(boolean history, boolean protectedAllocation) {
        when(guard.getProtectedAllocations(eq(trip.tripId()), any())).thenReturn(
                new BookingTripGuardPort.ProtectedAllocationFacts(history, protectedAllocation,
                        protectedAllocation ? 1 : 0, 0));
    }

    @Test void historyBlocksVehicleChangeAndDeletion() {
        guard(true, false);
        assertThatThrownBy(() -> service.updateTrip(trip.tripId(),
                new TripUpdate(route, otherVehicle, LocalTime.of(8, 0), originalStops(), originalFares())))
                .isInstanceOf(A03Failure.class).extracting("code").isEqualTo("TRIP_HAS_BOOKING_HISTORY");
        assertThatThrownBy(() -> service.deleteTrip(trip.tripId()))
                .isInstanceOf(A03Failure.class).extracting("code").isEqualTo("TRIP_HAS_BOOKING_HISTORY");
        assertThat(service.trip(trip.tripId()).vehicleId()).isEqualTo(vehicle);
    }

    @Test void effectiveAllocationBlocksTimeAndFareEdit() {
        guard(true, true);
        assertThatThrownBy(() -> service.updateTrip(trip.tripId(),
                new TripUpdate(route, vehicle, LocalTime.of(8, 0), List.of(new StopTiming(first, null, 0L),
                        new StopTiming(last, 70L, null)), List.of(new LegFare(first, last, 10L)))))
                .isInstanceOf(A03Failure.class).extracting("code").isEqualTo("TRIP_PROTECTED");
        assertThat(service.trip(trip.tripId()).fares()).extracting(LegFare::amountVnd).containsExactly(0L);
    }

    @Test void unprotectedTripKeepsIdentityOnEditThenCanBeDeleted() {
        guard(false, false);
        TripView updated = service.updateTrip(trip.tripId(), new TripUpdate(route, vehicle, LocalTime.of(8, 0),
                List.of(new StopTiming(first, null, 0L), new StopTiming(last, 70L, null)),
                List.of(new LegFare(first, last, 10L))));
        assertThat(updated.tripId()).isEqualTo(trip.tripId());
        assertThat(updated.tripCode()).isEqualTo(trip.tripCode());
        assertThat(updated.fares()).extracting(LegFare::amountVnd).containsExactly(10L);
        service.deleteTrip(trip.tripId());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM trip WHERE trip_id = ?", Integer.class, trip.tripId()))
                .isZero();
    }

    @Test void unreferencedTripCanChangeRouteWithoutChangingScheduleRoute() {
        guard(false, false);
        UUID replacementRoute = UUID.randomUUID();
        UUID replacementFirst = UUID.randomUUID();
        UUID replacementLast = UUID.randomUUID();
        jdbc.update("INSERT INTO route(route_id, route_code, route_name) VALUES (?, ?, 'Replacement')",
                replacementRoute, "REPL-" + replacementRoute);
        jdbc.update("INSERT INTO stop(stop_id, stop_name, address) VALUES (?, 'C', 'C')", replacementFirst);
        jdbc.update("INSERT INTO stop(stop_id, stop_name, address) VALUES (?, 'D', 'D')", replacementLast);
        jdbc.update("INSERT INTO route_stop(route_id, stop_id, stop_order) VALUES (?, ?, 0)",
                replacementRoute, replacementFirst);
        jdbc.update("INSERT INTO route_stop(route_id, stop_id, stop_order) VALUES (?, ?, 1)",
                replacementRoute, replacementLast);
        TripView updated = service.updateTrip(trip.tripId(), new TripUpdate(replacementRoute, vehicle,
                LocalTime.of(8, 0), List.of(new StopTiming(replacementFirst, null, 0L),
                        new StopTiming(replacementLast, 60L, null)),
                List.of(new LegFare(replacementFirst, replacementLast, 25L))));
        assertThat(updated.tripId()).isEqualTo(trip.tripId());
        assertThat(updated.tripCode()).isEqualTo(trip.tripCode());
        assertThat(updated.routeId()).isEqualTo(replacementRoute);
        assertThat(updated.fares()).extracting(LegFare::amountVnd).containsExactly(25L);
        assertThat(service.schedule(scheduleId).routeId()).isEqualTo(route);
    }

    @Test void expiredBookingHistoryKeepsSnapshotWhileTimeAndFareChange() {
        guard(true, false);
        UUID passenger = UUID.randomUUID();
        UUID booking = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO identity_account(account_id, email, password_hash, full_name, phone, role, status)
                VALUES (?, ?, 'disabled', 'Passenger', '000', 'PASSENGER', 'DISABLED')
                """, passenger, passenger + "@example.test");
        jdbc.update("""
                INSERT INTO booking(booking_id, passenger_account_id, trip_id, from_stop_id, to_stop_id,
                                    from_stop_index, to_stop_index, status, total_amount_vnd,
                                    hold_created_at, expires_at)
                VALUES (?, ?, ?, ?, ?, 0, 1, 'Expired', 100,
                        TIMESTAMPTZ '2026-12-01 00:00:00+00', TIMESTAMPTZ '2026-12-01 00:10:00+00')
                """, booking, passenger, trip.tripId(), first, last);
        TripView updated = service.updateTrip(trip.tripId(), new TripUpdate(route, vehicle,
                LocalTime.of(9, 0), List.of(new StopTiming(first, null, 0L),
                        new StopTiming(last, 70L, null)), List.of(new LegFare(first, last, 25L))));
        assertThat(updated.fares()).extracting(LegFare::amountVnd).containsExactly(25L);
        assertThat(jdbc.queryForObject("SELECT total_amount_vnd FROM booking WHERE booking_id = ?",
                Long.class, booking)).isEqualTo(100L);
        assertThat(jdbc.queryForObject("SELECT from_stop_id FROM booking WHERE booking_id = ?",
                UUID.class, booking)).isEqualTo(first);
    }

    @Test void editFailsClosedWhenAnotherAssignedTripHasUnknownInterval() {
        guard(false, false);
        UUID laterSchedule = service.createSchedule(new ScheduleInput(route, date, date,
                Set.of(DayOfWeek.MONDAY), LocalTime.of(9, 0))).scheduleId();
        TripView later = service.confirm(new GenerationInput(laterSchedule, vehicle, date, date,
                originalStops(), originalFares())).getFirst();
        jdbc.update("""
                UPDATE trip_stop SET planned_arrival_time = NULL, planned_departure_time = planned_arrival_time
                WHERE trip_id = ? AND stop_id = ?
                """,
                later.tripId(), last);
        assertThatThrownBy(() -> service.updateTrip(trip.tripId(), new TripUpdate(route, vehicle,
                LocalTime.of(8, 0), originalStops(), originalFares())))
                .isInstanceOf(A03Failure.class).extracting("code").isEqualTo("VEHICLE_INTERVAL_UNVERIFIABLE");
    }

    @Test void tripCanMoveOffInactiveRouteOrInactiveStopAndRejectsInactiveTargetRoute() {
        guard(false, false);
        UUID replacementRoute = UUID.randomUUID();
        UUID replacementFirst = UUID.randomUUID();
        UUID replacementLast = UUID.randomUUID();
        jdbc.update("INSERT INTO route(route_id, route_code, route_name) VALUES (?, ?, 'Replacement')",
                replacementRoute, "REPL2-" + replacementRoute);
        jdbc.update("INSERT INTO stop(stop_id, stop_name, address) VALUES (?, 'C', 'C'), (?, 'D', 'D')",
                replacementFirst, replacementLast);
        jdbc.update("INSERT INTO route_stop(route_id, stop_id, stop_order) VALUES (?, ?, 0), (?, ?, 1)",
                replacementRoute, replacementFirst, replacementRoute, replacementLast);

        jdbc.update("UPDATE route SET is_active = FALSE WHERE route_id = ?", route);
        jdbc.update("UPDATE stop SET is_active = FALSE WHERE stop_id = ?", first);

        UUID inactiveTarget = UUID.randomUUID();
        UUID inactiveStopA = UUID.randomUUID();
        UUID inactiveStopB = UUID.randomUUID();
        jdbc.update("INSERT INTO route(route_id, route_code, route_name, is_active) VALUES (?, ?, 'Inactive', FALSE)",
                inactiveTarget, "INACT-" + inactiveTarget);
        jdbc.update("INSERT INTO stop(stop_id, stop_name, address) VALUES (?, 'E', 'E'), (?, 'F', 'F')",
                inactiveStopA, inactiveStopB);
        jdbc.update("INSERT INTO route_stop(route_id, stop_id, stop_order) VALUES (?, ?, 0), (?, ?, 1)",
                inactiveTarget, inactiveStopA, inactiveTarget, inactiveStopB);

        assertThatThrownBy(() -> service.updateTrip(trip.tripId(), new TripUpdate(inactiveTarget, vehicle,
                LocalTime.of(8, 0), List.of(new StopTiming(inactiveStopA, null, 0L),
                        new StopTiming(inactiveStopB, 60L, null)),
                List.of(new LegFare(inactiveStopA, inactiveStopB, 20L)))))
                .isInstanceOf(A03Failure.class).extracting("code").isEqualTo("ROUTE_INACTIVE");

        TripView updated = service.updateTrip(trip.tripId(), new TripUpdate(replacementRoute, vehicle,
                LocalTime.of(8, 0), List.of(new StopTiming(replacementFirst, null, 0L),
                        new StopTiming(replacementLast, 60L, null)),
                List.of(new LegFare(replacementFirst, replacementLast, 25L))));
        assertThat(updated.routeId()).isEqualTo(replacementRoute);
    }

    @Test void tripEditKeepsExistingInactiveVehicleButRejectsSwitchingToInactiveVehicle() {
        guard(false, false);
        jdbc.update("UPDATE vehicle SET is_active = FALSE WHERE vehicle_id = ?", vehicle);
        jdbc.update("UPDATE vehicle SET is_active = FALSE WHERE vehicle_id = ?", otherVehicle);

        TripView kept = service.updateTrip(trip.tripId(), new TripUpdate(route, vehicle, LocalTime.of(9, 0),
                List.of(new StopTiming(first, null, 0L), new StopTiming(last, 75L, null)),
                List.of(new LegFare(first, last, 30L))));
        assertThat(kept.vehicleId()).isEqualTo(vehicle);
        assertThat(kept.fares()).extracting(LegFare::amountVnd).containsExactly(30L);
        assertThat(jdbc.queryForObject("SELECT is_active FROM vehicle WHERE vehicle_id = ?", Boolean.class, vehicle))
                .isFalse();

        assertThatThrownBy(() -> service.updateTrip(trip.tripId(), new TripUpdate(route, otherVehicle,
                LocalTime.of(9, 0), originalStops(), originalFares())))
                .isInstanceOf(A03Failure.class).extracting("code").isEqualTo("VEHICLE_INACTIVE_OR_INCOMPLETE");
    }

    @Test void inconsistentBookingGuardFactsFailClosed() {
        List<BookingTripGuardPort.ProtectedAllocationFacts> contradictory = List.of(
                new BookingTripGuardPort.ProtectedAllocationFacts(false, true, 1, 0),
                new BookingTripGuardPort.ProtectedAllocationFacts(true, true, 0, 0),
                new BookingTripGuardPort.ProtectedAllocationFacts(true, false, 1, 0),
                new BookingTripGuardPort.ProtectedAllocationFacts(true, false, 0, 1),
                new BookingTripGuardPort.ProtectedAllocationFacts(true, true, -1, 0),
                new BookingTripGuardPort.ProtectedAllocationFacts(true, true, 0, -1));
        for (var facts : contradictory) {
            when(guard.getProtectedAllocations(eq(trip.tripId()), any())).thenReturn(facts);
            assertThatThrownBy(() -> service.updateTrip(trip.tripId(),
                    new TripUpdate(route, vehicle, LocalTime.of(8, 0), originalStops(), originalFares())))
                    .isInstanceOf(A03Failure.class).extracting("code").isEqualTo("BOOKING_GUARD_UNAVAILABLE");
        }
    }
}
