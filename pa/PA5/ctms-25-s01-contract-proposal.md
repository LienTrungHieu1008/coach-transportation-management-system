# CTMS-25 --- S01 Upcoming Departures Contract Proposal

**Status: proposal only; not approved or implemented.**

This proposal translates UC-S01 into a bounded PA5 implementation
contract. It records recommended decisions, current repository gaps, and
cross-module dependencies. It does not change production code, OpenAPI,
Flyway migrations, security configuration, or frontend behavior.

**Target repository path:** `pa/PA5/ctms-25-s01-contract-proposal.md`

## 1. Decision summary

  ----------------------------------------------------------------------------------------------
  Area             Proposed decision                                    Current constraint
  ---------------- ---------------------------------------------------- ------------------------
  Use case         Implement the Staff-facing read use case in Trip &   S01 is not implemented.
  ownership        Operations; obtain Ticket aggregates only through a
                   Booking-owned query port.

  Endpoint         `GET /api/v1/staff/upcoming-departures`              Must remain protected;
                                                                        never add a public
                                                                        security matcher.

  Date semantics   Filter by the first Route Stop's                     Do not use
                   `trip_stop.planned_departure_time`, interpreted in   `trip.departure_date` as
                   `Asia/Ho_Chi_Minh`.                                  a substitute.

  Default range    Today in Vietnam local time; a requested range       This is an operational
                   contains at most seven inclusive calendar dates.     departure-date filter,
                                                                        not P04's
                                                                        selected-boarding-date
                                                                        rule.

  Route/status     Optional `routeId` and optional exact Trip `status`. V3 already stores Route
  filters                                                               and Trip status.

  Ticket metrics   `confirmedIssuedTicketCount = Valid + Checked In`;   Ticket persistence and
                   `checkedInTicketCount = Checked In`; exclude         `BookingQueryPort` are
                   Cancelled Tickets.                                   not implemented in the
                                                                        current PA4 baseline.

  Trip code        Expose a real canonical `tripCode`; do not invent    V3 has no `trip_code`
                   one from a truncated UUID or substitute `routeCode`. column.

  Consistency      One read-only `REPEATABLE_READ` transaction and one  Booking port and Ticket
                   server `asOf`; Trip and Booking reads share the same implementation must
                   DataSource and transaction.                          participate in the
                                                                        caller's transaction.

  Authorization    Active Staff session and Staff role required.        Staff login/role flow is
                                                                        not complete in the
                                                                        current PA4 baseline.
  ----------------------------------------------------------------------------------------------

## 2. Requirements baseline

UC-S01, Use-Case Specification edition 1.8, defines:

1.  Staff opens Upcoming Departures.
2.  The system verifies Staff access and displays today's Trips ordered
    by planned first-Stop departure time ascending.
3.  Each row shows Trip code, Route, first-Stop departure time, assigned
    Vehicle, Trip status, confirmed-issued Ticket count (Valid plus
    Checked In), and Checked In Ticket count.
4.  Staff may filter by Route, date/date range, and Trip status; the
    selected range must not exceed seven days.
5.  The system validates filters, displays matching Trips in departure
    order, and lets Staff select a Trip for a related operational
    function.

Relevant alternatives and guarantees:

-   An unauthenticated, unauthorized, or expired Staff session must not
    reveal protected data.
-   An invalid date range must be rejected with a correction path.
-   No matching departures is a valid empty result, distinct from a
    retrieval failure.
-   The use case is read-only; it does not update Trip or Booking state.

Authoritative rules:

-   **BR-S01-01:** Default date is today in Vietnam local time. The
    operational departure-date filter uses the Route's first-Stop
    planned departure date. This differs from Passenger P04's
    boarding-date rule.
-   **BR-S01-02:** Show the specified Trip, Route, departure, Vehicle,
    status, and Ticket counts. Confirmed-issued count is Valid plus
    Checked In; Cancelled Tickets are excluded.
-   **BR-S01-03:** Order by departure time ascending; do not update Trip
    or Booking state.

## 3. Current repository facts and gaps

### 3.1 Trip & Operations data already available in V3

`V3__trip_read_model.sql` defines:

-   `trip`: `trip_id`, `route_id`, `schedule_id`, `vehicle_id`,
    `departure_date`, `status`.
-   `route`: `route_id`, `route_code`, `route_name`, `is_active`.
-   `route_stop`: ordered Stops using zero-based `stop_order`.
-   `trip_stop`: planned arrival/departure timestamps for each Trip
    Stop.
-   `vehicle`: `vehicle_id`, `vehicle_code`, `license_plate`,
    `vehicle_type`, `capacity`, layout fields, and `is_active`.
-   Trip status values: `Scheduled`, `Departed`, `Completed`,
    `Cancelled`.

The first Stop is the Route Stop whose `route_stop.stop_order = 0`. Its
planned departure must be read from the matching
`trip_stop.planned_departure_time`.

**Important:** `trip.departure_date` exists, but BR-S01-01 explicitly
defines the operational date from the first Stop's planned departure. Do
not silently fall back to `trip.departure_date`, a later Stop, or a
Passenger's selected boarding Stop.

### 3.2 Trip code is missing

V3 has `trip_id` but no `trip_code`. `route_code` is a Route identifier
and is not a Trip code.

Recommendation:

-   Keep `tripId` as the stable API identifier.
-   Add a real `trip_code` only through a separately reviewed, additive
    Flyway migration; never rewrite V3.
-   The Trip/Operations owner must define the canonical code format,
    uniqueness, generation, and backfill for existing Trips before the
    required display field can be accepted.
-   Do not label a shortened UUID or `route_code` as `tripCode`.

This is a blocking contract dependency for a fully compliant S01 screen.

### 3.3 Ticket facts are not available in V4

`V4__booking_availability.sql` currently creates `booking`,
`booking_seat`, and `seat_allocation`. It does not create Ticket,
Payment, or Check-in records.

The PA4 SAD describes Booking & Payment as the owner of Booking, Ticket,
and related payment/refund facts, but also explicitly says P08--P10,
payment, and Ticket flows were not implemented in PA4. The Booking
README likewise says there is no Booking creation, payment, or Ticket
flow yet.

Therefore:

-   A Booking is not a Ticket.
-   A BookingSeat is not proof of an issued Ticket.
-   A SeatAllocation is not proof of an issued Ticket or check-in.
-   Do not use counts from any of those V4 tables as S01 Ticket counts.
-   Do not return zero merely because the Ticket module or query port is
    absent.

The Ticket owner must supply real Ticket facts through a Booking-owned
port before the S01 response can claim to satisfy BR-S01-02.

### 3.4 Staff authorization is not yet implemented

The current `SecurityConfiguration` allows the existing public Passenger
GETs and requires authentication for other requests, but the PA4
architecture says login and Staff/Admin session behavior are not yet
implemented. The current configuration does not establish a verified
Staff role.

S01 must not be made public as a workaround. It depends on the Identity
owner providing authenticated Staff identity and role enforcement.

## 4. Proposed HTTP contract

### 4.1 Endpoint

``` http
GET /api/v1/staff/upcoming-departures
```

Protected by an active Staff session. No state changes.

### 4.2 Query parameters

  ---------------------------------------------------------------------
  Parameter                               Required Proposed validation
                                                   / meaning
  -------------------- --------------------------- --------------------
  `fromDate`                                    No Inclusive first
                                                   operational
                                                   departure date,
                                                   `YYYY-MM-DD`,
                                                   Vietnam local date.

  `toDate`                                      No Inclusive last
                                                   operational
                                                   departure date,
                                                   `YYYY-MM-DD`,
                                                   Vietnam local date.

  `routeId`                                     No One UUID identifying
                                                   the selected Route.

  `status`                                      No One exact Trip
                                                   status: `Scheduled`,
                                                   `Departed`,
                                                   `Completed`, or
                                                   `Cancelled`.
  ---------------------------------------------------------------------

Date rules:

-   If both `fromDate` and `toDate` are absent, use today's date in
    `Asia/Ho_Chi_Minh` for both.
-   If both are supplied, require `fromDate <= toDate` and no more than
    seven inclusive calendar dates.
-   A single-date filter is represented by equal `fromDate` and
    `toDate`.
-   Supplying only one of the two date parameters is invalid.
-   Reject malformed dates, malformed UUIDs, duplicate query parameters,
    blank values, and unknown parameters using the project's strict
    request-parsing convention.
-   A syntactically valid but unknown `routeId` produces an empty
    result, not a fabricated Route.

The seven-day rule is inclusive: `fromDate` through `fromDate + 6 days`
is the largest accepted range.

### 4.3 Date filtering

Use the first Stop's planned departure timestamp:

``` sql
route_stop.stop_order = 0
trip_stop.stop_id = route_stop.stop_id
trip_stop.trip_id = trip.trip_id
```

Convert the selected local-date range to a half-open timestamp interval:

``` text
[start of fromDate in Asia/Ho_Chi_Minh,
 start of day after toDate in Asia/Ho_Chi_Minh)
```

This includes the full final local date without relying on timestamp
precision.

Do not:

-   filter by `trip.departure_date`;
-   use the selected Passenger boarding Stop's departure time;
-   apply P04's 30-minute booking cutoff;
-   silently exclude Cancelled, Departed, or Completed Trips when no
    status filter is supplied;
-   add an undocumented `departure_time >= now` condition.

The optional status filter is the mechanism for narrowing Trip lifecycle
states. The default date view follows UC-S01 and includes matching Trips
across statuses.

### 4.4 Proposed success response

``` json
{
  "items": [
    {
      "tripId": "11111111-1111-4111-8111-111111111111",
      "tripCode": "A REAL CANONICAL TRIP CODE",
      "route": {
        "routeId": "22222222-2222-4222-8222-222222222222",
        "routeCode": "ROUTE-01",
        "routeName": "Ho Chi Minh City - Da Lat"
      },
      "firstStopDepartureTime": "2026-12-07T08:00:00Z",
      "vehicle": {
        "vehicleId": "33333333-3333-4333-8333-333333333333",
        "vehicleCode": "BUS-001",
        "licensePlate": "51B-123.45"
      },
      "status": "Scheduled",
      "confirmedIssuedTicketCount": 18,
      "checkedInTicketCount": 4
    }
  ],
  "filters": {
    "fromDate": "2026-12-07",
    "toDate": "2026-12-07",
    "routeId": null,
    "status": null
  },
  "serverTime": "2026-12-06T12:00:00Z"
}
```

The values above are illustrative only; they are not repository seed
data or approved Trip-code examples.

Response rules:

-   `tripId` is the stable UUID; `tripCode` is the canonical business
    display code once its source is approved and implemented.
-   `route` uses existing Route identity/code/name.
-   `firstStopDepartureTime` is the first Stop's planned departure,
    serialized as ISO-8601 UTC.
-   `vehicle` uses the assigned Vehicle's real ID, code, and license
    plate.
-   `status` uses the existing Trip status vocabulary.
-   Counts are non-negative integers. `checkedInTicketCount` must not
    exceed `confirmedIssuedTicketCount`.
-   `items` is always present; no matches returns `200` with an empty
    array.
-   Sort ascending by `firstStopDepartureTime`; use canonical UUID text
    ascending as a deterministic tie-breaker.
-   `serverTime` is the one server `asOf` captured for the request.
-   All responses use `Cache-Control: no-store`.

No pagination is added in this proposal because UC-S01 does not specify
it. Add it only if the owner later approves a bounded-list contract.

## 5. Booking-owned Ticket query contract

### 5.1 Ownership boundary

The S01 application service belongs to Trip & Operations. It may not
query Booking-owned tables directly.

Add a Booking-owned contract package when the Ticket capability is
implemented:

``` text
vn.edu.team11.coach.booking.contract
```

Proposed logical interface:

``` java
Map<UUID, TripTicketCounts> getTicketCountsByTripIds(List<UUID> tripIds);

record TripTicketCounts(
    long confirmedIssuedTicketCount,
    long checkedInTicketCount
) {}
```

This is a proposal for the contract shape, not an existing interface.

### 5.2 Counting semantics

For each requested Trip:

-   `confirmedIssuedTicketCount` counts Ticket records in `Valid` plus
    `Checked In` states.
-   `checkedInTicketCount` counts Ticket records in `Checked In` state.
-   `Cancelled` Tickets are excluded from both counts.
-   A successfully queried Trip with no Tickets returns an explicit
    `(0, 0)` aggregate.
-   The Booking adapter must return an aggregate for every requested
    Trip ID. A missing aggregate is not interpreted as zero.
-   Reject or fail on negative counts or
    `checkedInTicketCount > confirmedIssuedTicketCount`.

Do not infer either metric from Booking status, BookingSeat count,
SeatAllocation count, or payment attempts.

### 5.3 Transaction participation

`UpcomingDeparturesService` owns one read-only `REPEATABLE_READ`
transaction and captures one `asOf`.

The Booking query adapter must:

-   use the same PostgreSQL DataSource and transaction manager;
-   participate with `Propagation.MANDATORY` or the equivalent agreed
    REQUIRED boundary;
-   read the Ticket aggregate from the same snapshot;
-   never use `REQUIRES_NEW` for this read;
-   expose immutable DTOs, not Booking entities or repositories.

If Ticket facts cannot be retrieved or verified, the API must return a
retrieval error. It must not return a partial response with fabricated
zero counts.

Ticket persistence/schema remains Booking-owned and must be proposed by
that owner through a new migration. S01 must not create a duplicate
Ticket model in Trip & Operations.

## 6. Proposed backend architecture

``` text
Staff browser
    |
    | GET /api/v1/staff/upcoming-departures
    v
Trip API
    |
    v
UpcomingDeparturesService
    |-- captures one server asOf
    |-- validates/normalizes filters
    |-- starts read-only REPEATABLE_READ transaction
    |
    +--> Trip-owned repository
    |      |-- Trip + Route + first Route Stop
    |      |-- first-Stop planned departure
    |      |-- assigned Vehicle
    |      |-- canonical Trip code (after dependency is resolved)
    |
    +--> BookingQueryPort (Booking-owned contract)
           |-- issued Ticket count
           |-- Checked In Ticket count
           |-- same transaction snapshot
```

Suggested package placement:

``` text
trip/
  api/
    UpcomingDeparturesController
    UpcomingDeparturesRequestParser
    UpcomingDeparturesExceptionHandler
  application/
    UpcomingDeparturesService
    UpcomingDeparturesModels
    UpcomingDeparturesRepository
  infrastructure/
    PostgresUpcomingDeparturesRepository

booking/
  contract/
    BookingQueryPort
    TripTicketCounts
```

Names are illustrative; align with the repository's actual naming
conventions during implementation.

Do not reuse `TripSearchService` as the S01 service. P04 requires a
Passenger Segment and applies Scheduled/cutoff/fare/layout eligibility
rules that do not define S01's operational list. Reuse only appropriate
technical patterns such as strict parsing, `Clock`, `REPEATABLE_READ`,
immutable DTOs, `no-store`, and scoped exception handling.

## 7. Proposed error behavior

  ------------------------------------------------------------------------------------
                    HTTP Code                      Condition
  ---------------------- ------------------------- -----------------------------------
                     200 ---                       Matching Trips, or a valid empty
                                                   result.

                     400 `INVALID_REQUEST`         Malformed/duplicate/blank/unknown
                                                   query parameter, invalid date
                                                   syntax, malformed UUID, or invalid
                                                   status value.

                     401 `UNAUTHENTICATED`         No active authenticated session.

                     403 `FORBIDDEN`               Authenticated user is not Staff.

                     422 `INVALID_DATE_RANGE`      `fromDate > toDate` or range
                                                   exceeds seven inclusive calendar
                                                   dates.

                     503 `TRIP_DATA_UNAVAILABLE`   Trip/Booking data cannot be read or
                                                   verified, including an unavailable
                                                   Ticket query port.

                     500 `INTERNAL_ERROR`          Unexpected failure.
  ------------------------------------------------------------------------------------

Use the existing standard JSON error envelope:

``` json
{
  "code": "INVALID_DATE_RANGE",
  "message": "Choose a date range no longer than seven days.",
  "fieldErrors": [
    {
      "field": "toDate",
      "message": "The selected range must not exceed seven inclusive calendar dates."
    }
  ]
}
```

Messages are user-facing; the frontend branches on HTTP status and
`code`. Do not return SQL, stack traces, persistence details, Ticket
records, passenger details, or Booking references.

**Incomplete first-Stop time:** A Trip whose first Route Stop has no
`planned_departure_time` cannot be assigned to the required operational
departure date. Do not substitute `trip.departure_date` or a later
Stop's time. Proposed safe behavior is to fail the read with
`503 TRIP_DATA_UNAVAILABLE`, log the affected Trip ID internally, and
correct the Trip data; do not silently return a misleadingly complete
list. This behavior should be explicitly reviewed by the maintainer
because UC-S01 does not define a dedicated incomplete-Trip alternative.

## 8. Security contract

-   Require an active Staff session and verified Staff role for every
    request.
-   Keep the endpoint outside all public `permitAll()` matchers.
-   Do not treat mere authentication as Staff authorization.
-   Preserve the existing session-cookie and CSRF conventions; GET is
    read-only and does not require a CSRF write token.
-   Enforce the Staff inactivity timeout from the approved Identity
    contract (15 minutes in the PA3 SAD baseline).
-   Return 401 for no/expired session and 403 for an authenticated
    non-Staff user.
-   Do not reveal result counts or any Trip/Vehicle data before
    authorization succeeds.

Implementation depends on the Identity owner delivering the Staff
login/session/role capability. Do not weaken security or use a
development-only public bypass to demo S01.

## 9. Test and acceptance matrix

### Request validation

-   Default request uses today's `Asia/Ho_Chi_Minh` date.
-   One explicit date (`fromDate == toDate`) succeeds.
-   Seven inclusive dates succeed; eight are rejected.
-   `fromDate > toDate` is rejected.
-   Only one date parameter is rejected.
-   Invalid date, invalid UUID, unknown status, duplicate values, blank
    values, and unknown parameters are rejected.
-   Valid unknown `routeId` returns an empty result.

### Filtering and ordering

-   Route filter returns only Trips for that Route.
-   Each of the four supported statuses can be selected.
-   No status filter does not silently remove Cancelled, Departed, or
    Completed Trips.
-   Date membership is calculated from the first Stop's planned
    departure in Vietnam local time, including boundaries at local
    midnight.
-   A deliberately different `trip.departure_date` does not override the
    first-Stop timestamp.
-   A later Stop's departure time does not determine the operational
    date.
-   Results sort by first-Stop departure ascending with a deterministic
    tie-breaker.
-   Same-day Trips earlier than `serverTime` are not silently removed
    unless the UC owner separately approves that behavior.

### Ticket metrics

-   Valid Ticket increments issued count only.
-   Checked In Ticket increments both issued and checked-in counts.
-   Cancelled Ticket increments neither.
-   No Tickets returns explicit zero counts only after a successful
    Booking query.
-   Missing Booking aggregate, unavailable port, or persistence failure
    never becomes zero.
-   Counts are aggregated per Trip and do not expose individual
    Ticket/Passenger data.
-   `checkedInTicketCount <= confirmedIssuedTicketCount`.

### Snapshot and security

-   Trip/Route/Vehicle and Ticket counts are read from one
    `REPEATABLE_READ` snapshot.
-   Booking query participates in the caller's transaction and uses the
    same DataSource.
-   Unauthenticated and expired sessions return 401.
-   Authenticated Passenger/non-Staff returns 403.
-   Staff returns 200.
-   The endpoint is never public; unrelated public P04/P05/P07 matchers
    remain unchanged.
-   Responses include `Cache-Control: no-store`.
-   Empty result is distinct from 503 retrieval failure.
-   No database writes occur.

### Data-quality edge cases

-   Missing first-Stop `trip_stop` row or missing first-Stop departure
    is not replaced with `trip.departure_date`.
-   Missing canonical Trip code is not replaced with Route code or a
    truncated UUID.
-   Missing Ticket capability is not represented as zero counts.

## 10. Implementation sequence and ownership

1.  **Trip/Operations owner:** agree the canonical Trip-code source and
    provide the first-Stop facts/read query.
2.  **Booking owner:** implement Ticket persistence as part of Booking
    scope and publish `BookingQueryPort` with the aggregate semantics in
    Section 5.
3.  **Identity owner:** provide verified Staff session and role
    authorization; preserve the 15-minute Staff timeout.
4.  **S01 backend owner:** implement the protected read endpoint,
    parser, service, Trip repository, Booking port integration, error
    mapping, and tests.
5.  **Frontend owner:** build the Staff departure list, filters,
    empty/error/loading states, and Trip selection only after the
    API/security contract is available.
6.  **Integration/QA:** verify PostgreSQL-backed filtering, ticket
    counts, snapshot consistency, authorization, and empty-versus-error
    behavior.

No owner should bypass another module's persistence boundary. No V1--V4
migration is to be edited. Any new Trip-code or Ticket schema must be
additive and owned/reviewed by the responsible module.

## 11. Note for Liên Trung Hiếu

Hiếu --- this proposal proceeds with the UC-S01 requirements and keeps
the implementation within the existing modular-monolith boundaries. It
deliberately does not block on a meeting, but records the following
maintainer decisions/dependencies so the implementation does not invent
business data:

1.  **Trip code:** V3 has no `trip_code`. Recommended path is a new
    additive Trip-owned migration with a unique canonical code, plus a
    defined format/generation/backfill. Please confirm the code
    convention or assign the Trip owner to publish it. Until then,
    `tripId` remains the API key but is not presented as the required
    Trip code.
2.  **Ticket counts:** PA4 V4 has no Ticket data and no implemented
    `BookingQueryPort`. The Booking owner must provide real aggregate
    facts with the exact Valid + Checked In / Checked In /
    Cancelled-excluded semantics above. Until then, S01 must not ship
    fake zero counts or infer counts from
    Booking/BookingSeat/SeatAllocation.
3.  **Staff security:** S01 requires an actual Staff role/session. The
    endpoint must remain protected while Identity work is pending; no
    public matcher or authentication bypass.
4.  **Missing first-Stop departure:** the proposal recommends treating
    this as incomplete operational data and failing the read with
    `TRIP_DATA_UNAVAILABLE`, rather than substituting
    `trip.departure_date`. Please confirm this operational behavior when
    reviewing the contract.

These are explicit dependencies and review points, not claims of
existing approval. The proposal itself does not approve new schema,
Ticket semantics, or security behavior on behalf of the maintainer.

## 12. Source references

-   `docs/requirements/Team 11 - rup_ucspec-v2_final.extracted.md` ---
    UC-S01, BR-S01-01 through BR-S01-03, edition 1.8.
-   `docs/analysis and design/PA3_Group11_SAD_v1.3_final.extracted.md`
    --- Staff role/session baseline, Trip/Vehicle/Route domain, Ticket
    definition, BookingQueryPort architecture.
-   `docs/analysis and design/PA4_Group11_SAD_v2.0.md` --- PA4
    implementation scope and Booking & Payment ownership; Ticket and
    Staff use cases remain unimplemented in PA4.
-   `src/backend/src/main/resources/db/migration/V3__trip_read_model.sql`
    --- actual Route, Stop, Vehicle, Trip, RouteStop, TripStop, and
    LegFare schema.
-   `src/backend/src/main/resources/db/migration/V4__booking_availability.sql`
    --- actual Booking, BookingSeat, and SeatAllocation schema; no
    Ticket table.
-   `src/backend/src/main/java/vn/edu/team11/coach/booking/README.md`
    --- Booking/P07 boundary and explicit unimplemented
    Booking/payment/Ticket flows.
-   `src/backend/src/main/java/vn/edu/team11/coach/trip/application/TripSearchService.java`
    and `TripSearchPolicy.java` --- P04-specific behavior that must not
    be reused as S01 business policy.
-   `src/backend/src/main/java/vn/edu/team11/coach/identity/infrastructure/SecurityConfiguration.java`
    --- current public matchers and authenticated fallback; no completed
    Staff role flow.
-   `docs/contracts/architecture.md` and
    `docs/contracts/data-and-api.md` --- module ownership, ports,
    transaction, and API conventions.

------------------------------------------------------------------------

**Document status:** Draft for maintainer review. No production code,
migration, OpenAPI, branch, commit, or PR is changed by this proposal.
