package vn.edu.team11.coach.trip.infrastructure;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.team11.coach.trip.application.UpcomingDeparturesException;
import vn.edu.team11.coach.trip.application.UpcomingDeparturesModels.Filters;
import vn.edu.team11.coach.trip.application.UpcomingDeparturesService;
import vn.edu.team11.coach.trip.contract.TripStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static vn.edu.team11.coach.trip.TripSearchTestData.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Sql("/fixtures/trip_demo.sql")
class UpcomingDeparturesIT {
    @Autowired private UpcomingDeparturesService service;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MockMvc mvc;
    @MockitoBean(name = "upcomingDeparturesClock") private Clock clock;

    @BeforeEach void clock() { when(clock.instant()).thenReturn(Instant.parse("2026-11-20T10:00:00Z")); }

    private Filters filter(LocalDate from, LocalDate to, UUID route, TripStatus status) {
        return new Filters(from, to, route, status);
    }

    private String storedTripCode(UUID tripId) {
        String tripCode = jdbc.queryForObject("SELECT trip_code FROM trip WHERE trip_id = ?", String.class, tripId);
        assertThat(tripCode).isNotBlank();
        return tripCode;
    }

    @Test void firstStopTimeDeterminesDateAndOrderingWithoutCutoff() {
        jdbc.update("UPDATE trip SET departure_date = DATE '2026-11-19' WHERE trip_id = ?", DAY);
        var result = service.list(filter(DATE, DATE, null, null));
        assertThat(result.items()).extracting(item -> item.tripId()).containsExactly(DAY, NIGHT);
        assertThat(result.items().getFirst().firstStopDepartureTime()).isEqualTo(Instant.parse("2026-11-20T02:00:00Z"));
        assertThat(result.items().getFirst().tripCode()).isEqualTo(storedTripCode(DAY));
        assertThat(result.items().getFirst().ticketStatisticsAvailable()).isTrue();
        assertThat(result.items().getFirst().confirmedIssuedTicketCount()).isZero();
        assertThat(result.items().getFirst().checkedInTicketCount()).isZero();
        assertThat(service.list(filter(DATE.plusDays(1), DATE.plusDays(1), null, null)).items()).isEmpty();
    }

    @Test void vietnamMidnightIsInclusiveAndNextMidnightExclusive() {
        jdbc.update("UPDATE trip_stop SET planned_departure_time = TIMESTAMPTZ '2026-11-19 17:00:00+00' WHERE trip_id = ? AND stop_id = ?", DAY, A);
        jdbc.update("UPDATE trip_stop SET planned_departure_time = TIMESTAMPTZ '2026-11-20 17:00:00+00' WHERE trip_id = ? AND stop_id = ?", NIGHT, A);
        assertThat(service.list(filter(DATE, DATE, null, null)).items()).extracting(item -> item.tripId()).containsExactly(DAY);
        assertThat(service.list(filter(DATE.plusDays(1), DATE.plusDays(1), null, null)).items())
                .extracting(item -> item.tripId()).containsExactly(NIGHT);
    }

    @Test void statusRouteAndUuidTieBreakerAreApplied() {
        jdbc.update("UPDATE trip_stop SET planned_departure_time = TIMESTAMPTZ '2026-11-20 02:00:00+00' WHERE trip_id = ? AND stop_id = ?", NIGHT, A);
        jdbc.update("UPDATE trip SET status = 'Cancelled' WHERE trip_id = ?", DAY);
        jdbc.update("UPDATE trip SET status = 'Departed' WHERE trip_id = ?", NIGHT);
        assertThat(service.list(filter(DATE, DATE, null, null)).items()).extracting(item -> item.tripId()).containsExactly(DAY, NIGHT);
        assertThat(service.list(filter(DATE, DATE, ROUTE, TripStatus.Cancelled)).items())
                .extracting(item -> item.tripId()).containsExactly(DAY);
        assertThat(service.list(filter(DATE, DATE, UUID.randomUUID(), null)).items()).isEmpty();
        for (var status : TripStatus.values()) {
            jdbc.update("UPDATE trip SET status = ? WHERE trip_id = ?", status.name(), DAY);
            assertThat(service.list(filter(DATE, DATE, null, status)).items()).extracting(item -> item.tripId()).contains(DAY);
        }
    }

    @Test void inactiveRouteAndVehicleRemainVisibleToStaff() {
        jdbc.update("UPDATE route SET is_active = FALSE WHERE route_id = ?", ROUTE);
        jdbc.update("UPDATE vehicle SET is_active = FALSE WHERE vehicle_id = ?",
                UUID.fromString("66666666-6666-4666-8666-666666666666"));
        assertThat(service.list(filter(DATE, DATE, null, null)).items())
                .extracting(item -> item.tripId()).containsExactly(DAY, NIGHT);
    }

    @Test void incompleteFirstStopFailsEvenWhenItsDateIsUnknown() {
        jdbc.update("UPDATE trip_stop SET planned_arrival_time = planned_departure_time, planned_departure_time = NULL WHERE trip_id = ? AND stop_id = ?", DAY, A);
        assertThatThrownBy(() -> service.list(filter(DATE.plusDays(5), DATE.plusDays(5), null, null)))
                .isInstanceOfSatisfying(UpcomingDeparturesException.class, error -> assertThat(error.code()).isEqualTo("TRIP_DATA_UNAVAILABLE"));
    }

    @Test void missingFirstStopRowAlsoFails() {
        jdbc.update("DELETE FROM leg_fare WHERE trip_id = ?", DAY);
        jdbc.update("DELETE FROM trip_stop WHERE trip_id = ? AND stop_id = ?", DAY, A);
        assertThatThrownBy(() -> service.list(filter(DATE, DATE, null, null)))
                .isInstanceOfSatisfying(UpcomingDeparturesException.class, error -> assertThat(error.code()).isEqualTo("TRIP_DATA_UNAVAILABLE"));
    }

    @Test void databaseFailureIsErrorNotEmptyResult() {
        jdbc.execute("ALTER TABLE trip_stop RENAME TO trip_stop_broken");
        assertThatThrownBy(() -> service.list(filter(DATE, DATE, null, null)))
                .isInstanceOfSatisfying(UpcomingDeparturesException.class, error -> assertThat(error.code()).isEqualTo("TRIP_DATA_UNAVAILABLE"));
    }

    @Test void onlyStaffCanReadAndEveryResponseIsNoStore() throws Exception {
        mvc.perform(get("/api/v1/staff/upcoming-departures")).andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get("/api/v1/staff/upcoming-departures").with(user("p").roles("PASSENGER")))
                .andExpect(status().isForbidden()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        mvc.perform(get("/api/v1/staff/upcoming-departures").with(user("a").roles("ADMINISTRATOR")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/staff/upcoming-departures?fromDate=2026-11-20&toDate=2026-11-20")
                        .with(user("s").roles("STAFF")))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.items[0].ticketStatisticsAvailable").value(true))
                .andExpect(jsonPath("$.items[0].confirmedIssuedTicketCount").value(0));
    }

    @Test void staffGetReturnsTheStoredTripCodeForTheMatchingTrip() throws Exception {
        String tripCode = storedTripCode(NIGHT);
        mvc.perform(get("/api/v1/staff/upcoming-departures")
                        .param("fromDate", DATE.toString()).param("toDate", DATE.toString())
                        .with(user("s").roles("STAFF")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.tripId == '%s')].tripCode".formatted(NIGHT), contains(tripCode)));
    }

    @Test void headHasTheSameStaffBoundaryAsGet() throws Exception {
        for (var request : java.util.List.of(get("/api/v1/staff/upcoming-departures"),
                head("/api/v1/staff/upcoming-departures"))) {
            mvc.perform(request).andExpect(status().isUnauthorized())
                    .andExpect(header().string("Cache-Control", "no-store"));
            mvc.perform(request.with(user("p").roles("PASSENGER")))
                    .andExpect(status().isForbidden()).andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
            mvc.perform(request.with(user("a").roles("ADMINISTRATOR")))
                    .andExpect(status().isForbidden());
            mvc.perform(request.with(user("s").roles("STAFF"))).andExpect(status().isOk());
        }
    }

    @Test void invalidHttpFiltersUseStandardEnvelopeAndNoStore() throws Exception {
        mvc.perform(get("/api/v1/staff/upcoming-departures?fromDate=2026-11-20&toDate=2026-11-27")
                        .with(user("s").roles("STAFF")))
                .andExpect(status().isUnprocessableEntity()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("INVALID_DATE_RANGE"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("toDate"));
        mvc.perform(get("/api/v1/staff/upcoming-departures?unexpected=1").with(user("s").roles("STAFF")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }
}
