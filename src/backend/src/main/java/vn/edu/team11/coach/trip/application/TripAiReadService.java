package vn.edu.team11.coach.trip.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.team11.coach.trip.contract.PublicTripFacts;
import vn.edu.team11.coach.trip.contract.SellableTrip;
import vn.edu.team11.coach.trip.contract.TripQueryErrorCode;
import vn.edu.team11.coach.trip.contract.TripQueryException;
import vn.edu.team11.coach.trip.contract.TripSearchCatalog;
import vn.edu.team11.coach.trip.contract.TripSearchCriteria;
import vn.edu.team11.coach.trip.domain.TripDetailsPolicy;
import vn.edu.team11.coach.trip.domain.TripSearchPolicy;

/** Application entry for PA5 Trip-only reads. */
@Service
public class TripAiReadService {
    private final TripSearchRepository search;
    private final TripDetailsRepository details;
    private final StopCatalogueRepository stops;
    private final VehicleTypeRepository types;
    private final Clock clock;
    private final TripSearchPolicy searchPolicy = new TripSearchPolicy();
    private final TripDetailsPolicy detailsPolicy = new TripDetailsPolicy();

    public TripAiReadService(TripSearchRepository search, TripDetailsRepository details,
                             StopCatalogueRepository stops, VehicleTypeRepository types,
                             @Qualifier("tripSearchClock") Clock clock) {
        this.search = search;
        this.details = details;
        this.stops = stops;
        this.types = types;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public TripSearchCatalog getSearchCatalog() {
        try {
            return new TripSearchCatalog(stops.findServedStops().stream()
                    .map(stop -> new TripSearchCatalog.Stop(stop.id(), stop.name())).toList(),
                    types.findSupportedTypes());
        } catch (StopCatalogueUnavailableException failure) {
            throw unavailable(failure);
        }
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<SellableTrip> findSellableTrips(TripSearchCriteria criteria, int limit) {
        validate(criteria, limit);
        return findVerifiedTrips(criteria, limit);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<SellableTrip> findUpcomingSellableTrips(UUID fromStopId, UUID toStopId, LocalDate boardingDate, int limit) {
        var criteria = new TripSearchCriteria(fromStopId, toStopId, boardingDate, null, null, null, null);
        validateOptionalCriteria(criteria, limit);
        return findVerifiedTrips(criteria, limit);
    }

    private List<SellableTrip> findVerifiedTrips(TripSearchCriteria criteria, int limit) {
        Instant asOf = clock.instant();
        if (criteria.boardingDate() != null && criteria.boardingDate().isBefore(asOf.atZone(TripSearchPolicy.BOARDING_ZONE).toLocalDate())) {
            throw invalidCriteria("boardingDate must be today or later");
        }
        if (criteria.vehicleType() != null && !types.findSupportedTypes().contains(criteria.vehicleType())) {
            throw invalidCriteria("Unsupported vehicleType");
        }
        TripSearchModels.ReadData data;
        try {
            data = search.load(new TripSearchModels.Request(criteria.fromStopId(), criteria.toStopId(),
                    criteria.boardingDate(), 0, 1), asOf);
        } catch (TripSearchException failure) {
            throw unavailable(failure);
        }
        if (!data.fromServed() || !data.toServed()) {
            throw new TripQueryException(TripQueryErrorCode.STOP_NOT_SERVED, "Stop is not served");
        }
        if (!data.orderedRouteExists()) {
            if (criteria.fromStopId() == null || criteria.toStopId() == null) return List.of();
            throw new TripQueryException(TripQueryErrorCode.INVALID_SEGMENT, "No ordered route serves the segment");
        }
        var candidates = data.candidates().stream()
                .filter(candidate -> candidate.stops().stream().allMatch(TripSearchPolicy.StopFact::active))
                .toList();
        var matches = new ArrayList<SellableTrip>();
        int incomplete = 0;
        for (var candidate : candidates) {
            try {
                searchPolicy.evaluate(candidate, criteria.fromStopId(), criteria.toStopId(),
                        criteria.boardingDate(), asOf).ifPresent(verified -> {
                    String vehicleType = candidate.vehicleType().trim();
                    LocalTime boarding = verified.from().departure().atZone(TripSearchPolicy.BOARDING_ZONE).toLocalTime();
                    if (criteria.earliestBoardingTime() != null && boarding.isBefore(criteria.earliestBoardingTime())) return;
                    if (criteria.latestBoardingTime() != null && boarding.isAfter(criteria.latestBoardingTime())) return;
                    if (criteria.maxFareAmountVnd() != null && verified.fare() > criteria.maxFareAmountVnd()) return;
                    if (criteria.vehicleType() != null && !criteria.vehicleType().equals(vehicleType)) return;
                    matches.add(new SellableTrip(candidate.id(), candidate.routeName(), verified.from().id(),
                            verified.from().name(), verified.to().id(), verified.to().name(),
                            verified.from().departure(), verified.to().arrival(), vehicleType,
                            verified.fare(), verified.cutoff()));
                });
            } catch (TripSearchPolicy.IncompleteTripException ignored) {
                incomplete++;
            }
        }
        if (incomplete > 0 && incomplete == candidates.size()) {
            throw new TripQueryException(TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE,
                    "No candidate Trip has complete essential data");
        }
        matches.sort(Comparator.comparing(SellableTrip::boardingTime)
                .thenComparing(item -> item.tripId().toString()));
        return matches.stream().limit(limit).toList();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PublicTripFacts getPublicTripFacts(UUID tripId) {
        Objects.requireNonNull(tripId, "tripId");
        TripDetailsPolicy.Facts facts;
        try {
            facts = details.load(tripId).orElseThrow(() ->
                    new TripQueryException(TripQueryErrorCode.TRIP_NOT_FOUND, "Trip not found"));
        } catch (TripDetailsException | IllegalArgumentException failure) {
            throw unavailable(failure);
        }
        var result = detailsPolicy.evaluate(facts, null, null, clock.instant());
        return new PublicTripFacts(tripId, facts.status(),
                facts.route() == null ? null : facts.route().name(),
                facts.vehicle() == null || !facts.vehicleActive() || facts.vehicle().vehicleType() == null
                        || facts.vehicle().vehicleType().isBlank() ? null : facts.vehicle().vehicleType(),
                result.stops().stream().map(stop -> new PublicTripFacts.Stop(stop.id(), stop.name(), stop.index(),
                        stop.arrival(), stop.departure())).toList(),
                result.fares().stream().map(fare -> new PublicTripFacts.Fare(fare.fromStopId(),
                        fare.toStopId(), fare.fareAmountVnd())).toList(), result.cutoff(),
                result.reasons().stream().map(reason -> PublicTripFacts.BookingReason.valueOf(reason.name())).toList());
    }

    private static void validate(TripSearchCriteria criteria, int limit) {
        if (criteria == null || criteria.fromStopId() == null || criteria.toStopId() == null
                || criteria.boardingDate() == null) {
            throw invalidCriteria("Invalid Trip search criteria or limit");
        }
        validateOptionalCriteria(criteria, limit);
    }

    private static void validateOptionalCriteria(TripSearchCriteria criteria, int limit) {
        if (limit < 1 || limit > 5) {
            throw invalidCriteria("Invalid Trip search criteria or limit");
        }
        if (criteria.fromStopId() != null && criteria.fromStopId().equals(criteria.toStopId())) {
            throw new TripQueryException(TripQueryErrorCode.INVALID_SEGMENT, "Stops must differ");
        }
        if (criteria.earliestBoardingTime() != null && criteria.latestBoardingTime() != null
                && criteria.earliestBoardingTime().isAfter(criteria.latestBoardingTime())) {
            throw invalidCriteria("Invalid boarding time range");
        }
        if (criteria.maxFareAmountVnd() != null && (criteria.maxFareAmountVnd() < 0
                || criteria.maxFareAmountVnd() > TripSearchPolicy.MAX_SAFE_INTEGER)) {
            throw invalidCriteria("Invalid maxFareAmountVnd");
        }
        if (criteria.vehicleType() != null && criteria.vehicleType().isBlank()) {
            throw invalidCriteria("Invalid vehicleType");
        }
    }

    private static TripQueryException invalidCriteria(String message) {
        return new TripQueryException(TripQueryErrorCode.INVALID_SEARCH_CRITERIA, message);
    }

    private static TripQueryException unavailable(Throwable failure) {
        return new TripQueryException(TripQueryErrorCode.TRIP_DATA_UNAVAILABLE,
                "Unable to retrieve Trip data", failure);
    }
}
