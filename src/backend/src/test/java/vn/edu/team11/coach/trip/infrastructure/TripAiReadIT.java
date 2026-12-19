package vn.edu.team11.coach.trip.infrastructure;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.team11.coach.trip.contract.PublicTripFacts;
import vn.edu.team11.coach.trip.contract.SellableTrip;
import vn.edu.team11.coach.trip.contract.TripQueryErrorCode;
import vn.edu.team11.coach.trip.contract.TripQueryException;
import vn.edu.team11.coach.trip.contract.TripQueryPort;
import vn.edu.team11.coach.trip.contract.TripSearchCriteria;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static vn.edu.team11.coach.trip.TripSearchTestData.*;

@SpringBootTest
@Transactional(isolation = Isolation.REPEATABLE_READ)
@Sql("/fixtures/trip_demo.sql")
class TripAiReadIT {
    @Autowired private TripQueryPort port;
    @Autowired private JdbcTemplate jdbc;
    @MockitoBean(name = "tripSearchClock") private Clock clock;

    @BeforeEach void fixedClock() { when(clock.instant()).thenReturn(NOW); }

    private TripSearchCriteria criteria(UUID from, UUID to, java.time.LocalDate date) {
        return new TripSearchCriteria(from, to, date, null, null, null, null);
    }

    @Test void catalogUsesServedStopsAndActiveVehicleTypesOnly() {
        UUID inactiveServed = UUID.randomUUID();
        UUID activeOnInactiveRoute = UUID.randomUUID();
        UUID inactiveRoute = UUID.randomUUID();
        UUID inactiveVehicle = UUID.randomUUID();
        jdbc.update("INSERT INTO stop(stop_id, stop_name, address, is_active) VALUES (?, 'Inactive served', 'Test', true)",
                inactiveServed);
        UUID activeRoute = UUID.randomUUID();
        jdbc.update("INSERT INTO route(route_id, route_code, route_name) VALUES (?, ?, ?)",
                activeRoute, "AI-ACTIVE-" + activeRoute, "Active route");
        jdbc.update("INSERT INTO route_stop(route_id, stop_id, stop_order) VALUES (?, ?, 0), (?, ?, 1)",
                activeRoute, A, activeRoute, inactiveServed);
        jdbc.update("UPDATE stop SET is_active = false WHERE stop_id = ?", inactiveServed);
        jdbc.update("INSERT INTO stop(stop_id, stop_name, address, is_active) VALUES (?, 'Active on inactive route', 'Test', true)",
                activeOnInactiveRoute);
        jdbc.update("INSERT INTO route(route_id, route_code, route_name, is_active) VALUES (?, 'AI-INACTIVE', 'Inactive route', false)",
                inactiveRoute);
        jdbc.update("INSERT INTO route_stop(route_id, stop_id, stop_order) VALUES (?, ?, 0)",
                inactiveRoute, activeOnInactiveRoute);
        jdbc.update("""
                INSERT INTO vehicle(vehicle_id, vehicle_code, license_plate, vehicle_type,
                                    capacity, layout_template, seat_layout_id, is_active)
                VALUES (?, 'AI-INACTIVE-VEHICLE', 'AI-INACTIVE-PLATE', 'Inactive-only type',
                        1, 'SEATED_1_1_DECK', ?, false)
                """, inactiveVehicle, UUID.randomUUID());
        var catalog = port.getSearchCatalog();
        assertThat(catalog.stops()).extracting(stop -> stop.id()).containsExactly(A, B, C);
        assertThat(catalog.stops()).extracting(stop -> stop.id())
                .doesNotContain(inactiveServed, activeOnInactiveRoute);
        assertThat(catalog.vehicleTypes()).containsExactly("Demo coach");
        assertThat(catalog.vehicleTypes()).doesNotContain("Inactive-only type");
    }

    @Test void searchUsesVietnamBoardingDateSegmentFareAndFilters() {
        assertThat(port.findSellableTrips(criteria(A, C, DATE), 5))
                .extracting(trip -> trip.fareAmountVnd()).containsExactly(250_000L, 250_000L);
        assertThat(port.findSellableTrips(criteria(B, C, DATE.plusDays(1)), 5))
                .singleElement().satisfies(trip -> assertThat(trip.tripId()).isEqualTo(NIGHT));
        var bounded = new TripSearchCriteria(A, C, DATE, java.time.LocalTime.of(9, 0),
                java.time.LocalTime.of(9, 0), 250_000L, "Demo coach");
        assertThat(port.findSellableTrips(bounded, 5)).singleElement()
                .satisfies(trip -> assertThat(trip.tripId()).isEqualTo(DAY));
        assertThat(port.findSellableTrips(new TripSearchCriteria(A, C, DATE, null, null, 249_999L, null), 5)).isEmpty();
    }

    @Test void upcomingWithoutCriteriaUsesFullRouteAndIncludesTripsBeyondSevenDays() {
        UUID later = copyDayTrip(20, 20);
        assertThat(port.findUpcomingSellableTrips(null, null, null, 5))
                .extracting(SellableTrip::tripId).containsExactly(DAY, NIGHT, later);
        assertThat(port.findUpcomingSellableTrips(null, null, null, 5)).allSatisfy(trip -> {
            assertThat(trip.fromStopId()).isEqualTo(A);
            assertThat(trip.toStopId()).isEqualTo(C);
            assertThat(trip.fareAmountVnd()).isEqualTo(250_000L);
        });
    }

    @Test void upcomingWithOnlyOneEndpointPreservesThatEndpointAndPricesTheSegment() {
        assertThat(port.findUpcomingSellableTrips(B, null, null, 5)).hasSize(2).allSatisfy(trip -> {
            assertThat(trip.fromStopId()).isEqualTo(B);
            assertThat(trip.toStopId()).isEqualTo(C);
            assertThat(trip.fareAmountVnd()).isEqualTo(150_000L);
        });
        assertThat(port.findUpcomingSellableTrips(null, B, null, 5)).hasSize(2).allSatisfy(trip -> {
            assertThat(trip.fromStopId()).isEqualTo(A);
            assertThat(trip.toStopId()).isEqualTo(B);
            assertThat(trip.fareAmountVnd()).isEqualTo(100_000L);
        });
    }

    @Test void upcomingDateUsesSelectedBoardingStopAndSupportsAllCriteriaCombinations() {
        assertThat(port.findUpcomingSellableTrips(null, null, DATE, 5))
                .extracting(SellableTrip::tripId).containsExactly(DAY, NIGHT);
        assertThat(port.findUpcomingSellableTrips(null, null, DATE.plusDays(1), 5)).isEmpty();
        assertThat(port.findUpcomingSellableTrips(B, null, DATE.plusDays(1), 5))
                .singleElement().satisfies(trip -> {
                    assertThat(trip.tripId()).isEqualTo(NIGHT);
                    assertThat(trip.boardingTime()).isEqualTo(Instant.parse("2026-11-20T17:30:00Z"));
                });
        assertThat(port.findUpcomingSellableTrips(null, B, DATE, 5))
                .extracting(SellableTrip::tripId).containsExactly(DAY, NIGHT);
        assertThat(port.findUpcomingSellableTrips(B, C, null, 5))
                .extracting(SellableTrip::tripId).containsExactly(DAY, NIGHT);
        assertThat(port.findUpcomingSellableTrips(B, C, DATE.plusDays(1), 5))
                .isEqualTo(port.findSellableTrips(criteria(B, C, DATE.plusDays(1)), 5));
    }

    @Test void upcomingRejectsUnservedAndReversedCriteriaAndDoesNotWidenMatches() {
        assertThatThrownBy(() -> port.findUpcomingSellableTrips(UUID.randomUUID(), null, null, 5))
                .isInstanceOfSatisfying(TripQueryException.class,
                        error -> assertThat(error.getCode()).isEqualTo(TripQueryErrorCode.STOP_NOT_SERVED));
        assertThatThrownBy(() -> port.findUpcomingSellableTrips(C, A, null, 5))
                .isInstanceOfSatisfying(TripQueryException.class,
                        error -> assertThat(error.getCode()).isEqualTo(TripQueryErrorCode.INVALID_SEGMENT));
        assertThat(port.findUpcomingSellableTrips(C, null, null, 5)).isEmpty();
        assertThat(port.findUpcomingSellableTrips(null, A, null, 5)).isEmpty();
        assertThat(port.findUpcomingSellableTrips(A, C, DATE.plusDays(2), 5)).isEmpty();
    }

    @Test void upcomingExcludesExactFirstStopCutoffAndNonScheduledTrip() {
        when(clock.instant()).thenReturn(CUTOFF.minusSeconds(1));
        assertThat(port.findUpcomingSellableTrips(B, null, null, 5))
                .extracting(SellableTrip::tripId).containsExactly(DAY, NIGHT);
        when(clock.instant()).thenReturn(CUTOFF);
        assertThat(port.findUpcomingSellableTrips(B, null, null, 5))
                .extracting(SellableTrip::tripId).containsExactly(NIGHT);
        jdbc.update("UPDATE trip SET status = 'Cancelled' WHERE trip_id = ?", NIGHT);
        assertThat(port.findUpcomingSellableTrips(null, null, null, 5)).isEmpty();
    }

    @Test void upcomingRequiresCompleteDataAcrossWholeRoute() {
        jdbc.update("DELETE FROM leg_fare WHERE trip_id = ? AND from_stop_id = ?", DAY, A);
        assertThat(port.findUpcomingSellableTrips(B, null, null, 5))
                .extracting(SellableTrip::tripId).containsExactly(NIGHT);
        jdbc.update("DELETE FROM leg_fare WHERE trip_id = ? AND from_stop_id = ?", NIGHT, A);
        assertThatThrownBy(() -> port.findUpcomingSellableTrips(B, null, null, 5))
                .isInstanceOfSatisfying(TripQueryException.class,
                        error -> assertThat(error.getCode()).isEqualTo(TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE));
    }

    @Test void upcomingSortsByBoardingTimeThenTripIdBeforeLimiting() {
        UUID fifth = copyDayTrip(5, 3);
        UUID fourth = copyDayTrip(4, 2);
        UUID third = copyDayTrip(3, 1);
        UUID tied = copyDayTrip(2, 1);
        copyDayTrip(6, 4);
        // DAY starts first, but reaches B after NIGHT; the selected boarding time controls order.
        jdbc.update("UPDATE trip_stop SET planned_arrival_time = planned_arrival_time + INTERVAL '16 hours', "
                + "planned_departure_time = planned_departure_time + INTERVAL '16 hours' "
                + "WHERE trip_id = ? AND stop_id <> ?", DAY, A);
        assertThat(port.findUpcomingSellableTrips(B, null, null, 1))
                .extracting(SellableTrip::tripId).containsExactly(NIGHT);
        assertThat(port.findUpcomingSellableTrips(B, null, null, 5))
                .extracting(SellableTrip::tripId).containsExactly(NIGHT, DAY, tied, third, fourth);
        assertThat(port.findUpcomingSellableTrips(B, null, null, 5))
                .extracting(SellableTrip::tripId).doesNotContain(fifth);
        for (int invalid : List.of(0, 6)) {
            assertThatThrownBy(() -> port.findUpcomingSellableTrips(null, null, null, invalid))
                    .isInstanceOfSatisfying(TripQueryException.class,
                            error -> assertThat(error.getCode()).isEqualTo(TripQueryErrorCode.INVALID_SEARCH_CRITERIA));
        }
    }

    private UUID copyDayTrip(int id, int daysLater) {
        UUID tripId = new UUID(0, id);
        UUID scheduleId = new UUID(1, id);
        jdbc.update("""
                INSERT INTO schedule(schedule_id, route_id, operating_days, first_stop_departure_time)
                SELECT ?, s.route_id, s.operating_days, s.first_stop_departure_time
                FROM schedule s JOIN trip t ON t.schedule_id = s.schedule_id WHERE t.trip_id = ?
                """, scheduleId, DAY);
        jdbc.update("""
                INSERT INTO trip(trip_id, route_id, schedule_id, vehicle_id, departure_date, status)
                SELECT ?, route_id, ?, vehicle_id, departure_date + ?, status FROM trip WHERE trip_id = ?
                """, tripId, scheduleId, daysLater, DAY);
        jdbc.update("""
                INSERT INTO trip_stop(trip_id, route_id, stop_id, planned_arrival_time, planned_departure_time)
                SELECT ?, route_id, stop_id, planned_arrival_time + (? * INTERVAL '1 day'),
                       planned_departure_time + (? * INTERVAL '1 day') FROM trip_stop WHERE trip_id = ?
                """, tripId, daysLater, daysLater, DAY);
        jdbc.update("""
                INSERT INTO leg_fare(trip_id, from_stop_id, to_stop_id, fare_amount_vnd)
                SELECT ?, from_stop_id, to_stop_id, fare_amount_vnd FROM leg_fare WHERE trip_id = ?
                """, tripId, DAY);
        return tripId;
    }

    @Test void exactCutoffAndIncompleteTripAreExcluded() {
        when(clock.instant()).thenReturn(CUTOFF);
        assertThat(port.findSellableTrips(criteria(A, C, DATE), 5))
                .extracting(trip -> trip.tripId()).doesNotContain(DAY);
        when(clock.instant()).thenReturn(NOW);
        jdbc.update("DELETE FROM leg_fare WHERE trip_id = ? AND from_stop_id = ?", DAY, B);
        assertThat(port.findSellableTrips(criteria(A, C, DATE), 5))
                .extracting(trip -> trip.tripId()).doesNotContain(DAY);
    }

    @Test void reportsIncompleteDataWhenEveryCandidateIsMissingAFare() {
        jdbc.update("DELETE FROM leg_fare WHERE trip_id IN (?, ?) AND from_stop_id = ?", DAY, NIGHT, B);
        assertThatThrownBy(() -> port.findSellableTrips(criteria(A, C, DATE), 5))
                .isInstanceOfSatisfying(TripQueryException.class,
                        error -> assertThat(error.getCode()).isEqualTo(TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE));
    }

    @Test void excludesInactiveStopsAcrossTheWholeRouteFromAiRecommendations() {
        // C is beyond the requested A-to-B segment.
        assertThat(port.findSellableTrips(criteria(A, B, DATE), 5)).isNotEmpty();
        jdbc.update("UPDATE stop SET is_active = false WHERE stop_id = ?", C);
        assertThat(port.findSellableTrips(criteria(A, B, DATE), 5)).isEmpty();
        assertThat(port.findUpcomingSellableTrips(null, B, null, 5)).isEmpty();
    }

    @Test void nonScheduledTripIsNotRecommendedButItsFactsRemainPublic() {
        jdbc.update("UPDATE trip SET status = 'Cancelled' WHERE trip_id = ?", DAY);
        assertThat(port.findSellableTrips(criteria(A, C, DATE), 5))
                .extracting(trip -> trip.tripId()).doesNotContain(DAY);
        var facts = port.getPublicTripFacts(DAY);
        assertThat(facts.bookingReasons()).contains(PublicTripFacts.BookingReason.TRIP_NOT_SCHEDULED);
        assertThat(facts.fares()).hasSize(2);
    }

    @Test void incompleteFareStillReturnsOnlyVerifiedPublicFares() {
        jdbc.update("DELETE FROM leg_fare WHERE trip_id = ? AND from_stop_id = ?", DAY, B);
        var facts = port.getPublicTripFacts(DAY);
        assertThat(facts.fares()).hasSize(1);
        assertThat(facts.bookingReasons()).contains(PublicTripFacts.BookingReason.ESSENTIAL_DATA_INCOMPLETE);
    }

    @Test void publicFactsPreserveVerifiedDataWhenTripCloses() {
        when(clock.instant()).thenReturn(CUTOFF);
        PublicTripFacts facts = port.getPublicTripFacts(DAY);
        assertThat(facts.bookingReasons()).contains(PublicTripFacts.BookingReason.BOOKING_CLOSED);
        assertThat(facts.fares()).hasSize(2);
        assertThat(facts.stops()).hasSize(3);
        assertThat(facts.toString()).doesNotContain("DEMO-VEHICLE-01", "47B-123.45", "seatLayout");
        assertThatThrownBy(() -> port.getPublicTripFacts(UUID.randomUUID()))
                .isInstanceOfSatisfying(TripQueryException.class,
                        error -> assertThat(error.getCode()).isEqualTo(TripQueryErrorCode.TRIP_NOT_FOUND));
    }
}
