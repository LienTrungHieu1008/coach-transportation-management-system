package vn.edu.team11.coach.trip.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional
class A03ManagementIT {
    @Autowired A03ManagementService service;
    @Autowired JdbcTemplate jdbc;
    @Autowired WebApplicationContext web;
    UUID route = UUID.randomUUID();
    UUID first = UUID.randomUUID();
    UUID last = UUID.randomUUID();
    UUID vehicle = UUID.randomUUID();
    LocalDate date = LocalDate.of(2026, 12, 21);

    @BeforeEach void fixtures() {
        jdbc.update("INSERT INTO route(route_id, route_code, route_name) VALUES (?, ?, 'A03 Route')",
                route, "A03-" + route);
        jdbc.update("INSERT INTO stop(stop_id, stop_name, address) VALUES (?, 'A', 'A')", first);
        jdbc.update("INSERT INTO stop(stop_id, stop_name, address) VALUES (?, 'B', 'B')", last);
        jdbc.update("INSERT INTO route_stop(route_id, stop_id, stop_order) VALUES (?, ?, 0)", route, first);
        jdbc.update("INSERT INTO route_stop(route_id, stop_id, stop_order) VALUES (?, ?, 1)", route, last);
        jdbc.update("""
                INSERT INTO vehicle(vehicle_id, vehicle_code, license_plate, vehicle_type, capacity,
                                    layout_template, seat_layout_id)
                VALUES (?, ?, ?, 'Coach', 1, 'A03', ?)
                """, vehicle, "A03-" + vehicle, "A03-" + vehicle, UUID.randomUUID());
        jdbc.update("""
                INSERT INTO physical_seat(physical_seat_id, vehicle_id, seat_code, deck, seat_row, seat_column)
                VALUES (?, ?, '1A', 0, 0, 0)
                """, UUID.randomUUID(), vehicle);
    }

    private ScheduleInput scheduleInput() {
        return new ScheduleInput(route, date, date.plusDays(40), Set.of(DayOfWeek.MONDAY), LocalTime.of(8, 0));
    }

    private GenerationInput generation(UUID scheduleId, LocalDate start, LocalDate end) {
        return new GenerationInput(scheduleId, vehicle, start, end,
                List.of(new StopTiming(first, null, 0L), new StopTiming(last, 60L, null)),
                List.of(new LegFare(first, last, 0L)));
    }

    @Test void scheduleCrudAndRetirementPreserveGeneratedTrip() {
        ScheduleView schedule = service.createSchedule(scheduleInput());
        assertThat(service.schedules()).extracting(ScheduleView::scheduleId).contains(schedule.scheduleId());
        assertThat(service.schedule(schedule.scheduleId()).firstDepartureTime()).isEqualTo(LocalTime.of(8, 0));
        TripView trip = service.confirm(generation(schedule.scheduleId(), date, date)).getFirst();
        ScheduleInput changed = new ScheduleInput(route, date, date.plusDays(40), Set.of(DayOfWeek.MONDAY),
                LocalTime.of(9, 0));
        service.updateSchedule(schedule.scheduleId(), changed);
        assertThat(service.trip(trip.tripId()).stops().getFirst().departure()).isEqualTo(trip.stops().getFirst().departure());
        assertThat(service.retireSchedule(schedule.scheduleId()).retired()).isTrue();
        assertThatThrownBy(() -> service.preview(generation(schedule.scheduleId(), date.plusDays(7), date.plusDays(7))))
                .isInstanceOf(A03Failure.class).hasMessageContaining("retired");
    }

    @Test void previewDoesNotWriteAndConfirmCreatesCompleteZeroFareTrip() {
        UUID scheduleId = service.createSchedule(scheduleInput()).scheduleId();
        GenerationInput input = generation(scheduleId, date, date);
        assertThat(service.preview(input).departureDates()).containsExactly(date);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM trip WHERE schedule_id = ?", Integer.class, scheduleId))
                .isZero();
        TripView trip = service.confirm(input).getFirst();
        assertThat(trip.tripCode()).matches("^TRP-\\d{6,}$");
        assertThat(trip.stops()).hasSize(2);
        assertThat(trip.fares()).extracting(LegFare::amountVnd).containsExactly(0L);
        assertThatThrownBy(() -> service.confirm(input)).isInstanceOf(A03Failure.class)
                .extracting("code").isEqualTo("DUPLICATE_GENERATION");
    }

    @Test void inclusiveWindowAndInvalidInputs() {
        UUID scheduleId = service.createSchedule(new ScheduleInput(route, date, date.plusDays(40),
                Set.of(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY,
                        DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY, DayOfWeek.SUNDAY),
                LocalTime.of(8, 0))).scheduleId();
        assertThat(service.preview(generation(scheduleId, date, date.plusDays(29))).departureDates()).hasSize(30);
        assertThatThrownBy(() -> service.preview(generation(scheduleId, date, date.plusDays(30))))
                .isInstanceOf(A03Failure.class);
        var badFare = new GenerationInput(scheduleId, vehicle, date, date,
                generation(scheduleId, date, date).stops(), List.of(new LegFare(first, last, -1L)));
        assertThatThrownBy(() -> service.preview(badFare)).isInstanceOf(A03Failure.class);
    }

    @Test void missingProductionBookingGuardFailsClosedForEditAndDelete() {
        UUID scheduleId = service.createSchedule(scheduleInput()).scheduleId();
        TripView trip = service.confirm(generation(scheduleId, date, date)).getFirst();
        assertThatThrownBy(() -> service.deleteTrip(trip.tripId())).isInstanceOf(A03Failure.class)
                .extracting("code").isEqualTo("BOOKING_GUARD_UNAVAILABLE");
        assertThatThrownBy(() -> service.updateTrip(trip.tripId(),
                new TripUpdate(route, vehicle, LocalTime.of(8, 0), generation(scheduleId, date, date).stops(),
                        generation(scheduleId, date, date).fares()))).isInstanceOf(A03Failure.class)
                .extracting("code").isEqualTo("BOOKING_GUARD_UNAVAILABLE");
    }

    @Test void administratorAndCsrfProtectA03Endpoints() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(web).apply(springSecurity()).build();
        mvc.perform(get("/api/v1/admin/schedules")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/schedules").with(user("staff").roles("STAFF")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/schedules").with(user("admin").roles("ADMINISTRATOR")))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/admin/schedules").with(user("admin").roles("ADMINISTRATOR"))
                .contentType("application/json").content("{}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_INVALID"));
    }

    @Test void invalidScheduleAndInactiveRouteAreRejected() {
        assertThatThrownBy(() -> service.createSchedule(new ScheduleInput(route, date.plusDays(1), date,
                Set.of(DayOfWeek.MONDAY), LocalTime.of(8, 0)))).isInstanceOf(A03Failure.class);
        assertThatThrownBy(() -> service.createSchedule(new ScheduleInput(route, date, date,
                Set.of(), LocalTime.of(8, 0)))).isInstanceOf(A03Failure.class);
        jdbc.update("UPDATE route SET is_active = FALSE WHERE route_id = ?", route);
        assertThatThrownBy(() -> service.createSchedule(scheduleInput())).isInstanceOf(A03Failure.class)
                .extracting("code").isEqualTo("ROUTE_INACTIVE");
    }

    @Test void invalidStopTimesAndMissingFareAreRejected() {
        UUID scheduleId = service.createSchedule(scheduleInput()).scheduleId();
        GenerationInput valid = generation(scheduleId, date, date);
        assertThatThrownBy(() -> service.preview(new GenerationInput(scheduleId, vehicle, date, date,
                List.of(new StopTiming(first, null, 0L), new StopTiming(last, 0L, null)), valid.fares())))
                .isInstanceOf(A03Failure.class);
        assertThatThrownBy(() -> service.preview(new GenerationInput(scheduleId, vehicle, date, date,
                valid.stops(), List.of()))).isInstanceOf(A03Failure.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM trip WHERE schedule_id = ?", Integer.class, scheduleId))
                .isZero();
    }

    @Test void adjacentIntervalsAreAllowedAndCancelledTripDoesNotReserveVehicle() {
        UUID firstSchedule = service.createSchedule(scheduleInput()).scheduleId();
        TripView existing = service.confirm(generation(firstSchedule, date, date)).getFirst();
        UUID adjacent = service.createSchedule(new ScheduleInput(route, date, date,
                Set.of(DayOfWeek.MONDAY), LocalTime.of(9, 0))).scheduleId();
        assertThat(service.preview(generation(adjacent, date, date)).departureDates()).containsExactly(date);
        UUID overlap = service.createSchedule(new ScheduleInput(route, date, date,
                Set.of(DayOfWeek.MONDAY), LocalTime.of(8, 30))).scheduleId();
        assertThatThrownBy(() -> service.preview(generation(overlap, date, date)))
                .isInstanceOf(A03Failure.class).extracting("code").isEqualTo("VEHICLE_TIME_CONFLICT");
        jdbc.update("UPDATE trip SET status = 'Cancelled' WHERE trip_id = ?", existing.tripId());
        assertThat(service.preview(generation(overlap, date, date)).departureDates()).containsExactly(date);
    }

    @Test void scheduleRouteCanChangeAfterGenerationWithoutModifyingExistingTrips() {
        UUID otherRoute = UUID.randomUUID();
        UUID otherFirst = UUID.randomUUID();
        UUID otherLast = UUID.randomUUID();
        jdbc.update("INSERT INTO route(route_id, route_code, route_name) VALUES (?, ?, 'Other route')",
                otherRoute, "A03-" + otherRoute);
        jdbc.update("INSERT INTO stop(stop_id, stop_name, address) VALUES (?, 'C', 'C')", otherFirst);
        jdbc.update("INSERT INTO stop(stop_id, stop_name, address) VALUES (?, 'D', 'D')", otherLast);
        jdbc.update("INSERT INTO route_stop(route_id, stop_id, stop_order) VALUES (?, ?, 0)", otherRoute, otherFirst);
        jdbc.update("INSERT INTO route_stop(route_id, stop_id, stop_order) VALUES (?, ?, 1)", otherRoute, otherLast);
        UUID scheduleId = service.createSchedule(scheduleInput()).scheduleId();
        TripView oldTrip = service.confirm(generation(scheduleId, date, date)).getFirst();

        ScheduleInput changed = new ScheduleInput(otherRoute, date, date.plusDays(40),
                Set.of(DayOfWeek.MONDAY), LocalTime.of(8, 0));
        assertThat(service.updateSchedule(scheduleId, changed).routeId()).isEqualTo(otherRoute);

        TripView preservedOldTrip = service.trip(oldTrip.tripId());
        assertThat(preservedOldTrip.tripId()).isEqualTo(oldTrip.tripId());
        assertThat(preservedOldTrip.tripCode()).isEqualTo(oldTrip.tripCode());
        assertThat(preservedOldTrip.routeId()).isEqualTo(route);
        assertThat(preservedOldTrip.stops()).isEqualTo(oldTrip.stops());
        assertThat(preservedOldTrip.fares()).isEqualTo(oldTrip.fares());

        LocalDate nextMonday = date.plusDays(7);
        GenerationInput nextGeneration = new GenerationInput(scheduleId, vehicle, nextMonday, nextMonday,
                List.of(new StopTiming(otherFirst, null, 0L), new StopTiming(otherLast, 90L, null)),
                List.of(new LegFare(otherFirst, otherLast, 150000L)));
        TripView newTrip = service.confirm(nextGeneration).getFirst();
        assertThat(newTrip.routeId()).isEqualTo(otherRoute);
        assertThat(newTrip.stops()).extracting(TripStopView::stopId).containsExactly(otherFirst, otherLast);
        assertThat(newTrip.fares()).containsExactly(new LegFare(otherFirst, otherLast, 150000L));

        assertThatThrownBy(() -> service.confirm(new GenerationInput(scheduleId, vehicle, date, date,
                nextGeneration.stops(), nextGeneration.fares())))
                .isInstanceOf(A03Failure.class).extracting("code").isEqualTo("DUPLICATE_GENERATION");
    }

    @Test void duplicateInsideRequestedRangeRejectsWholeBatch() {
        UUID scheduleId = service.createSchedule(new ScheduleInput(route, date, date.plusDays(2),
                Set.of(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY), LocalTime.of(8, 0)))
                .scheduleId();
        service.confirm(generation(scheduleId, date.plusDays(1), date.plusDays(1)));
        assertThatThrownBy(() -> service.confirm(generation(scheduleId, date, date.plusDays(2))))
                .isInstanceOf(A03Failure.class).extracting("code").isEqualTo("DUPLICATE_GENERATION");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM trip WHERE schedule_id = ?", Integer.class, scheduleId))
                .isEqualTo(1);
    }

    @Test void incompleteAssignedTripDoesNotMakeVehicleAvailable() {
        UUID existingSchedule = service.createSchedule(scheduleInput()).scheduleId();
        TripView existing = service.confirm(generation(existingSchedule, date, date)).getFirst();
        jdbc.update("""
                UPDATE trip_stop SET planned_arrival_time = NULL, planned_departure_time = planned_arrival_time
                WHERE trip_id = ? AND stop_id = ?
                """,
                existing.tripId(), last);
        UUID candidateSchedule = service.createSchedule(scheduleInput()).scheduleId();
        assertThatThrownBy(() -> service.preview(generation(candidateSchedule, date, date)))
                .isInstanceOf(A03Failure.class).extracting("code").isEqualTo("VEHICLE_INTERVAL_UNVERIFIABLE");
        assertThatThrownBy(() -> service.confirm(generation(candidateSchedule, date, date)))
                .isInstanceOf(A03Failure.class).extracting("code").isEqualTo("VEHICLE_INTERVAL_UNVERIFIABLE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM trip WHERE schedule_id = ?", Integer.class, candidateSchedule))
                .isZero();
    }

    @Test void invalidAssignedTripIntervalDoesNotMakeVehicleAvailable() {
        UUID existingSchedule = service.createSchedule(scheduleInput()).scheduleId();
        TripView existing = service.confirm(generation(existingSchedule, date, date)).getFirst();
        jdbc.update("""
                UPDATE trip_stop SET planned_arrival_time =
                    (SELECT planned_departure_time - INTERVAL '1 minute' FROM trip_stop
                     WHERE trip_id = ? AND stop_id = ?)
                WHERE trip_id = ? AND stop_id = ?
                """, existing.tripId(), first, existing.tripId(), last);
        UUID candidateSchedule = service.createSchedule(scheduleInput()).scheduleId();
        assertThatThrownBy(() -> service.preview(generation(candidateSchedule, date, date)))
                .isInstanceOf(A03Failure.class).extracting("code").isEqualTo("VEHICLE_INTERVAL_UNVERIFIABLE");
    }

    @Test void scheduleCanMoveOffInactiveRouteOrStopAndRejectsInactiveOrIncompleteTarget() {
        UUID scheduleId = service.createSchedule(scheduleInput()).scheduleId();
        UUID validTarget = UUID.randomUUID();
        UUID validA = UUID.randomUUID();
        UUID validB = UUID.randomUUID();
        jdbc.update("INSERT INTO route(route_id, route_code, route_name) VALUES (?, ?, 'Valid target')",
                validTarget, "VT-" + validTarget);
        jdbc.update("INSERT INTO stop(stop_id, stop_name, address) VALUES (?, 'V1', 'V1'), (?, 'V2', 'V2')",
                validA, validB);
        jdbc.update("INSERT INTO route_stop(route_id, stop_id, stop_order) VALUES (?, ?, 0), (?, ?, 1)",
                validTarget, validA, validTarget, validB);

        UUID incompleteTarget = UUID.randomUUID();
        jdbc.update("INSERT INTO route(route_id, route_code, route_name) VALUES (?, ?, 'Incomplete')",
                incompleteTarget, "INC-" + incompleteTarget);
        jdbc.update("INSERT INTO route_stop(route_id, stop_id, stop_order) VALUES (?, ?, 0)",
                incompleteTarget, validA);

        jdbc.update("UPDATE route SET is_active = FALSE WHERE route_id = ?", route);
        jdbc.update("UPDATE stop SET is_active = FALSE WHERE stop_id = ?", first);

        assertThatThrownBy(() -> service.updateSchedule(scheduleId,
                new ScheduleInput(incompleteTarget, date, date.plusDays(10), Set.of(DayOfWeek.MONDAY), LocalTime.of(8, 0))))
                .isInstanceOf(A03Failure.class).extracting("code").isEqualTo("ROUTE_INCOMPLETE");

        ScheduleView moved = service.updateSchedule(scheduleId,
                new ScheduleInput(validTarget, date, date.plusDays(10), Set.of(DayOfWeek.MONDAY), LocalTime.of(8, 0)));
        assertThat(moved.routeId()).isEqualTo(validTarget);
    }

    @Test void httpEndpointsEnforceAuthCsrfValidationConflictsMethodMediaAndFailClosedGuard() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(web).apply(springSecurity()).build();

        mvc.perform(get("/api/v1/admin/schedules"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        mvc.perform(get("/api/v1/admin/schedules").with(user("staff").roles("STAFF")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        mvc.perform(post("/api/v1/admin/schedules")
                        .with(user("admin").roles("ADMINISTRATOR"))
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));

        mvc.perform(post("/api/v1/admin/schedules")
                        .with(user("admin").roles("ADMINISTRATOR")).with(csrf())
                        .contentType("application/json")
                        .content("{invalid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_JSON"));

        mvc.perform(post("/api/v1/admin/schedules")
                        .with(user("admin").roles("ADMINISTRATOR")).with(csrf())
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_A03_INPUT"));

        mvc.perform(delete("/api/v1/admin/schedules")
                        .with(user("admin").roles("ADMINISTRATOR")).with(csrf()))
                .andExpect(status().isMethodNotAllowed());

        mvc.perform(post("/api/v1/admin/schedules")
                        .with(user("admin").roles("ADMINISTRATOR")).with(csrf())
                        .contentType("text/plain")
                        .content("plain"))
                .andExpect(status().isUnsupportedMediaType());

        UUID scheduleId = service.createSchedule(scheduleInput()).scheduleId();
        TripView trip = service.confirm(generation(scheduleId, date, date)).getFirst();

        String dupJson = """
                {"scheduleId":"%s","vehicleId":"%s","startDate":"%s","endDate":"%s",
                 "stops":[{"stopId":"%s","arrivalOffsetMinutes":null,"departureOffsetMinutes":0},
                          {"stopId":"%s","arrivalOffsetMinutes":60,"departureOffsetMinutes":null}],
                 "fares":[{"fromStopId":"%s","toStopId":"%s","amountVnd":0}]}
                """.formatted(scheduleId, vehicle, date, date, first, last, first, last);
        mvc.perform(post("/api/v1/admin/trip-generations")
                        .with(user("admin").roles("ADMINISTRATOR")).with(csrf())
                        .contentType("application/json")
                        .content(dupJson))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_GENERATION"));

        String updateJson = """
                {"routeId":"%s","vehicleId":"%s","firstDepartureTime":"08:00",
                 "stops":[{"stopId":"%s","arrivalOffsetMinutes":null,"departureOffsetMinutes":0},
                          {"stopId":"%s","arrivalOffsetMinutes":60,"departureOffsetMinutes":null}],
                 "fares":[{"fromStopId":"%s","toStopId":"%s","amountVnd":0}]}
                """.formatted(route, vehicle, first, last, first, last);
        mvc.perform(put("/api/v1/admin/trips/" + trip.tripId())
                        .with(user("admin").roles("ADMINISTRATOR")).with(csrf())
                        .contentType("application/json")
                        .content(updateJson))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("BOOKING_GUARD_UNAVAILABLE"));

        mvc.perform(delete("/api/v1/admin/trips/" + trip.tripId())
                        .with(user("admin").roles("ADMINISTRATOR")).with(csrf()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("BOOKING_GUARD_UNAVAILABLE"));
    }
}
