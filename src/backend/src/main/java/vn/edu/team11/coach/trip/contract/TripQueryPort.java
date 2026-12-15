
package vn.edu.team11.coach.trip.contract;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Public read contract from Trip & Operations to Booking and AI Assistance.
 * Does not create holds or allocate seats.
 */
public interface TripQueryPort {

    TripSearchCatalog getSearchCatalog();

    List<SellableTrip> findSellableTrips(TripSearchCriteria criteria, int limit);

    PublicTripFacts getPublicTripFacts(UUID tripId);

    /**
     * Reads route and stop names in the caller's existing read-only transaction.
     * Input keys must be non-null. Unresolved journeys and invalid segments are omitted.
     * Trip status, activity and sales eligibility do not affect this lookup.
     *
     * @throws TripQueryException with {@link TripQueryErrorCode#TRIP_DATA_UNAVAILABLE} on data access failure
     */
    Map<TripHistoryKey, TripHistoryFacts> getHistoryFacts(List<TripHistoryKey> journeys);


    TripSeatFacts getSeatAvailabilityFacts(
            UUID tripId,
            UUID fromStopId,
            UUID toStopId,
            Instant asOf
    );
}
