# CTMS-22 A01 - Vehicle contract proposal

**Status: proposal only; not approved or implemented.** This document separates
the existing C1/platform constraints, reviewer-aligned decisions, and unresolved
items that still require integration and maintainer approval. It does not change
the published OpenAPI, Flyway migrations, production code or frontend.

Review sources: [Nhật Huy](https://github.com/LienTrungHieu1008/coach-transportation-management-system/pull/24#pullrequestreview-6115055692)
and [Khánh Hoàng](https://github.com/LienTrungHieu1008/coach-transportation-management-system/pull/24#pullrequestreview-6125068698).
Their agreement below aligns the proposal for further review; it is not final
maintainer approval and does not mean the contract is implemented.

## Decision status

- **Existing constraints:** the four template codes, capacities and coordinates
  already used by the backend/PA5 data; backend ownership of capacity and physical
  seat identity; UUID/JSON/error-envelope conventions; new migrations instead of
  rewriting applied V3; preservation of Trip, Booking and Ticket history.
- **Reviewer-aligned proposal:** the catalog/API shapes, plate normalization,
  PATCH field scope, durable `ever_assigned_to_trip` marker, immutability and
  serialization rules described below.
- **Unresolved:** inactive-Vehicle behavior for already assigned Trips, exact
  `vehicle_type` persistence mapping, PATCH response semantics, and integration/
  maintainer approval.

## Resource and template catalog

Keep the existing backend-owned catalog of four template codes. Their codes,
capacities and coordinates must not be renamed or reinterpreted by this proposal:

| `templateCode` | Display name | Capacity | Seat coordinate pattern |
|---|---|---:|---|
| `SEATED_29` | Ghế ngồi 29 chỗ | 29 | One deck; rows 0-5 have columns 0,1,3,4; row 6 has columns 0-4. |
| `SEATED_45` | Ghế ngồi 45 chỗ | 45 | One deck; rows 0-9 have columns 0,1,3,4; row 10 has columns 0-4. |
| `LIMO_16` | Limousine 16 chỗ | 16 | One deck; rows 0-3 have columns 0,2,3; row 4 has columns 0-3. |
| `SLEEPER_34` | Giường nằm 34 chỗ | 34 | Decks 0 and 1; each has rows 0-4 with columns 0,2,4, and row 5 with columns 0,4. |

Seat labels are generated from the chosen template, but `physicalSeatId` is a
separately generated stable UUID and never derived from label or coordinates.
Capacity and positions are derived by the backend, not accepted from the admin.
Changes to a catalog template's coordinate definition require an explicit new
version/code and must not silently reinterpret previously persisted vehicles or
their coordinates.

To avoid two production catalogs, keep the canonical definition in a backend
`VehicleLayoutTemplate` catalog and expose it to the admin UI through a secured
`GET /api/v1/admin/vehicle-layout-templates`. The frontend
must render that response rather than carry a second editable list of codes,
capacities or seat coordinates. Persist `templateCode` in existing
`vehicle.layout_template`; do not add a separate catalog table unless maintainers
decide templates must be database-managed. The exact mapping between these public
template codes and persisted `vehicle_type` remains unresolved.

## Proposed admin JSON

Create:

```http
POST /api/v1/admin/vehicles
Content-Type: application/json
```

```json
{
  "vehicleCode": "BUS-001",
  "licensePlate": "29A-123.45",
  "templateCode": "SEATED_29"
}
```

The server validates admin authority, normalizes the plate, derives `capacity=29`, generates
`vehicleId`, unique `seatLayoutId` and one `physicalSeatId` per catalog position,
and persists the Vehicle and all seats in one transaction. POST and detail GET
return the following response shape; the abbreviated example shows one element,
while an actual response returns the complete derived layout. Each `seats`
element contains exactly the five fields shown:

```json
{
  "vehicleId": "vehicle-uuid",
  "vehicleCode": "BUS-001",
  "licensePlate": "29A-123.45",
  "templateCode": "SEATED_29",
  "capacity": 29,
  "isActive": true,
  "everAssignedToTrip": false,
  "seatLayoutId": "layout-uuid",
  "seats": [
    {
      "physicalSeatId": "physical-seat-uuid",
      "label": "S01",
      "deck": 0,
      "row": 0,
      "column": 0
    }
  ]
}
```

`GET /api/v1/admin/vehicles/{vehicleId}` uses the same detail shape. The list
`GET /api/v1/admin/vehicles` returns Vehicle summaries with `vehicleCode` and
`everAssignedToTrip` but does **not** include `seats`.

POST and PATCH explicitly reject client-supplied `capacity`, `seatLayoutId`,
`seats` or `physicalSeatId` with `400 INVALID_REQUEST`; unknown properties are not
silently ignored. Capacity, layout identity and every physical-seat identity are
server-owned.

Proposed lifecycle operations are `GET /api/v1/admin/vehicles`,
`GET /api/v1/admin/vehicles/{vehicleId}`, and
`PATCH /api/v1/admin/vehicles/{vehicleId}` for allowed metadata/active-state
changes. Do not make a full-replacement `PUT` that can accidentally overwrite a
layout. Activation and deactivation use PATCH rather than a separate action
endpoint. PATCH accepts only `vehicleCode`, `licensePlate`, `isActive` and
`templateCode`:

```json
{
  "vehicleCode": "BUS-001",
  "licensePlate": "29A-123.45",
  "isActive": true,
  "templateCode": "SEATED_29"
}
```

Changing `templateCode` is permitted only while `everAssignedToTrip=false`; an
actual template change after any assignment returns
`409 VEHICLE_LAYOUT_IMMUTABLE`. The exact PATCH success response/status semantics
remain unresolved. Delete remains a separate
`DELETE /api/v1/admin/vehicles/{vehicleId}` proposal.

## Invariants and errors

- Normalize a plate by trimming surrounding whitespace and converting letters to
  uppercase before storage and uniqueness comparison; preserve punctuation such
  as `.` and `-`.
- Reject a duplicate canonical plate with `409 VEHICLE_LICENSE_PLATE_CONFLICT`.
- Unknown template or malformed/unsupported template code: `422 INVALID_VEHICLE_TEMPLATE`.
- Capacity is always server-derived. Persisted seat count must equal catalog
  capacity before the Vehicle can be assigned.
- Add a monotonic `vehicle.ever_assigned_to_trip` marker in a **new migration**;
  default it to `false`, set it atomically on the first Trip assignment and never
  reset it. Never rewrite V3.
- Assignment history must survive Trip reassignment: after Trip moves from Vehicle
  A to B, A remains marked assigned and B is marked in the same coordinated
  assignment flow. Retain or cancel assigned Trip records rather than hard-delete
  them so Trip, Booking and Ticket history remains available.
- Once `ever_assigned_to_trip=true`, template, capacity, layout ID and all
  physical-seat UUID/labels/coordinates are immutable even if every associated
  Trip is cancelled/completed or later reassigned. A template change receives
  `409 VEHICLE_LAYOUT_IMMUTABLE`; create another Vehicle instead.
- Delete is allowed only when `ever_assigned_to_trip=false`; otherwise return
  `409 VEHICLE_REFERENCED`. Checks must use the durable marker, not only current
  `trip.vehicle_id` references.
- Trip assignment/reassignment and Vehicle structural mutation/deletion must use
  one agreed serialization/locking protocol. The marker update, assignment and
  structural checks must not race.
- Setting a Vehicle inactive must preserve existing Trip, Booking and Ticket
  history. Whether already assigned Trips remain sellable is unresolved. Current
  P04/P05/P07 active checks must not be assumed to retain their present behavior
  after an `isActive` change; the cross-module rule requires approval before PATCH
  implementation. New assignment to an inactive Vehicle remains rejected with
  `409 VEHICLE_INACTIVE` in this proposal.
- Missing resource: `404 VEHICLE_NOT_FOUND`; invalid fields: `400 INVALID_REQUEST`;
  unauthorized/forbidden follows the existing session/CSRF security contract;
  unexpected persistence failure: standard `500 INTERNAL_ERROR`.

All errors use the standard envelope:

```json
{
  "code": "VEHICLE_LICENSE_PLATE_CONFLICT",
  "message": "Biển số xe đã tồn tại",
  "fieldErrors": [
    {"field": "licensePlate", "message": "Chọn biển số khác"}
  ]
}
```

Existing V3 already contains `license_plate`,
`layout_template`, `capacity`, unique `seat_layout_id`, `is_active`, physical
seat identities and a Trip→Vehicle FK. Any additional uniqueness/mutability
constraint must be a new migration; never edit applied V3. Existing P07 continues
to use `vehicle.seat_layout_id` and persisted `physical_seat` IDs. Do not expose
JPA entities or bypass `TripQueryPort`.

The reviewer-aligned marker and JSON rules still require integration and
maintainer approval. This proposal does not claim that a migration, API or locking
protocol already exists.

## Review questions

1. When a Vehicle becomes inactive, do already assigned Trips remain sellable,
   and how must P04/P05/P07 respond?
2. What exact persisted `vehicle_type` value maps to each public template code?
3. What status/body does a successful PATCH return?
4. Which Trip-owned locking/serialization protocol coordinates assignment,
   reassignment, structural mutation and the monotonic marker?
5. Do the integration owners and maintainer approve these reviewer-aligned rules?
