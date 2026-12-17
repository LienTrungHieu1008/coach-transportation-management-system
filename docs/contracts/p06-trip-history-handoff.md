# CTMS-19 P06 Trip History Facts handoff

The Trip-owned read contract is implemented and has passed independent code review. Huy owns the remaining Booking-side adapter, service integration, and end-to-end P06 acceptance.

## Trip contract

`vn.edu.team11.coach.trip.contract.TripQueryPort` publishes the following method and immutable records.

```java
Map<TripHistoryKey, TripHistoryFacts> getHistoryFacts(List<TripHistoryKey> journeys);

public record TripHistoryKey(UUID tripId, UUID fromStopId, UUID toStopId) {}

public record TripHistoryFacts(
        TripHistoryKey key, String routeName, String fromStopName, String toStopName) {}
```

- Supply a non-null list of non-null keys with all three UUIDs present. The port deduplicates keys and looks up a nonempty batch in one query. Each result is indexed by its journey key.
- The result omits journeys with an unresolved Trip, Route, or Stop, or an invalid segment. Both Stops must belong to the Trip, and the boarding Stop must precede the alighting Stop in Route order.
- Empty input returns an empty map without a database query and still requires the caller's read-only transaction. A database access failure throws `TripQueryException` with code `TRIP_DATA_UNAVAILABLE`.
- Scheduled, Departed, Completed, and Cancelled Trips are supported, including inactive Routes, Stops, and Vehicles. Booking cutoff and other sales eligibility checks do not apply.
- Route and Stop names come from current master data as visible to the caller's transaction. Renames can appear in later reads of the same Booking. Booking continues to use its stored boarding and alighting times, fares, and seat labels for history.

## Booking integration

Call the port inside an existing read-only transaction using the shared DataSource and transaction manager. Trip uses `@Transactional(readOnly = true, propagation = Propagation.MANDATORY)` and joins that transaction. The Booking service owns isolation. Use `@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)` at the Booking History service boundary to read Booking and Trip facts in the same PostgreSQL snapshot.

Example bean method in Booking configuration, using only Booking's contract and Trip's published contract types.

```java
@Bean
BookingInputs.HistoryTrips historyTrips(TripQueryPort tripQueries) {
    return journeys -> {
        var keys = journeys.stream()
                .map(key -> new TripHistoryKey(key.tripId(), key.fromStopId(), key.toStopId()))
                .toList();
        var results = new HashMap<BookingInputs.JourneyKey, BookingInputs.Journey>();
        for (var facts : tripQueries.getHistoryFacts(keys).values()) {
            var tripKey = facts.key();
            var key = new BookingInputs.JourneyKey(tripKey.tripId(), tripKey.fromStopId(), tripKey.toStopId());
            results.put(key, new BookingInputs.Journey(
                    key, facts.routeName(), facts.fromStopName(), facts.toStopName()));
        }
        return Map.copyOf(results);
    };
}
```

The adapter preserves omissions and propagates the typed Trip failure. The Booking History service handles an absent journey for an owned Booking or a Trip access failure as `BOOKING_HISTORY_UNAVAILABLE`.

## Verification

| Check | Result |
| --- | --- |
| Focused PostgreSQL integration tests (`PostgresTripQueryAdapterIT` and `PostgresTripQuerySnapshotIT`) | 26 passed |
| Docker Compose `clean verify -DfailIfNoTests=true` using `compose.test.yaml` | 411 unit tests and 469 integration tests passed, zero skips |
