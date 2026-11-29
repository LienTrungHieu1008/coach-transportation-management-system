# CTMS-9 - Trip facts for P08 proposal

**Status: C1-confirmed request baseline plus unapproved proposals; not implemented.**
Reviewers: Nhật Huy (Booking owner), Khánh Hoàng and project lead Trung Hiếu, with
Trip owner Minh Phương. Do not change `TripQueryPort`, `TripSeatFacts`, OpenAPI or
Booking. Making a snapshot token mandatory or changing the C1 request shape needs
explicit agreement from Huy, Hoàng and Trung Hiếu.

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
than changing the existing P07 method's result shape:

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
Segment, status, cutoff, layout and caller-provided `asOf`. The two instants come
from the selected TripStops in the same `[fromStopIndex,toStopIndex)` segment;
the fare is the integer VND sum of the configured consecutive leg fares for that
segment, identical per seat. No schedule reconstruction, client-supplied price,
or inferred missing time is allowed. An explicitly configured zero-VND fare is a
valid value; missing fare data is not zero and must produce a typed incomplete/
unavailable-facts error. All instants are UTC `Instant`; display timezone remains
`Asia/Ho_Chi_Minh`.

The method must return complete essential data or a typed `TripQueryException`.
It must use one coherent PostgreSQL REPEATABLE_READ snapshot for status, route
ordering, actual TripStop timestamps, fare rows and physical layout. Use the same
authoritative `asOf` for eligibility and first-stop cutoff; equality is closed.
No seat locks/holds or writes occur during preview.

## P08 flow boundaries

1. A Passenger-authenticated preview accepts Trip ID, ordered Stop IDs, one to six
   distinct physical-seat IDs and one traveller name per seat. Session identity
   and account contacts come from the server, not request-supplied account IDs.
2. Preview reads `TripBookingFacts` and current availability, validates that every
   selected seat belongs to this Trip's layout, that the Segment is valid and
   sellable, and that no confirmed/unexpired overlapping allocation blocks it.
   Preview creates no Booking/hold and makes no availability promise.
3. Confirm uses the C1 request above. It re-reads current TripBookingFacts and
   revalidates the Segment, seat membership, status, first-stop cutoff and
   overlapping allocation inside the write transaction. It recalculates the
   total and compares it with `expectedTotalAmountVnd`; client-provided prices and
   times are never authoritative.
4. If the recalculated total differs from `expectedTotalAmountVnd`, return
   `409 PRICE_CHANGED`; do not create any Booking/hold.
5. If any requested seat is now unavailable on an overlapping Segment, return
   `409 SEAT_CONFLICT`, refreshable availability information, and create no partial
   allocation.
6. Otherwise create one Pending Booking, 1-6 BookingSeats and all Hold
   SeatAllocations with one server-derived `expiresAt = holdCreatedAt + 10 minutes`
   in one transaction. The hold clock starts only at successful commit. Failure
   at any write rolls back all records. Idempotency-key behavior is an optional
   proposal below, not part of the C1-required request.

## Optional proposal: preview snapshot and idempotency

An optional addition is for Preview to return an opaque
`previewSnapshotToken` and server-owned `expiresAt`. The immutable snapshot
represented by the token would be bound to the authenticated Passenger and contain
the verified Trip ID, ordered Segment/Stop IDs, exact set of selected
physical-seat IDs, boarding/alighting instants, per-seat fare and total fare
reviewed by that Passenger. It would not be editable or rebound to another user,
Trip, Segment, seat set or fare after creation.

Neither `previewSnapshotToken` nor `idempotencyKey` is required by C1. One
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

If an idempotency key is adopted, retries with the same key should return the
original result without extending the hold expiry. Snapshot lifetime, persistence
strategy (for example an immutable DB record or a signed opaque token with replay
protection), and idempotency-key scope/retention remain decisions for Huy, Hoàng
and Trung Hiếu. Never hold a DB transaction or seat lock while waiting for
Passenger confirmation.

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
concurrency/allocations and writes; `Trip` only supplies verified facts. Confirm
must use the same database/transaction manager and REQUIRED semantics for atomic
Booking + hold creation, while applying Huy's approved conflict-prevention
strategy. Review must decide lock/index/serialization details before implementation.

## Decisions needed before implementation

1. Do Huy, Hoàng and Trung Hiếu approve the C1 Confirm request as written, and
   separately, any required snapshot token or idempotency-key fields?
2. If the optional snapshot proposal is adopted, what are its lifetime and replay
   behavior?
3. If an idempotency key is adopted, what scope and persistence/retention does
   Booking require?
4. Which PostgreSQL concurrency strategy will guarantee no overlapping holds
   without locking during preview?
5. What response body should accompany `PRICE_CHANGED` and `SEAT_CONFLICT`?
