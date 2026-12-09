
package vn.edu.team11.coach.trip.contract;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Public read contract from Trip & Operations to Booking and AI Assistance.
 * Does not create holds or allocate seats.
 */
public interface TripQueryPort {

    TripSearchCatalog getSearchCatalog();

    List<SellableTrip> findSellableTrips(TripSearchCriteria criteria, int limit);

    PublicTripFacts getPublicTripFacts(UUID tripId);

    TripSeatFacts getSeatAvailabilityFacts(
            UUID tripId,
            UUID fromStopId,
            UUID toStopId,
            Instant asOf
    );
}
