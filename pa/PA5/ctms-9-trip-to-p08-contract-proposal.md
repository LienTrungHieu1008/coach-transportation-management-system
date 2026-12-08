# CTMS-9 - Trip facts for P08 proposal

**Status: C1-confirmed request baseline plus unapproved proposals; not implemented.**
Reviewers: Nhật Huy (Booking owner), Khánh Hoàng and project lead Trung Hiếu, with
Trip owner Minh Phương. Do not change `TripQueryPort`, `TripSeatFacts`, OpenAPI or
Booking. Making a snapshot token mandatory or changing the C1 request shape needs
explicit agreement from Huy, Hoàng and Trung Hiếu.

Review sources: [Nhật Huy](https://github.com/LienTrungHieu1008/coach-transportation-management-system/pull/24#pullrequestreview-6115055692)
and [Khánh Hoàng](https://github.com/LienTrungHieu1008/coach-transportation-management-system/pull/24#pullrequestreview-6125068698).
The C1 Confirm request below is already confirmed and remains unchanged. Huy agreed
with additive `TripBookingFacts` and an unchanged P07 contract; transaction,
locking, Trip reassignment and idempotency details remain proposals pending team,
integration and maintainer approval. Nothing in this document is claimed to be
fully implemented.

## C1-confirmed Confirm request

`POST /api/v1/bookings` accepts the Trip, ordered Segment, one to six seats and an
expected total:

```json
{
  "tripId": "trip-uuid",
  "fromStopId": "boarding-stop-uuid",
  "toStopId": "alighting-stop-uuid",
  "seats": [
    {
      "physicalSeatId": "physical-seat-uuid",
      "travellerName": "Passenger name"
    }
  ],
  "expectedTotalAmountVnd": 185000
}
```

`expectedTotalAmountVnd` is a required integer VND amount supplied for comparison,
not an authoritative price. The backend recalculates the total from the verified
Segment fare and selected seat count. If the calculated total differs from
`expectedTotalAmountVnd`, return `409 PRICE_CHANGED` and create no Booking or
allocation. A missing/malformed amount is an invalid request, not a price of zero.

## Additive Trip-to-Booking contract

The current `TripSeatFacts` verifies Trip status, Segment indexes, first-stop
cutoff and physical layout for P07, but does not contain selected boarding/
alighting instants or the Segment fare. Recommend an additive DTO/method rather
than changing the existing P07 method's result shape. Huy agreed with this
additive direction and with preserving P07 unchanged:

```java
TripBookingFacts getBookingFacts(
    UUID tripId, UUID fromStopId, UUID toStopId, Instant asOf);

record TripBookingFacts(
    TripSeatFacts seatFacts,
    Instant boardingTime,
    Instant alightingTime,
    long fareAmountVndPerSeat
) {}
```

This is a proposal, not source code. `seatFacts` preserves the verified P07
Segment, status, cutoff, layout and caller-provided `asOf`. `boardingTime` is the
selected boarding TripStop's configured planned departure; `alightingTime` is the
selected alighting TripStop's configured planned arrival. The fare is the integer
VND sum of every configured consecutive leg between those ordered Stops,
identical per seat. No schedule reconstruction, client-supplied price, inferred
time or invented fare is allowed. An explicitly configured zero-VND fare is valid;
a missing required time or leg fare must produce a typed incomplete/unavailable-
facts error. All instants are UTC `Instant`; display timezone remains
`Asia/Ho_Chi_Minh`.

The method must return complete essential data or a typed `TripQueryException`.
Preview uses one coherent read-only snapshot for status, route ordering, planned
TripStop timestamps, fare rows, physical layout and current availability. It does
not take row locks and creates no write, Booking or Hold. REPEATABLE_READ may be
an implementation choice for that read snapshot, but is not a requirement for
Confirm. Use the same authoritative preview `asOf` for eligibility and first-stop
cutoff; equality is closed.

## P08 flow boundaries

1. A Passenger-authenticated preview accepts Trip ID, ordered Stop IDs, one to six
   distinct physical-seat IDs and one traveller name per seat. Session identity
   and account contacts come from the server, not request-supplied account IDs.
2. Preview reads `TripBookingFacts` and current availability, validates that every
   selected seat belongs to this Trip's layout, that the Segment is valid and
   sellable, and that no confirmed/unexpired overlapping allocation blocks it.
   Preview creates no Booking/hold and makes no availability promise.
3. Confirm uses the unchanged C1 request above and a proposed READ_COMMITTED write
   transaction. It locks the Trip through a Trip-owned port, then obtains one
   authoritative server time after lock acquisition. After locking, it re-reads
   and revalidates Trip status, first-stop cutoff, ordered Segment, planned times,
   consecutive-leg fare, layout, membership of every selected seat, and current
   overlapping allocations. Booking must not directly query Trip-owned tables.
   It recalculates the total and compares it with `expectedTotalAmountVnd`;
   client-provided prices and times are never authoritative.
4. If the recalculated total differs from `expectedTotalAmountVnd`, return
   `409 PRICE_CHANGED`; do not create any Booking/hold.
5. If any requested seat is now unavailable on an overlapping Segment, return
   `409 SEAT_CONFLICT`, refreshable availability information, and create no partial
   allocation.
6. Otherwise create one Pending Booking, 1-6 BookingSeats and all Hold
   SeatAllocations in one transaction. Capture `holdCreatedAt` from the
   authoritative server clock after waiting for the required locks and immediately
   before creating the Booking/Holds; set `expiresAt = holdCreatedAt + 10 minutes`.
   This does not claim to capture the exact database commit instant. Failure or
   rollback creates no hold or partial record. If idempotent retries are adopted,
   a retry must not extend the original expiry. Idempotency behavior remains an
   optional unresolved proposal, not part of the C1 request.

Every relevant Trip mutation, including status, fare, schedule or Vehicle/layout
change, must follow the same Trip-owned locking order used by Confirm so it cannot
race the post-lock revalidation. READ_COMMITTED plus this proposed locking protocol
replaces any claim that REPEATABLE_READ alone prevents two confirmations from
holding the same seat. The precise lock/index/serialization design is still a
proposal, not a finalized approved contract.

Seat membership is validated in both Preview and Confirm. A physical-seat ID from
another Vehicle/layout is rejected (proposed `SEAT_NOT_IN_LAYOUT`) without creating
a Booking, Hold or partial allocation. Reassigning a Trip that already has any
allocation requires a coordinated cross-module rule; this proposal recommends
blocking reassignment, but that decision remains pending approval.

## Optional proposal: preview snapshot and idempotency

An optional later addition is for Preview to return an opaque
`previewSnapshotToken` and server-owned `expiresAt`. The immutable snapshot
represented by the token would be bound to the authenticated Passenger and contain
the verified Trip ID, ordered Segment/Stop IDs, exact set of selected
physical-seat IDs, boarding/alighting instants, per-seat fare and total fare
reviewed by that Passenger. It would not be editable or rebound to another user,
Trip, Segment, seat set or fare after creation.

Neither `previewSnapshotToken` nor `idempotencyKey` is required for initial
integration or by C1. No new Confirm request field is mandatory. One
possible additive request is:

```json
{
  "tripId": "trip-uuid",
  "fromStopId": "boarding-stop-uuid",
  "toStopId": "alighting-stop-uuid",
  "seats": [
    {
      "physicalSeatId": "physical-seat-uuid",
      "travellerName": "Passenger name"
    }
  ],
  "expectedTotalAmountVnd": 185000,
  "previewSnapshotToken": "opaque-server-issued-token",
  "idempotencyKey": "client-generated-key"
}
```

If adopted, the token could bind the request to that preview and confirm could
reject an expired or mismatched snapshot. The backend must still recalculate the
total and compare it with `expectedTotalAmountVnd`; a changed total returns
`409 PRICE_CHANGED` with no Booking/allocation. Requiring the token, adding either
field as mandatory, or otherwise changing the C1 request is unresolved and needs
agreement from Huy, Hoàng and Trung Hiếu.

If an idempotency key is adopted, retries with the same key must not extend the
original hold expiry. Idempotency behavior, scope, persistence/retention and the
request/response contract remain decisions for Huy, Hoàng and Trung Hiếu. Snapshot
lifetime and persistence strategy (for example an immutable DB record or a signed
opaque token with replay protection) also remain unresolved. Never hold a DB
transaction or seat lock while waiting for Passenger confirmation.

## Errors and P07 compatibility

Proposed typed internal errors: `TRIP_NOT_FOUND`, `STOP_NOT_SERVED`,
`INVALID_SEGMENT`, `TRIP_NOT_BOOKABLE`, `ESSENTIAL_DATA_INCOMPLETE`,
`TRIP_DATA_UNAVAILABLE`, `PRICE_CHANGED`, `SEAT_NOT_IN_LAYOUT`,
`SEAT_CONFLICT`, `INVALID_SELECTION`, and `IDEMPOTENCY_KEY_REUSED`.
For confirmation, map price/conflict to HTTP 409; invalid shape/UUID to 400;
invalid segment or selection to 422; missing Trip to 404; unavailable facts to
503. Authentication/authorization and CSRF retain the existing Identity contract.
Do not expose SQL, account contact data or another passenger's booking information.

P07 remains read-only and keeps its existing `GET` DTO and `TripQueryPort` method.
The additive method shares the same eligibility, segment and layout rules; it
must not let P07 callers hold seats or make the GET a reservation. `Booking` owns
Booking/Hold writes and allocation-conflict checks; Trip owns Trip-table reads and
the Trip lock exposed through its port. Confirm uses the same database/transaction
manager and REQUIRED propagation for atomic Booking + Hold creation, with proposed
READ_COMMITTED isolation and post-lock revalidation. Booking must not query Trip
tables directly. Review must approve lock/index/serialization details before
implementation.

## Decisions needed before implementation

1. Which Trip-owned lock/index/serialization implementation will the integration
   owners and maintainer approve for READ_COMMITTED Confirm and relevant Trip
   mutations?
2. Is Trip Vehicle reassignment blocked whenever any allocation exists, and what
   coordinated error/cleanup rule applies?
3. If the optional snapshot proposal is adopted later, what are its lifetime and
   replay behavior?
4. If idempotency is adopted, what behavior, scope, persistence/retention and
   request/response contract does Booking require?
5. What response body should accompany `PRICE_CHANGED`, `SEAT_CONFLICT` and
   `SEAT_NOT_IN_LAYOUT`?
