package vn.edu.team11.coach.trip.infrastructure;

import java.time.Clock;
import java.time.Instant;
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

    @Test void catalogExcludesInactiveServedStopsAndVehicleTypes() {
        UUID inactiveServed = UUID.randomUUID();
        UUID servedRoute = UUID.randomUUID();
        UUID activeOnInactiveRoute = UUID.randomUUID();
        UUID inactiveRoute = UUID.randomUUID();
        UUID inactiveVehicle = UUID.randomUUID();
        jdbc.update("INSERT INTO stop(stop_id, stop_name, address, is_active) VALUES (?, 'Inactive served', 'Test', true)",
                inactiveServed);
        jdbc.update("INSERT INTO route(route_id, route_code, route_name) VALUES (?, ?, 'Served route')",
                servedRoute, "AI-SERVED-" + servedRoute);
        jdbc.update("INSERT INTO route_stop(route_id, stop_id, stop_order) VALUES (?, ?, 0)", servedRoute, A);
        jdbc.update("INSERT INTO route_stop(route_id, stop_id, stop_order) VALUES (?, ?, 1)", servedRoute, inactiveServed);
        jdbc.update("UPDATE stop SET is_active = false WHERE stop_id = ?", inactiveServed);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM route_stop WHERE stop_id = ?", Integer.class, inactiveServed))
                .isEqualTo(1);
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
