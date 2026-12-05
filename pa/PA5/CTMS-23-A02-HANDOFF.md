# CTMS-23 — UC-A02 Manage Routes and Stops

## Scope and integration

This branch implements separate Stop and Route maintenance operations for Administrator. Backend code lives in the Trip module; the frontend management page is at `/admin/routes`. Route input selects existing Stop IDs. No P04/P05/P07 response, fare calculation, Trip status, or public path was changed. The existing public `/api/v1/stops` active/served filtering remains as it was; historical Trip reads retain their existing behavior.

`pa/PA5/JIRA_HANDOFF.md` was requested but is absent from this checkout. `pa/PA5/C1_DECISIONS.md` was read and remains untracked and unchanged. The branch started at `f0252e6` on `CTMS-23-route-stop-management`.

## API contract

All endpoints require `ROLE_ADMINISTRATOR`. The existing session cookie is used; POST, PUT and DELETE require the `X-CSRF-TOKEN` header from `GET /api/session/csrf`. The current checkout has no P02 login/session implementation, so an Administrator session cannot yet be obtained through this app. P02 must connect its role mapping and Admin navigation to this page.

| Method and path | Request | Success |
|---|---|---|
| `GET /api/v1/admin/stops` | None | `200` Stop array, including inactive records |
| `GET /api/v1/admin/stops/{id}` | UUID | `200` Stop |
| `POST /api/v1/admin/stops` | `name`, `address`, optional `active` (default `true`) | `201` Stop and `Location` |
| `PUT /api/v1/admin/stops/{id}` | Full Stop input | `200` Stop |
| `DELETE /api/v1/admin/stops/{id}` | UUID | `204` |
| `GET /api/v1/admin/routes` | None | `200` Route array, including inactive records |
| `GET /api/v1/admin/routes/{id}` | UUID | `200` Route with ordered Stops |
| `POST /api/v1/admin/routes` | `code`, `name`, ordered `stopIds`, optional `active` | `201` Route and `Location` |
| `PUT /api/v1/admin/routes/{id}` | Full Route input | `200` Route |
| `DELETE /api/v1/admin/routes/{id}` | UUID | `204` |

Example sequence:

```json
POST /api/v1/admin/stops
{"name":"Bến xe Miền Đông","address":"292 Đinh Bộ Lĩnh, TP.HCM","active":true}
```

```json
POST /api/v1/admin/routes
{"code":"HCM-DL-01","name":"TP.HCM – Đà Lạt","stopIds":["<existing-stop-a-uuid>","<existing-stop-b-uuid>"],"active":true}
```

The Route response has `id`, `code`, `name`, `active`, `everAssigned`, and `stops` entries `{id,name,order}`. A Stop response has `id`, `name`, `address`, `active`, and `everUsed`. `order` is contiguous and starts at zero. UUIDs in the examples are placeholders; create two Stops first and use the returned IDs. Each operation uses `Cache-Control: no-store`.

Errors use `{"code":"...","message":"...","fieldErrors":[]}`. Field validation errors include a `{field,message}` entry. The proposed mappings are: `400 INVALID_REQUEST` for malformed JSON/UUID; `422 INVALID_NAME`, `INVALID_ADDRESS`, `INVALID_CODE` or `INVALID_STOPIDS`; `404 STOP_NOT_FOUND`/`ROUTE_NOT_FOUND`; `409 ROUTE_CODE_CONFLICT`, `ROUTE_ALREADY_ASSIGNED`, `ROUTE_HAS_DEPENDENCIES`, `STOP_ALREADY_USED`, `STOP_HAS_DEPENDENCIES`, `STOP_INACTIVE` or `RECORD_HAS_DEPENDENCIES`. Security uses the existing `401 UNAUTHENTICATED` and `403 ACCESS_DENIED` envelope. The generic dependency code covers remaining PostgreSQL FK/constraint races.

## Business rules and data path

| Rule | Implementation |
|---|---|
| BR-A02-01 | Input validation, Route code unique constraint, existing distinct Stops, and insertion with zero-based order. Stop name and address are nonblank in API and V3 constraints. |
| BR-A02-02 | `route.ever_assigned` is monotonic. Used Route code and membership/order cannot change, even after Trip rows are removed. New routing requires a new Route ID. |
| BR-A02-03 | Used Route/Stop deletion is rejected; Route deletion also checks Schedule and database FKs. Both types support explicit `active` change while keeping references. **Current interpretation:** a Stop becomes permanently `ever_used` when inserted into any RouteStop, even if that Route never gets a Trip. Maintainer confirmation of this interpretation remains outstanding. |
| BR-A02-04 | The existing Trip/Booking segment code reads `route_stop.stop_order`; this change does not alter that calculation. |

HTTP enters `AdminRouteStopController`, which calls `RouteStopManagementService`. Each write has a Spring transaction over the same PostgreSQL datasource. A failed Stop reference or constraint rolls back the Route and its entire ordered sequence. List/detail read the current catalogue and include retirement/history flags.

## Migration and concurrency

Provisional `V7__route_stop_management.sql` adds `route.ever_assigned` and `stop.ever_used`, backfills from surviving `trip` and `route_stop` references, and creates row triggers. It cannot reconstruct references deleted before this migration; none are invented. V5 is owned by P02 PR #31, V6 by A01 PR #32, and V7 allocation/merge order still needs maintainer coordination. No V1–V4 migration was edited.

The Trip and Schedule assignment triggers use the same order: lock the target Route row `FOR UPDATE`, then lock **all** Route Stops by ascending `stop_id` with `FOR UPDATE OF s`. A separate read rechecks `is_active` after those locks are held; both triggers reject an inactive Route, inactive Stop, or noncontiguous/fewer than two Stops. Trip INSERT and route reassignment then mark the target Route `ever_assigned`; Schedule creation alone does not. Route membership edits lock that same Route row and reject changes after Trip assignment. Direct mutation of `route_stop.route_id` is rejected because the API replaces membership through separate insert/delete operations; this also removes the OLD→NEW Route lock inversion. Stop membership insertion locks the Stop row and sets `ever_used`; Stop location edits and deletion reject durable use. Direct SQL cannot reset history flags. Existing Trip/Booking references are left intact.

**Race review findings and fixes:** Previously both assignment triggers read Stop activation without row locks, so a Stop retirement transaction could remain open while a new Trip or Schedule committed using the old active value. Real PostgreSQL barrier tests failed in that state and passed after the ordered Stop locks and postlock check. A RouteStop update that moved `route_id` previously acquired OLD then NEW Route locks; opposite moves could deadlock. V7 now rejects that unused operation before either Route lock. The existing RouteStop update versus Trip assignment guard was confirmed by a concurrent test and retained.

The frontend page supports separate Stop creation, Route creation, reordering before use, status toggles, and confirmed deletion. It uses same-origin cookie requests and obtains a fresh CSRF token for each write. It displays backend 401/403 without fabricating an Admin login.

## Pending decisions and limits

- **Stop correction/relocation policy for maintainer confirmation:** Keep name and address immutable once a Stop has ever joined a Route. For a physical relocation, create a new Stop ID and use it on a new Route; retire the old Stop. For a verified spelling-only correction, a future audited operation could capture actor, reason, old/new text and the historical display policy. This branch does not silently rewrite a used boarding location.
- P02 must provide real Administrator authentication/session, role authority, role-specific timeout and navigation. Current tests use Spring Security test principals; no real Admin sign-in or manual end-to-end UI QA was performed.
- A03 must use the published Route/Stop eligibility rules when creating Schedules/Trips. V7 also guards direct database assignments. A03 should review how a retired Stop affects Schedule generation and should avoid writing Trip rows before validating the complete ordered sequence.
- The admin API format and V7 number need maintainer review before merging with P02/A01. No shared OpenAPI contract was changed on this branch.
- **Migration coordination:** V5 belongs to P02 PR #31 and V6 to A01 PR #32. V7 is provisional; agree on migration number and merge order before sharing or applying it. If another migration claims V7, create a new additive migration number on the integrated branch; do not edit V1–V4 or an already applied migration.
- PA4 tests that intentionally mutated a used Route assert the V7 production guard. Equivalent policy tests retain the former fail-closed coverage for RouteStop order gaps/mismatches and partial details with missing RouteStop configuration. Snapshot/security tests still cover the public P04/P05/P07 paths. Historically used Stop name and address are each asserted immutable.

## Test isolation and regression review

`PublicStopsSecurityIT` deletes only its own RouteStop and Route fixture. It verifies that the Stop remains with monotonic `ever_used=true`; the class then drops only its dedicated `a02_public_stops_it` schema. The seven committed snapshot/concurrency fixture classes each have a dedicated Flyway/Hikari schema, marked dirty after the class and dropped in `@AfterAll`. Their cleanup script explicitly truncates only the fixture's V3/V4 tables within that owned schema, without `CASCADE`. Production triggers and foreign keys stay enabled. The tests can run individually or in the full suite without clearing shared `public` tables.

V7 rejects the corrupt RouteStop edits that older P07 integration tests used to inject, so those tests keep their database-integrity assertions. `TripSearchPolicyTest` now checks fail-closed behavior for gaps and mismatches; `TripDetailsPolicyTest` checks partial details for missing RouteStop configuration. Admin tests exercise authenticated Administrator reads and CSRF writes, Passenger/Staff denial, anonymous denial, and the public Stops/Trips boundary. Separate P04/P05/P07 security integration tests remain active. Frontend matching uses exact `/admin` or `/admin/` prefix, preserving JourneyApp on similarly named paths.

## Verification

On 05/12/2026, a focused PostgreSQL run exercised **55 domain tests** and **99 integration tests**; one newly added assertion used an incomplete public search URL and expected `200` instead of its actual validation `400`. After correcting that assertion, the focused rerun passed **55 domain tests** and **3 admin integration tests**. The full fresh-database `docker compose -f compose.test.yaml run --rm backend-test` then passed Maven **clean verify** against PostgreSQL 16: Surefire **303 tests**, Failsafe **308 tests**, **0 failures/errors/skips**. The full run includes the owned-schema snapshot/security tests, RouteStop concurrent cases, history/FK tests, and historical inactive Trip regression.

`npm.cmd ci --offline` succeeded from the lockfile cache. `npm.cmd run lint`, `npm.cmd run typecheck`, `npm.cmd test` (**67 passed**) and `npm.cmd run build` all exited successfully. Host Node was **24.13.0**, below `.nvmrc` **24.19.0**; repeat these FE checks on the pinned version in CI. Manual QA was not run.

## Reproducible manual QA cases

Use a fresh PostgreSQL 16 demo database with V1–V7 and an Administrator session once P02 is available. Record the build/commit used. These are unexecuted cases.

### QA-A02-01 — Ordered creation and invalid input

**Data:** Stops `QA-A`, `1 Test Street` and `QA-B`, `2 Test Street`; Route code `QA-A02-01`, name `QA A to B`.

**Steps:** Create both Stops through `/admin/routes`. Create a Route with A then B. Read its detail. Try one Stop, repeated A/A, and the same code again.

**Expected:** Valid creation returns 201 with order 0,1. Invalid lists return 422 without a new Route. Duplicate code returns 409. Public Trip/Stop read behavior remains unchanged.

**Actual Result:** _Not run_
**Status:** _Not run_
**Tester:** _TBD_
**Tested Date:** _TBD_

### QA-A02-02 — Usage history and retirement

**Data:** Route `QA-A02-02` with two Stops, a Schedule and a Trip referencing that Route through the future A03 flow.

**Steps:** Assign the Trip, attempt Route reorder/delete and Stop address update/delete; retire Route and Stop; read the existing Trip; try assigning another Trip. Remove the original Trip only in a disposable QA database and retry Route deletion.

**Expected:** Structural/location edits and deletion return 409 both before and after removing the Trip. Retirement succeeds and historical reads remain available. New assignment is rejected.

**Actual Result:** _Not run_
**Status:** _Not run_
**Tester:** _TBD_
**Tested Date:** _TBD_

### QA-A02-03 — Unused edit and dependency deletion

**Data:** Stops `QA-C` and `QA-D`, Route `QA-A02-03`; optional Schedule pointing at it without a Trip.

**Steps:** Reorder an unassigned Route, read its order, add a Schedule, attempt deletion, remove the Schedule, delete the Route, then attempt to delete its former Stops.

**Expected:** Reorder persists contiguous 0,1 order. Schedule blocks Route deletion with 409. Once unreferenced and never assigned, Route deletion returns 204. Stops retain `everUsed=true` and cannot be deleted.

**Actual Result:** _Not run_
**Status:** _Not run_
**Tester:** _TBD_
**Tested Date:** _TBD_
