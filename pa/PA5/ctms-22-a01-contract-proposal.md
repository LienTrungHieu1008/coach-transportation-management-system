# CTMS-22 A01 - Vehicle contract proposal

**Status: proposal only; not approved or implemented.** Reviewers: Nhật Huy and
Khánh Hoàng. This proposal is separate from the CTMS-21 demo seed. It does not
change the published OpenAPI, Flyway migrations, or frontend.

## Resource and template catalog

Propose one backend-owned catalog of four versioned template codes:

| `templateCode` | Display name | Capacity | Seat coordinate pattern |
|---|---|---:|---|
| `SEATED_29` | Ghế ngồi 29 chỗ | 29 | One deck; rows 0-5 have columns 0,1,3,4; row 6 has columns 0-4. |
| `SEATED_45` | Ghế ngồi 45 chỗ | 45 | One deck; rows 0-9 have columns 0,1,3,4; row 10 has columns 0-4. |
| `LIMO_16` | Limousine 16 chỗ | 16 | One deck; rows 0-3 have columns 0,2,3; row 4 has columns 0-3. |
| `SLEEPER_34` | Giường nằm 34 chỗ | 34 | Decks 0 and 1; each has rows 0-4 with columns 0,2,4, and row 5 with columns 0,4. |

Seat labels are generated from the chosen template, but `physicalSeatId` is a
separately generated stable UUID and never derived from label or coordinates.
Capacity and positions are derived by the backend, not accepted from the admin.
Template changes require an explicit new version/code and must not silently
reinterpret previously persisted vehicles.

To avoid two production catalogs, keep the canonical definition in a backend
`VehicleLayoutTemplate` catalog and expose it to the admin UI through a secured
read endpoint such as `GET /api/v1/admin/vehicle-layout-templates`. The frontend
must render that response rather than carry a second editable list of codes,
capacities or seat coordinates. Persist `templateCode` in existing
`vehicle.layout_template`; do not add a separate catalog table unless maintainers
decide templates must be database-managed.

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

The server validates admin authority, derives `capacity=29`, generates
`vehicleId`, unique `seatLayoutId` and one `physicalSeatId` per catalog position,
and persists the Vehicle and all seats in one transaction. The response may
include `vehicleId`, normalized `licensePlate`, `templateCode`, derived
`capacity`, `isActive`, `seatLayoutId` and a `seatLayout` containing the stable
physical IDs, `label`, `deck`, `row` and `column`. A client-supplied capacity,
layout ID or physical-seat ID is rejected rather than trusted.

Proposed lifecycle operations are `GET /api/v1/admin/vehicles`,
`GET /api/v1/admin/vehicles/{vehicleId}`, and
`PATCH /api/v1/admin/vehicles/{vehicleId}` for allowed metadata/active-state
changes. Do not make a full-replacement `PUT` that can accidentally overwrite a
layout. Delete is a separate `DELETE /api/v1/admin/vehicles/{vehicleId}`.

## Invariants and errors

- Canonicalize a plate by trimming surrounding whitespace and case-folding before
  uniqueness comparison; retain punctuation. Maintainers must approve this
  normalization policy before schema/API work.
- Reject a duplicate canonical plate with `409 VEHICLE_LICENSE_PLATE_CONFLICT`.
- Unknown template or malformed/unsupported template code: `422 INVALID_VEHICLE_TEMPLATE`.
- Capacity is always server-derived. Persisted seat count must equal catalog
  capacity before the Vehicle can be assigned.
- Once any `trip.vehicle_id` references a Vehicle, its template, capacity, layout
  ID and all physical-seat UUID/labels/coordinates become immutable, even if all
  referenced Trips are cancelled/completed. A proposed change receives
  `409 VEHICLE_LAYOUT_IMMUTABLE`; create another Vehicle instead.
- Setting inactive blocks new Trip assignment with `409 VEHICLE_INACTIVE` but
  preserves all existing Trips, bookings and tickets and remains readable to
  historical operations. It does not cancel existing Trips.
- Delete is allowed only if no Trip has ever referenced the Vehicle; otherwise
  return `409 VEHICLE_REFERENCED`. A retained Trip row is a reference regardless
  of status. However, the existing Trip→Vehicle FK proves only that a current Trip
  row references the Vehicle. If a Trip is hard-deleted, that FK alone cannot
  prove the historical assignment ever happened.
- To enforce the "ever assigned" invariant, propose either (a) prohibit hard-delete
  of Trips that have ever had a Vehicle assignment (retain/cancel them instead), or
  (b) persist an append-only assignment-history row or monotonic
  `vehicle.ever_assigned_to_trip` marker set atomically on first assignment and
  never cleared. Vehicle layout mutation/deletion checks this durable history,
  not only currently existing Trip rows.
- Missing resource: `404 VEHICLE_NOT_FOUND`; invalid fields: `400 INVALID_REQUEST`;
  unauthorized/forbidden follows the existing session/CSRF security contract;
  unexpected persistence failure: standard `500 INTERNAL_ERROR`.

The exact canonical plate normalization, field validation and error envelope
require reviewer approval. Existing V3 already contains `license_plate`,
`layout_template`, `capacity`, unique `seat_layout_id`, `is_active`, physical
seat identities and a Trip→Vehicle FK. Any additional uniqueness/mutability
constraint must be a new migration; never edit applied V3. Existing P07 continues
to use `vehicle.seat_layout_id` and persisted `physical_seat` IDs. Do not expose
JPA entities or bypass `TripQueryPort`.

The historical-assignment mechanism is specifically unresolved: a foreign key
cannot protect against a Trip row being hard-deleted before the Vehicle is
changed/deleted. Huy and Hoàng must agree whether Trip history is retained or an
append-only/monotonic assignment marker is required before implementation.

## Review questions

1. Approve the four codes and the coordinate/label conventions?
2. Approve case-insensitive trimmed plate uniqueness with punctuation retained?
3. Is deactivation a field patch or an explicit action endpoint?
4. Confirm immutability means any historical Trip reference, regardless of Trip
   status; should hard-delete of such Trips be prohibited, or should an
   ever-assigned marker/history record be persisted?
