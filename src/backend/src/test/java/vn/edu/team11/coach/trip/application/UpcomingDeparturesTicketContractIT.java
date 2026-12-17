package vn.edu.team11.coach.trip.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import vn.edu.team11.coach.booking.contract.BookingQueryPort;
import vn.edu.team11.coach.booking.contract.BookingTicketRetrievalException;
import vn.edu.team11.coach.booking.contract.TripTicketCounts;
import vn.edu.team11.coach.trip.application.UpcomingDeparturesModels.Filters;
import vn.edu.team11.coach.trip.application.UpcomingDeparturesModels.Route;
import vn.edu.team11.coach.trip.application.UpcomingDeparturesModels.TripRow;
import vn.edu.team11.coach.trip.application.UpcomingDeparturesModels.Vehicle;
import vn.edu.team11.coach.trip.contract.TripStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Test-only provider; does not claim P09 Ticket persistence or integration. */
@SpringBootTest
@AutoConfigureMockMvc
class UpcomingDeparturesTicketContractIT {
    private static final UUID ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    @Autowired private UpcomingDeparturesService service;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MockMvc mvc;
    @MockitoBean private UpcomingDeparturesRepository repository;
    @MockitoBean private BookingQueryPort provider;

    private Filters filters() { return new Filters(LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 20), null, null); }
    private void row() {
        when(repository.load(filters())).thenReturn(List.of(new TripRow(ID, "TEST-TRIP",
                new Route(UUID.randomUUID(), "R", "Route"), Instant.parse("2026-11-20T02:00:00Z"),
                new Vehicle(UUID.randomUUID(), "V", "Plate"), TripStatus.Scheduled)));
    }

    @Test void verifiedTicketCountsUseOneReadOnlyRepeatableReadSnapshot() {
        row();
        when(provider.getTicketCountsByTripIds(anyList())).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isTrue();
            assertThat(jdbc.queryForObject("SHOW transaction_isolation", String.class)).isEqualTo("repeatable read");
            assertThat(jdbc.queryForObject("SHOW transaction_read_only", String.class)).isEqualTo("on");
            return Map.of(ID, new TripTicketCounts(3, 1));
        });
        var item = service.list(filters()).items().getFirst();
        assertThat(item.confirmedIssuedTicketCount()).isEqualTo(3);
        assertThat(item.checkedInTicketCount()).isEqualTo(1);
        assertThat(item.ticketStatisticsAvailable()).isTrue();
    }

    @Test void missingAggregateAndDataAccessFailureRemainRetrievalErrors() {
        row();
        when(provider.getTicketCountsByTripIds(anyList())).thenReturn(Map.of());
        assertThatThrownBy(() -> service.list(filters())).isInstanceOfSatisfying(
                UpcomingDeparturesException.class, error -> assertThat(error.code()).isEqualTo("TRIP_DATA_UNAVAILABLE"));
        when(provider.getTicketCountsByTripIds(anyList())).thenThrow(new DataRetrievalFailureException("database failed"));
        assertThatThrownBy(() -> service.list(filters())).isInstanceOfSatisfying(
                UpcomingDeparturesException.class, error -> assertThat(error.code()).isEqualTo("TRIP_DATA_UNAVAILABLE"));
        doThrow(new BookingTicketRetrievalException("Ticket store unavailable", new IllegalStateException("storage")))
                .when(provider).getTicketCountsByTripIds(anyList());
        assertThatThrownBy(() -> service.list(filters())).isInstanceOfSatisfying(
                UpcomingDeparturesException.class, error -> assertThat(error.code()).isEqualTo("TRIP_DATA_UNAVAILABLE"));
    }

    @Test void unexpectedProviderFailureIsNotClassifiedAsRetrievalFailure() {
        row();
        doThrow(new IllegalStateException("programming failure"))
                .when(provider).getTicketCountsByTripIds(anyList());
        assertThatThrownBy(() -> service.list(filters())).isInstanceOf(IllegalStateException.class);
    }

    @Test void validZeroCountsAreAvailableUnlikeAbsentProviderNullCounts() {
        row();
        when(provider.getTicketCountsByTripIds(anyList())).thenReturn(Map.of(ID, new TripTicketCounts(0, 0)));
        var item = service.list(filters()).items().getFirst();
        assertThat(item.ticketStatisticsAvailable()).isTrue();
        assertThat(item.confirmedIssuedTicketCount()).isZero();
        assertThat(item.checkedInTicketCount()).isZero();
    }

    @Test void negativeExcessAndWrongTripAggregatesAreRejected() {
        row();
        for (var counts : List.of(new TripTicketCounts(-1, 0), new TripTicketCounts(1, -1),
                new TripTicketCounts(1, 2))) {
            when(provider.getTicketCountsByTripIds(anyList())).thenReturn(Map.of(ID, counts));
            assertThatThrownBy(() -> service.list(filters())).isInstanceOfSatisfying(
                    UpcomingDeparturesException.class, error -> assertThat(error.code()).isEqualTo("TRIP_DATA_UNAVAILABLE"));
        }
        when(provider.getTicketCountsByTripIds(anyList())).thenReturn(Map.of(UUID.randomUUID(), new TripTicketCounts(0, 0)));
        assertThatThrownBy(() -> service.list(filters())).isInstanceOfSatisfying(
                UpcomingDeparturesException.class, error -> assertThat(error.code()).isEqualTo("TRIP_DATA_UNAVAILABLE"));
    }

    @Test void httpRetrievalAndProgrammingFailuresHaveDifferentCodesAndNoStore() throws Exception {
        row();
        when(provider.getTicketCountsByTripIds(anyList())).thenThrow(new DataRetrievalFailureException("database failed"));
        mvc.perform(get("/api/v1/staff/upcoming-departures?fromDate=2026-11-20&toDate=2026-11-20")
                        .with(user("staff").roles("STAFF")))
                .andExpect(status().isServiceUnavailable()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("TRIP_DATA_UNAVAILABLE"));
        doThrow(new IllegalStateException("programming failure"))
                .when(provider).getTicketCountsByTripIds(anyList());
        mvc.perform(get("/api/v1/staff/upcoming-departures?fromDate=2026-11-20&toDate=2026-11-20")
                        .with(user("staff").roles("STAFF")))
                .andExpect(status().isInternalServerError()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
    }
}
