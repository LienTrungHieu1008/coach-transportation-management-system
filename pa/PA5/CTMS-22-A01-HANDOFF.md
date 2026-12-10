# CTMS-22 A01 backend handoff

Scope: UC-A01 / BR-A01-01 to BR-A01-04. Repo work is on `CTMS-22-a01-vehicle-management`. See the [A01 proposal](https://github.com/LienTrungHieu1008/coach-transportation-management-system/blob/1cbb640423bb69afa98bd587fd174fc1ba2026db/pa/PA5/ctms-22-a01-contract-proposal.md) and [Huy's integration review](https://student-team-s1azck50.atlassian.net/browse/CTMS-22?focusedCommentId=10016).

## API and persistence

Use an authenticated `ROLE_ADMINISTRATOR` session. Fetch a CSRF token from `GET /api/session/csrf` and send it with the same session on POST, PATCH, and DELETE. The admin controller checks authorities before interpreting the UUID or JSON body. Anonymous reads and anonymous writes that pass CSRF receive 401. The existing security chain handles missing or invalid CSRF first and responds 403, including for anonymous writes. Passenger and Staff sessions receive 403.

| Method and path under `/api/v1/admin` | Success |
| --- | --- |
| GET `/vehicle-layout-templates` | 200, array of `templateCode`, `displayName`, `capacity`, and `seats` with label and coordinates |
| GET `/vehicles` | 200, array of summaries with `vehicleId`, `vehicleCode`, `licensePlate`, `templateCode`, `capacity`, `isActive`, and `everAssignedToTrip` |
| GET `/vehicles/{vehicleId}` | 200, detail with summary fields, `seatLayoutId`, and `seats` |
| POST `/vehicles` | 201 with Location and detail. Accepts `vehicleCode`, `licensePlate`, `templateCode` |
| PATCH `/vehicles/{vehicleId}` | 200 with detail. Accepts any nonempty subset of the POST fields and `isActive` |
| DELETE `/vehicles/{vehicleId}` | 204 for a vehicle never assigned to a Trip |

Each detail seat has `physicalSeatId`, `label`, `deck`, `row`, and `column`. JSON types are strict and explicit null, unknown fields, server-owned fields, and an empty patch return 400 `INVALID_REQUEST`. All errors use `code`, `message`, and `fieldErrors`. The service trims and uppercases plates and preserves punctuation. It also compares against canonicalized legacy plates. Concurrent A01 writes are backed by V3's unique constraint on the stored canonical plate. Writers outside A01 would need to follow the same normalization rule to get the same guarantee.

The request goes from the controller to `VehicleManagementService`, then through `VehicleRepository` to PostgreSQL. PATCH and DELETE acquire the Vehicle lock before reading seats and checking assignment history. PATCH applies metadata, structural, and active-state updates atomically. A genuine layout change regenerates seat and layout UUIDs only before assignment. Changing metadata or active state on an assigned Vehicle preserves both kinds of IDs. Deactivation updates only the Vehicle. V6 serializes Trip assignment against writes and rejects new assignments to inactive Vehicles.

## Inactive Vehicle audit

| Flow | Current branch behavior / approved decision |
| --- | --- |
| P04 | The P04 follow-up excludes explicitly inactive Vehicles from search candidates. A matching eligible Trip remains in the 200 response; null or missing Vehicle data still follows the incomplete-data path. Focused PostgreSQL regression passed; this does not supersede the dated characterization below. |
| P05 | Trip details remain readable, and `bookingEligibility` reports `ESSENTIAL_DATA_INCOMPLETE` with booking disabled when the layout cannot be verified because the Vehicle is inactive. |
| P07 | For an otherwise bookable Trip, the active-only Vehicle lookup produces the existing 409 `ESSENTIAL_DATA_INCOMPLETE`. The availability route exposes no available seats in that case. |
| P08 | Huy owns preview and creation. Both need to reject new bookings for inactive Vehicles. Creation must recheck eligibility before creating a hold and validate physical seat IDs against the current Trip Vehicle, including a seat ID taken from a different Vehicle. |
| P09 | [Maintainer-approved decision](https://github.com/LienTrungHieu1008/coach-transportation-management-system/pull/32#pullrequestreview-6205778840): Vehicle deactivation alone does not disqualify payment for an existing Booking. Payment may continue only while its Hold is valid and unexpired, the Trip is not `Cancelled`, and all other P09 eligibility checks pass. Check the existing Booking/Hold and payment facts rather than using the P07 new-sale gate alone. Huy must implement and verify this in P09; it is not implemented by A01. |

The same maintainer review confirms that deactivation preserves existing Bookings, tickets, and Hold expiration times. The A01 write does not cancel or release existing Holds, extend their `expiresAt`, or cancel their Trips. Normal expiry remains owned by Booking. New Trip assignment/reassignment to an inactive Vehicle is rejected separately from these existing Booking and payment rules. A Trip that will not run follows the proposed S04 cancellation/refund flow, pending confirmation.

P09 handoff to Huy (implementation and verification outstanding): test payment initiation and verified-success finalization for an existing Pending Booking with an unexpired Hold after Vehicle deactivation; confirm the original Hold expiry is unchanged. Also test that an expired Hold, a `Cancelled` Trip, or any other failed P09 eligibility check still prevents confirmation and Ticket issuance, with the existing P09 reconciliation rules for verified money received too late. Deactivation must not bypass ownership, attempt limits, saved amount, provider verification, or allocation checks. No P09 execution result is claimed here.

## Manual QA

Use an isolated demo database and unique vehicle codes and plates. Authenticate as Admin through P02 when testing session integration. Capture response status and body for each step. Record the observed result, tester, date, and defect link if a case fails.

| ID | Data and steps | Expected result | Actual result / status | Tester / tested date |
| --- | --- | --- | --- | --- |
| A01-01 | Read the catalog. POST `{"vehicleCode":"QA-A01-01","licensePlate":" 29a-123.45 ","templateCode":"SEATED_29"}`. GET detail and list. PATCH to `SLEEPER_34`, then delete before assignment. | Catalog capacities 29/45/16/34. Create returns 201, plate `29A-123.45`, and 29 seat IDs. List omits seats. PATCH returns 200 with 34 new seats and a new layout ID. Delete returns 204 and subsequent GET returns 404. | NOT RUN | — |
| A01-02 | Create `QA-A01-02A` with `51B-234.56`. Create `QA-A01-02B` with ` 51b-234.56 `. Try POST with `capacity` and PATCH with an unknown template. | Duplicate returns 409 `VEHICLE_LICENSE_PLATE_CONFLICT`. Server-owned field returns 400 `INVALID_REQUEST`. Unknown template returns 422 `INVALID_VEHICLE_TEMPLATE`. | NOT RUN | — |
| A01-03 | Assign a Trip to a 16-seat Vehicle and save its layout/seat IDs. Try template change and delete. Deactivate the Vehicle. Attempt a new assignment and repeat the detail GET. | Structural PATCH and DELETE return their 409 codes. Deactivation succeeds, layout and seat IDs stay stable, and the new assignment fails. Existing Trip and booking records remain. | NOT RUN | — |
| A01-04 | Give separate Trips a 16-seat and 34-seat Vehicle. Query P07 for a valid segment before cutoff. As Passenger, attempt P08 preview and creation with an ID from the other Vehicle, and repeat for a deactivated Vehicle. | P07 reports each Trip's own layout/IDs and correct seat count. P08 rejects the foreign seat and blocks new sales on the inactive Vehicle without changing existing holds. | NOT RUN | — |

## Automated QA

Docker Compose test database, PostgreSQL 16, Java 21. Tester: Codex. Tested date: 2026-12-02 (Vietnam time).

| Suite | Actual result |
| --- | --- |
| `VehicleManagementServiceTest` | 4 passed. Canonical creation, legacy plate conflict, assigned layout and delete rejection, stable seats on deactivation. |
| `AdminVehicleControllerIT` | 13 passed. Spring Security and CSRF, catalog, CRUD and validation, duplicate plate, and P07 with 16 and 34 seats. Deactivation preserved Trip, Booking, and allocation fixture rows. |
| `PostgresVehicleRepositoryIT` | 21 passed. Includes the statement snapshot regression. |
| `VehicleAssignmentGuardsIT` | 16 passed. Includes inactive assignment rejection and concurrent assignment/structural protection. |
| Full backend Maven `verify` | 659 passed (320 unit, 339 integration), with zero failures, errors, or skips. |

Focused reproduction from the repository root:

```powershell
docker compose -f compose.test.yaml run --rm backend-test sh ./mvnw -B -ntp verify '-Dtest=VehicleManagementServiceTest' '-Dit.test=AdminVehicleControllerIT,PostgresVehicleRepositoryIT,VehicleAssignmentGuardsIT' '-DfailIfNoTests=true'
docker compose -f compose.test.yaml run --rm backend-test sh ./mvnw -B -ntp verify '-DfailIfNoTests=true'
docker compose -f compose.test.yaml down
git diff --check
```

## Awaiting Trung Hiếu

- Confirm the persisted mapping: `SEATED_29` and `SEATED_45` → `Ghế ngồi`, `LIMO_16` → `Limousine`, and `SLEEPER_34` → `Giường nằm`. It is implemented as proposed and remains pending.
- Confirm PATCH 200 Vehicle Detail and the catalog/list contract for frontend integration with Hoàng.
- Confirm P08/Huy's write-time coordination with Trip and S04 when an affected Trip cannot operate. P04 search behavior and the P09 decision for existing live Holds are approved; Huy's P09 implementation and verification remain outstanding.
- Review V6 locking with A03 assignment/reassignment and approve integration order with P02 [PR #31](https://github.com/LienTrungHieu1008/coach-transportation-management-system/pull/31). Confirm whether Identity should return 401 for anonymous writes rejected during CSRF processing.

## Maintainer Review Notes — 2026-12-02

The following items are recorded for Liên Trung Hiếu's review and confirmation.

### 1. Authentication and CSRF behavior

Observed behavior in `AdminVehicleControllerIT`:

| Scenario | HTTP status |
|---|---:|
| Anonymous GET | 401 |
| Anonymous POST with valid CSRF | 401 |
| Anonymous POST without valid CSRF | 403 |
| Passenger / Staff requests | 403 |
| Administrator write without or with invalid CSRF | 403 |

Maintainer confirmation requested: Confirm that this behavior is accepted for all A01 endpoints. No SecurityConfiguration workaround is proposed.

### 2. Duplicate vehicleCode response

Current behavior:
- Duplicate `vehicleCode`: `400 INVALID_REQUEST`, with a field error.
- Duplicate normalized `licensePlate`: `409 VEHICLE_LICENSE_PLATE_CONFLICT`.

Maintainer decision requested: Confirm whether duplicate vehicle codes should also return HTTP 409 with a dedicated conflict error.

### 3. Cache-Control policy

- Error responses include `Cache-Control: no-store`.
- Successful Admin Vehicle responses have not yet been explicitly verified.

Maintainer decision requested: Confirm whether all Admin Vehicle endpoints should return `Cache-Control: no-store`, including successful GET, POST, PATCH and DELETE responses.

### 4. Additional integration-test recommendations

Recommended supplementary coverage:
- Duplicate JSON object keys.
- Invalid or unsupported request Content-Type.
- Malformed or non-canonical Vehicle UUID.
- `Cache-Control: no-store` assertions on successful responses.

These are additional coverage recommendations, not confirmed implementation defects.

### 5. Implementation status

- Existing implementation and passing test results are preserved.
- No production code, Flyway migration, OpenAPI contract or frontend changes are included in these review notes.
- Manual UI/QA acceptance remains NOT RUN.
- P08/P09 integration and outstanding maintainer decisions remain subject to their respective owners.

**Requested action:** Liên Trung Hiếu to review and confirm the above contract/security decisions before corresponding behavior changes are made.

## PR #32 focused review follow-up — 2026-12-05

Scope: CTMS-22 / UC-A01, BR-A01-01–04. This follow-up changes only A01 service/tests, a P04 characterization test, and this handoff. No API response shape, migration, dependency, or shared security configuration changed.

- `vehicleCode` was previously validated but passed through unchanged by both POST and PATCH. The service now strips leading and trailing whitespace before writing. Case and punctuation stay unchanged. Blank input remains `400 INVALID_REQUEST` with a `vehicleCode` field error. The service also compares normalized codes against legacy stored rows; PostgreSQL `vehicle_code_uk` remains the race guard for normalized A01 writes. The existing duplicate handler retains `400 INVALID_REQUEST`; normalized POST/PATCH collisions are asserted at HTTP level and a legacy collision at service level.
- The A01 request reader already enables duplicate JSON-key and trailing-token rejection. The controller also validates JSON Content-Type and checks UUID text against its canonical rendering. New HTTP tests cover duplicate keys, truncated JSON, trailing tokens, unsupported Content-Type, malformed and noncanonical UUIDs, and blank normalized codes.
- All six successful Admin Vehicle endpoint responses have been verified to include `Cache-Control: no-store` through the passing `AdminVehicleControllerIT` integration tests, with Spring Security filters enabled. `SecurityConfiguration` does not disable default security response headers, so no redundant controller or shared-security header change was made. See the Verification Update below.
- P04 characterization: `PostgresTripSearchRepository` loads an inactive Vehicle as a candidate, and `TripSearchPolicy` rejects its `vehicleActive=false` state. `TripSearchService` converts that one candidate failure to a request-wide `503 TRIP_DATA_UNAVAILABLE`, even when another matching Trip is eligible. The new PostgreSQL test uses two distinct Vehicles to characterize this and checks that an unrelated date still finds the eligible Trip. A minimal proposed change, subject to P04 contract confirmation, is to exclude rows whose joined Vehicle is explicitly inactive in the search query while retaining null/missing Vehicle rows for the existing incomplete-data error path. No public P04 behavior was changed here.
- Vehicle type display: A01 summary/detail DTOs expose `templateCode` but not `vehicle_type`. A01 writes one of the three approved Vietnamese names into `vehicle.vehicle_type`; the existing demo fixture persists `Demo coach` with legacy `SEATED_6_1_DECK`. Deriving a display name solely from the four current template codes would mislabel or omit legacy Vehicles. A future field should use the persisted value with an explicit legacy/unknown presentation rule agreed with the maintainer. No response field was added.

Verification attempted from this worktree: focused Docker Maven `verify` and full Docker Maven `verify` could not start because the Docker engine pipe was absent. Local `mvnw.cmd` also could not start Maven (`Cannot index into a null array`), and the host has Java 25 rather than the required Java 21. **No new unit or integration tests ran; current follow-up counts are 0 executed, not 659.** `docker compose -f compose.test.yaml down` was attempted without `-v` but also could not connect to Docker. `git --no-pager diff --check` reported no whitespace errors (only line-ending conversion warnings). The earlier 659/659 result above applies to the previous code state only.

At the time of this 2026-12-05 follow-up, remaining maintainer decisions included shared CSRF error mapping; duplicate `vehicleCode` status/code; P04 inactive Vehicle search policy; vehicle type response field and legacy display rule; P08/P09/S04 behavior; V5/V6 integration order. The later maintainer review approved the P04 and existing-Booking/P09 decisions recorded above; this dated follow-up did not implement them.

### Verification Update — 2026-12-05

Docker Engine was restored and verification was successfully completed after the earlier environment failure.

- Focused Maven verify: 38 tests passed, zero failures, errors or skips.
- Full Docker Maven `verify`: BUILD SUCCESS.
- Failsafe integration tests: 343 passed, zero failures, errors or skips.
- Successful-response `Cache-Control: no-store` assertions executed successfully through AdminVehicleControllerIT.
- P04 inactive Vehicle characterization executed successfully through PostgreSQL integration tests.
- `git diff --check` and `git diff --cached --check` passed.

The earlier statement that zero tests were executed describes the initial failed attempt only and is superseded by this verification update. The reported 343 tests are the Failsafe count, not a combined Surefire and Failsafe total.

No production P04 behavior, shared security configuration, migration or public response contract was changed.
