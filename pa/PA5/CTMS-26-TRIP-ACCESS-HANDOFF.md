# CTMS-26 Trip AI read access handoff

Owner: Minh Phương. Scope: UC-P11 recommendations and UC-P12 A8 public Trip
facts through `trip.contract.TripQueryPort`. The P07 method remains intact.

## Implementation

- `getSearchCatalog()` reads active/operator-served Stops and distinct
  nonblank vehicle types from active Vehicles. V3 has no vehicle-type catalog.
- `findSellableTrips(criteria, limit)` reuses the P04 repository and
  `TripSearchPolicy`. AI recommendations require all Stops on the Route to
  be active. The service applies the AI time, budget and type filters to
  verified segments, sorts by boarding instant/Trip UUID and caps at five.
- `getPublicTripFacts(tripId)` reuses P05 repository and policy, reducing its
  result to public, verified fields and booking reasons.
- All new reads use read-only repeatable-read transactions. P04/P05 HTTP,
  P07 availability, Booking, AI provider, security, migration and frontend
  code were not changed.

## Integration notes

Hoàng can consume the three methods using only `trip.contract`; no Trip
repository or entity import is needed. Huy's P07 caller continues using the
unchanged `getSeatAvailabilityFacts` signature and caller transaction. P11
can use `INVALID_SEARCH_CRITERIA` to ask the user to revise filters and
`ESSENTIAL_DATA_INCOMPLETE` to report that all candidate Trips failed
essential-data verification. An empty list means no verified Trip matched.
The active-Vehicle type catalog and historical inactive-Route names remain
separate decisions. The port makes no seat-availability claim and cannot
create a hold.

## Verification

Focused unit and PostgreSQL integration tests: `TripAiReadServiceTest`,
`TripAiReadIT`. Run from `src/backend` with Java 21 and PostgreSQL 16:

```text
.\mvnw.cmd -B -ntp -Dtest=TripAiReadServiceTest test
.\mvnw.cmd -B -ntp -Dit.test=TripAiReadIT verify -DfailIfNoTests=true
```

Final clean Docker Maven `clean verify` on Java 21 and PostgreSQL 16.16:
**BUILD SUCCESS**. Surefire passed 310 tests; Failsafe passed 294 tests.
Total: **604 tests, 0 failures, 0 errors, 0 skipped**. Build duration:
1 minute 45 seconds. Completed at `2026-12-05T15:03:07Z`. This final clean
build supersedes the earlier Java 25 host test counts and environment limits.

The previous failed non-clean build contained stale A01 artifacts, including
the V6 migration and `VehicleAssignmentGuardsIT`. A fresh test database and
clean build resolved those failures without production code changes.

`TripAiReadTransactionTest` starts with no caller transaction and checks
Spring read-only and REPEATABLE_READ metadata from repository mock execution
for all three service methods. It uses a test transaction manager and **does
not verify PostgreSQL/JDBC transaction state**. The class-level transaction
in `TripAiReadIT` makes service calls join the test transaction, so that class
also does not independently prove that the service opens its own PostgreSQL
read-only REPEATABLE_READ transaction. Unit tests cover
catalog/search/details read-failure mapping to `TRIP_DATA_UNAVAILABLE` and
unchanged `TRIP_NOT_FOUND` behavior.

`TripAiReadIT.catalogUsesServedStopsAndActiveVehicleTypesOnly` now adds an
inactive Vehicle with a distinct type, an inactive Stop served by an active
Route, and an active Stop served only by an inactive Route. Its class-level
transaction still rolls all inserted rows back. The integration class also
covers the existing cutoff, Vietnam-local boarding date, segment fare, budget,
partial-facts, and missing-Trip cases; those cases were not duplicated in
unit tests.
