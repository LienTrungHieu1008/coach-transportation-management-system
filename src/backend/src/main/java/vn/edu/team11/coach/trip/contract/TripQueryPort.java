
package vn.edu.team11.coach.trip.contract;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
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

    /** Each criterion may be null independently; limit must be between one and five. */
    List<SellableTrip> findUpcomingSellableTrips(UUID fromStopId, UUID toStopId, LocalDate boardingDate, int limit);

    PublicTripFacts getPublicTripFacts(UUID tripId);

    /**
     * Reads route and stop names in the caller's existing read-only transaction.
     * Input keys must be non-null. Unresolved journeys and invalid segments are omitted.
     * Trip status, activity and sales eligibility do not affect this lookup.
     *
     * @throws TripQueryException with {@link TripQueryErrorCode#TRIP_DATA_UNAVAILABLE} on data access failure
     */
    Map<TripHistoryKey, TripHistoryFacts> getHistoryFacts(List<TripHistoryKey> journeys);

    /**
     * Reads current operational Trip status and ordered Stop facts in the caller's
     * existing read-only {@code REPEATABLE_READ} transaction. Independent of P07/P08
     * sales eligibility and Route/Stop/Vehicle active flags.
     *
     * @throws org.springframework.transaction.IllegalTransactionStateException if not in an active read-only REPEATABLE_READ transaction
     * @throws TripQueryException with {@link TripQueryErrorCode#TRIP_NOT_FOUND},
     *         {@link TripQueryErrorCode#ESSENTIAL_DATA_INCOMPLETE}, or
     *         {@link TripQueryErrorCode#TRIP_DATA_UNAVAILABLE}
     */
    OperationalTripFacts getOperationalTripFacts(UUID tripId);

    /**
     * Batch variant for S02 lookup in the caller's existing read-only {@code REPEATABLE_READ}
     * transaction. Deduplicates {@code tripIds}; empty input returns an empty map without
     * querying DB. Missing Trips are omitted from the returned map; Trips that exist with
     * incomplete operational data still fail with {@link TripQueryErrorCode#ESSENTIAL_DATA_INCOMPLETE}.
     *
     * @throws org.springframework.transaction.IllegalTransactionStateException if not in an active read-only REPEATABLE_READ transaction
     * @throws TripQueryException with {@link TripQueryErrorCode#ESSENTIAL_DATA_INCOMPLETE} or
     *         {@link TripQueryErrorCode#TRIP_DATA_UNAVAILABLE}
     */
    Map<UUID, OperationalTripFacts> getOperationalTripsFacts(Collection<UUID> tripIds);


    TripSeatFacts getSeatAvailabilityFacts(
            UUID tripId,
            UUID fromStopId,
            UUID toStopId,
            Instant asOf
    );
}
