package vn.edu.team11.coach.trip.application;

import java.time.Clock;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vn.edu.team11.coach.trip.contract.TripSearchCriteria;
import vn.edu.team11.coach.trip.contract.TripQueryErrorCode;
import vn.edu.team11.coach.trip.contract.TripQueryException;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import static vn.edu.team11.coach.trip.TripSearchTestData.*;

class TripAiReadServiceTest {
    private final TripSearchRepository search = mock(TripSearchRepository.class);
    private final TripDetailsRepository details = mock(TripDetailsRepository.class);
    private final StopCatalogueRepository stops = mock(StopCatalogueRepository.class);
    private final VehicleTypeRepository types = mock(VehicleTypeRepository.class);
    private final TripAiReadService service = new TripAiReadService(search, details, stops, types,
            Clock.fixed(NOW, ZoneOffset.UTC));

    @Test void validatesCriteriaAndLimit() {
        var valid = new TripSearchCriteria(A, C, DATE, null, null, null, null);
        assertInvalidCriteria(null, 5);
        assertInvalidCriteria(valid, 0);
        assertInvalidCriteria(valid, 6);
        assertInvalidCriteria(new TripSearchCriteria(A, C, DATE.minusDays(1), null, null, null, null), 5);
        assertInvalidCriteria(new TripSearchCriteria(A, C, DATE, LocalTime.NOON, LocalTime.MIDNIGHT, null, null), 5);
        assertInvalidCriteria(new TripSearchCriteria(A, C, DATE, null, null, -1L, null), 5);
        assertInvalidCriteria(new TripSearchCriteria(A, C, DATE, null, null, Long.MAX_VALUE, null), 5);
        assertThatThrownBy(() -> service.findSellableTrips(new TripSearchCriteria(A, A, DATE,
                null, null, null, null), 5)).isInstanceOfSatisfying(TripQueryException.class,
                        error -> assertThat(error.getCode()).isEqualTo(TripQueryErrorCode.INVALID_SEGMENT));
        verifyNoInteractions(search);
    }

    @Test void filtersVerifiedSegmentAndReturnsEmptyWhenNothingMatches() {
        when(types.findSupportedTypes()).thenReturn(List.of("Coach"));
        when(search.load(any(), eq(NOW))).thenReturn(new TripSearchModels.ReadData(true, true, true,
                List.of(complete())));
        var valid = new TripSearchCriteria(A, C, DATE, LocalTime.of(9, 0), LocalTime.of(10, 0),
                250_000L, "Coach");
        assertThat(service.findSellableTrips(valid, 5)).singleElement()
                .satisfies(item -> assertThat(item.fareAmountVnd()).isEqualTo(250_000L));
        assertThat(service.findSellableTrips(new TripSearchCriteria(A, C, DATE, null, null,
                249_999L, null), 5)).isEmpty();
    }

    @Test void trimsCandidateVehicleTypeForCatalogMatchAndResult() {
        var base = complete();
        var padded = new vn.edu.team11.coach.trip.domain.TripSearchPolicy.Candidate(
                base.id(), base.routeId(), base.routeName(), base.status(), base.vehicleId(),
                "  Coach  ", base.vehicleActive(), base.layoutId(), base.capacity(),
                base.stops(), base.fares(), base.seats());
        when(types.findSupportedTypes()).thenReturn(List.of("Coach"));
        when(search.load(any(), eq(NOW))).thenReturn(new TripSearchModels.ReadData(true, true, true,
                List.of(padded)));

        var preferred = new TripSearchCriteria(A, C, DATE, null, null, null, "Coach");
        assertThat(service.findSellableTrips(preferred, 5)).singleElement()
                .satisfies(item -> assertThat(item.vehicleType()).isEqualTo("Coach"));
        var noPreference = new TripSearchCriteria(A, C, DATE, null, null, null, null);
        assertThat(service.findSellableTrips(noPreference, 5)).singleElement()
                .satisfies(item -> assertThat(item.vehicleType()).isEqualTo("Coach"));
    }

    @Test void vehicleTypePreferenceStillRequiresExactCatalogValue() {
        when(types.findSupportedTypes()).thenReturn(List.of("Coach", "Coach Plus"));
        when(search.load(any(), eq(NOW))).thenReturn(new TripSearchModels.ReadData(true, true, true,
                List.of(complete())));
        assertThat(service.findSellableTrips(new TripSearchCriteria(A, C, DATE, null, null, null,
                "Coach Plus"), 5)).isEmpty();
        assertInvalidCriteria(new TripSearchCriteria(A, C, DATE, null, null, null, "coach"), 5);
    }

    @Test void reportsIncompleteDataWhenAllVehicleCandidatesAreInvalid() {
        var base = complete();
        var candidates = java.util.stream.Stream.of(
                new vn.edu.team11.coach.trip.domain.TripSearchPolicy.Candidate(base.id(), base.routeId(),
                        base.routeName(), base.status(), base.vehicleId(), null, true, base.layoutId(),
                        base.capacity(), base.stops(), base.fares(), base.seats()),
                new vn.edu.team11.coach.trip.domain.TripSearchPolicy.Candidate(base.id(), base.routeId(),
                        base.routeName(), base.status(), base.vehicleId(), "   ", true, base.layoutId(),
                        base.capacity(), base.stops(), base.fares(), base.seats()),
                new vn.edu.team11.coach.trip.domain.TripSearchPolicy.Candidate(base.id(), base.routeId(),
                        base.routeName(), base.status(), base.vehicleId(), "  Coach  ", false, base.layoutId(),
                        base.capacity(), base.stops(), base.fares(), base.seats())).toList();
        when(search.load(any(), eq(NOW))).thenReturn(new TripSearchModels.ReadData(true, true, true, candidates));

        assertThatThrownBy(() -> service.findSellableTrips(new TripSearchCriteria(A, C, DATE,
                null, null, null, null), 5)).isInstanceOfSatisfying(TripQueryException.class,
                        error -> assertThat(error.getCode()).isEqualTo(TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE));
    }

    @Test void returnsEmptyWhenThereAreNoCandidates() {
        when(search.load(any(), eq(NOW))).thenReturn(new TripSearchModels.ReadData(true, true, true, List.of()));
        assertThat(service.findSellableTrips(new TripSearchCriteria(A, C, DATE, null, null, null, null), 5))
                .isEmpty();
    }

    private void assertInvalidCriteria(TripSearchCriteria criteria, int limit) {
        assertThatThrownBy(() -> service.findSellableTrips(criteria, limit))
                .isInstanceOfSatisfying(TripQueryException.class,
                        error -> assertThat(error.getCode()).isEqualTo(TripQueryErrorCode.INVALID_SEARCH_CRITERIA));
    }

    @Test void publicFactsNeverExposeLayoutAndRetainVerifiedPartialFacts() {
        when(details.load(DAY)).thenReturn(Optional.of(vn.edu.team11.coach.trip.TripDetailsTestData.complete()));
        var facts = service.getPublicTripFacts(DAY);
        assertThat(facts.tripId()).isEqualTo(DAY);
        assertThat(facts.fares()).hasSize(2);
        assertThat(facts.toString()).doesNotContain("seat", "vehicleCode", "licensePlate");
    }

    @Test void capsResultsAfterOrderingAndDropsIncompleteCandidates() {
        var candidates = new java.util.ArrayList<vn.edu.team11.coach.trip.domain.TripSearchPolicy.Candidate>();
        for (int i = 7; i >= 0; i--) {
            var base = complete();
            candidates.add(new vn.edu.team11.coach.trip.domain.TripSearchPolicy.Candidate(
                    UUID.fromString("11111111-1111-4111-8111-1111111111" + String.format("%02d", i)),
                    base.routeId(), base.routeName(), base.status(), base.vehicleId(), base.vehicleType(),
                    base.vehicleActive(), base.layoutId(), base.capacity(), base.stops(), base.fares(), base.seats()));
        }
        var base = complete();
        candidates.add(new vn.edu.team11.coach.trip.domain.TripSearchPolicy.Candidate(UUID.randomUUID(),
                base.routeId(), base.routeName(), base.status(), base.vehicleId(), base.vehicleType(),
                base.vehicleActive(), base.layoutId(), base.capacity(), base.stops(), List.of(), base.seats()));
        when(search.load(any(), eq(NOW))).thenReturn(new TripSearchModels.ReadData(true, true, true, candidates));
        var result = service.findSellableTrips(new TripSearchCriteria(A, C, DATE, null, null, null, null), 5);
        assertThat(result).hasSize(5);
        assertThat(result).extracting(item -> item.tripId().toString()).isSorted();
    }

    @Test void mapsMissingTripAndRepositoryFailureToTypedCodes() {
        when(details.load(DAY)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getPublicTripFacts(DAY))
                .isInstanceOfSatisfying(TripQueryException.class,
                        error -> assertThat(error.getCode()).isEqualTo(TripQueryErrorCode.TRIP_NOT_FOUND));
        when(details.load(DAY)).thenThrow(TripDetailsException.unavailable(new RuntimeException("db")));
        assertThatThrownBy(() -> service.getPublicTripFacts(DAY))
                .isInstanceOfSatisfying(TripQueryException.class,
                        error -> assertThat(error.getCode()).isEqualTo(TripQueryErrorCode.TRIP_DATA_UNAVAILABLE));
    }

    @Test void mapsCatalogReadFailureToTripDataUnavailable() {
        when(stops.findServedStops()).thenThrow(new StopCatalogueUnavailableException(new RuntimeException("db")));
        assertThatThrownBy(service::getSearchCatalog)
                .isInstanceOfSatisfying(TripQueryException.class,
                        error -> assertThat(error.getCode()).isEqualTo(TripQueryErrorCode.TRIP_DATA_UNAVAILABLE));
    }

    @Test void mapsSearchReadFailureToTripDataUnavailable() {
        when(search.load(any(), eq(NOW))).thenThrow(TripSearchException.unavailable(new RuntimeException("db")));
        assertThatThrownBy(() -> service.findSellableTrips(
                new TripSearchCriteria(A, C, DATE, null, null, null, null), 5))
                .isInstanceOfSatisfying(TripQueryException.class,
                        error -> assertThat(error.getCode()).isEqualTo(TripQueryErrorCode.TRIP_DATA_UNAVAILABLE));
        assertThatThrownBy(() -> service.findUpcomingSellableTrips(null, null, null, 5))
                .isInstanceOfSatisfying(TripQueryException.class,
                        error -> assertThat(error.getCode()).isEqualTo(TripQueryErrorCode.TRIP_DATA_UNAVAILABLE));
    }
}
