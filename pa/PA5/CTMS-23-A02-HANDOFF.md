# CTMS-23 — UC-A02 Manage Routes and Stops

## Scope and integration

This branch implements separate Stop and Route maintenance operations for Administrator. Backend code lives in the Trip module; the frontend management page is at `#admin-routes` in the shared Administrator shell. Route input selects existing Stop IDs. No P04/P05/P07 response, fare calculation, Trip status, or public path was changed. The existing public `/api/v1/stops` active/served filtering remains as it was; historical Trip reads retain their existing behavior.

`pa/PA5/JIRA_HANDOFF.md` was requested but is absent from this checkout. `pa/PA5/C1_DECISIONS.md` was untracked in the historical pre-integration checkout; it is now tracked in the integrated main changes. The branch started at `f0252e6` on `CTMS-23-route-stop-management`.

## API contract

All endpoints require `ROLE_ADMINISTRATOR`. The existing session cookie is used; POST, PUT and DELETE require the `X-CSRF-TOKEN` header from `GET /api/session/csrf`. Main now supplies P01/P02/P03 authentication, session restoration, CSRF and role mapping. The A02 page uses the shared navigation and `RouteGuard` for `ADMINISTRATOR`; its requests use the shared `apiRequest` client.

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
| BR-A02-03 | Used Route/Stop deletion is rejected; Route deletion also checks Schedule and database FKs. Both types support explicit `active` change while keeping references. **Current interpretation:** a Stop becomes permanently `ever_used` when inserted into any RouteStop, even if that Route never gets a Trip. The maintainer approved this interpretation in PR #34 review 6314876789. |
| BR-A02-04 | The existing Trip/Booking segment code reads `route_stop.stop_order`; this change does not alter that calculation. |

HTTP enters `AdminRouteStopController`, which calls `RouteStopManagementService`. Each write has a Spring transaction over the same PostgreSQL datasource. A failed Stop reference or constraint rolls back the Route and its entire ordered sequence. List/detail read the current catalogue and include retirement/history flags.

## Migration and concurrency

Approved `V7__route_stop_management.sql` adds `route.ever_assigned` and `stop.ever_used`, backfills from surviving `trip` and `route_stop` references, and creates row triggers. It cannot reconstruct references deleted before this migration; none are invented. V5 is owned by P02 PR #31, V6 by A01 PR #32, and V7 allocation is approved by the maintainer. No V1–V4 migration was edited.

The Trip and Schedule assignment triggers use the same order: lock the target Route row `FOR UPDATE`, then lock **all** Route Stops by ascending `stop_id` with `FOR UPDATE OF s`. A separate read rechecks `is_active` after those locks are held; both triggers reject an inactive Route, inactive Stop, or noncontiguous/fewer than two Stops. Trip INSERT and route reassignment then mark the target Route `ever_assigned`; Schedule creation alone does not. Route membership edits lock that same Route row and reject changes after Trip assignment. Direct mutation of `route_stop.route_id` is rejected because the API replaces membership through separate insert/delete operations; this also removes the OLD→NEW Route lock inversion. Stop membership insertion locks the Stop row and sets `ever_used`; Stop location edits and deletion reject durable use. Direct SQL cannot reset history flags. Existing Trip/Booking references are left intact.

**Race review findings and fixes:** Previously both assignment triggers read Stop activation without row locks, so a Stop retirement transaction could remain open while a new Trip or Schedule committed using the old active value. Real PostgreSQL barrier tests failed in that state and passed after the ordered Stop locks and postlock check. A RouteStop update that moved `route_id` previously acquired OLD then NEW Route locks; opposite moves could deadlock. V7 now rejects that unused operation before either Route lock. The existing RouteStop update versus Trip assignment guard was confirmed by a concurrent test and retained.

The frontend page supports separate Stop creation, Route creation, reordering before use, status toggles, and confirmed deletion. It uses the shared same-origin session and CSRF client, including the established API error messages and session lifecycle handling.

## Integration decisions and limits

- Review 6314876789 approved BR-A02-03 and migration V7. A Stop is permanently `ever_used` once inserted into any RouteStop. Its name and address stay immutable; its active flag can change. V7 remains unchanged.
- Main `6c2680d9f41d60c67ea9bfac8a422cf5b5a9a935` was integrated from original A02 `2d6e0ef64bcd681ad47ea4cb3265fdac76b97e59` without history rewriting. During independent review, the merge was left uncommitted. No A03, Trip Operations #48 or P08 #50 branch was merged.
- SecurityConfiguration retains P01 anonymous registration, P02 public login, P03 logout and CSRF while requiring `ROLE_ADMINISTRATOR` on every A02 admin Route/Stop path. Public Stop and Trip matchers remain GET only.
- The shared Administrator shell owns navigation. A02 is at `#admin-routes` under `RouteGuard`. The existing `admin-dashboard` slot, Passenger and Staff routes remain in place. A02 calls the shared session/CSRF API client.
- Snapshot cleanup retains main's unrelated-row abort check and is restricted to an `a02_*` dedicated test schema in the isolated `team11_test` database. The snapshot test keeps its unrelated Stop assertion. V6 and V7 constraints remain enabled.
- A03 and other PA5 feature integration remains separate. No default Administrator account is provisioned by migration; real-session QA requires an isolated seeded account.

## Test isolation and regression review

`PublicStopsSecurityIT` deletes only its own RouteStop and Route fixture. It verifies that the Stop remains with monotonic `ever_used=true`; the class then drops only its dedicated `a02_public_stops_it` schema. The seven snapshot/concurrency fixture classes each have a dedicated Flyway/Hikari schema, marked dirty after the class and dropped in `@AfterAll`. The snapshot cleanup checks `team11_test`, the `a02_*` schema prefix and the known fixture IDs before truncating its owned schema. The two concurrency suites use a separate cleanup script guarded to their exact dedicated schemas, because their race cases create additional Route/Stop rows. Both scripts list the FK graph without `CASCADE`. Production triggers and foreign keys stay enabled. The tests can run individually or in the full suite without clearing shared `public` tables.

V7 PostgreSQL constraints now reject previously injectable missing or malformed RouteStop configurations. The affected repository/TripQueryPort integration cases therefore assert database rejection; defensive handling is covered by `TripDetailsPolicyTest` for partial details and `TripSearchPolicyTest` for gaps and mismatches. Domain coverage is not fully equivalent to the former repository/TripQueryPort integration coverage, especially exception-code mapping. Production query implementations remain unchanged, and no constraint or trigger was weakened. Admin tests exercise authenticated Administrator reads and CSRF writes, Passenger/Staff denial, anonymous denial, and the public Stops/Trips boundary. Separate P04/P05/P07 security integration tests remain active. Frontend navigation uses `#admin-routes` under the shared Administrator RouteGuard; similarly named paths stay in the public journey.

## Pre-integration verification

On 05/12/2026, a focused PostgreSQL run exercised **55 domain tests** and **99 integration tests**; one newly added assertion used an incomplete public search URL and expected `200` instead of its actual validation `400`. After correcting that assertion, the focused rerun passed **55 domain tests** and **3 admin integration tests**. The full fresh-database `docker compose -f compose.test.yaml run --rm backend-test` then passed Maven **clean verify** against PostgreSQL 16: Surefire **303 tests**, Failsafe **308 tests**, **0 failures/errors/skips**. The full run includes the owned-schema snapshot/security tests, RouteStop concurrent cases, history/FK tests, and historical inactive Trip regression.

`npm.cmd ci --offline` succeeded from the lockfile cache. `npm.cmd run lint`, `npm.cmd run typecheck`, `npm.cmd test` (**67 passed**) and `npm.cmd run build` all exited successfully. Host Node was **24.13.0**, below `.nvmrc` **24.19.0**; repeat these FE checks on the pinned version in CI. Manual QA had not been run at that date; see current integrated evidence below.

## Current integration verification and QA evidence

The integrated baseline is original A02 `2d6e0ef64bcd681ad47ea4cb3265fdac76b97e59` plus main `6c2680d9f41d60c67ea9bfac8a422cf5b5a9a935`, with the merge left uncommitted during independent review. The first backend run found three `TripSearchPolicyTest` fixture constructor mismatches, resolved by supplying the new StopFact field. A later full run executed 375 Surefire tests with zero failures/errors/skips and 404 Failsafe tests with 20 fixture compatibility errors. Those fixtures were corrected; the passing final results are recorded below.

The initial integrated frontend verification passed 101 tests with lint, typecheck and build on Node 24.13.0. After the final regression test was added, the authoritative final verification passed 102 tests with lint, typecheck and build. `.nvmrc` requires 24.19.0; exact pinned-Node verification and remote CI remain outstanding.

The new `AdminRouteStopSessionIT` exercises the real HTTP login endpoint and restored Administrator session against a dedicated PostgreSQL schema, then checks Stop and Route creation, ordered membership, historical Stop rename/delete rejection, Stop retirement, missing/invalid CSRF rejection, Passenger denial, public Stop access, and logout invalidation. It is distinct from the existing mock-user security tests and passed in the final Maven run.

Real HTTP QA was also executed against a separately built `ctms23-a02-review-ui` Compose project on loopback port 18088, with its own PostgreSQL volume and two disposable accounts provisioned only in that database. Observed: anonymous admin GET 401; Administrator login 200 with `ADMINISTRATOR`; session restore and admin GET 200; missing/invalid CSRF 403; two Stop creates and Route create 201 with orders 0,1; `everUsed=true` on a Stop in RouteStop; used Stop rename 409, active retirement 200, deletion 409; Passenger login 200 and admin GET 403; public Stops GET 200; logout 204 and former Administrator session admin GET 401. This was direct HTTP QA, not browser interaction. The isolated runtime containers, network and database volume were shut down and removed after verification.

Browser UI QA has not been executed because the available browser automation host returned `The browser access host is unavailable`. To reproduce it, start an isolated local Compose project with an isolated database and a unique web port; seed an ACTIVE Administrator account only in that database using a BCrypt hash, then log in through the UI. Use the shared navigation button to open `#admin-routes`; create two Stops and a Route, verify order and retirement, and confirm a Passenger session sees the 403 guard. Logout should return the page to the login guard. Do not use a shared or production database. Record screenshots and statuses for the reviewer.

For an isolated browser rerun from this worktree, use PowerShell:

```powershell
$env:WEB_PORT = '18088'
docker compose -p ctms23-a02-review-ui -f compose.yaml up --build -d --wait
```

In that project's **own** database, provision two disposable `identity_account` rows using PostgreSQL `pgcrypto` and `crypt('<temporary test password>', gen_salt('bf', 10))`: one ACTIVE `ADMINISTRATOR`, one ACTIVE `PASSENGER`, each with a unique `example.invalid` email and UUID. The production migrations intentionally create no accounts. For example, pipe the following SQL into `docker compose -p ctms23-a02-review-ui -f compose.yaml exec -T db psql -v ON_ERROR_STOP=1 -U team11_local -d team11_coach`, replacing the temporary password before use:

```sql
CREATE EXTENSION IF NOT EXISTS pgcrypto;
INSERT INTO identity_account(account_id,email,password_hash,full_name,phone,role,status)
VALUES (gen_random_uuid(),'a02.browser.admin@example.invalid',
        crypt('<temporary test password>',gen_salt('bf',10)),
        'A02 Browser Admin','0000000000','ADMINISTRATOR','ACTIVE');
INSERT INTO identity_account(account_id,email,password_hash,full_name,phone,role,status)
VALUES (gen_random_uuid(),'a02.browser.passenger@example.invalid',
        crypt('<temporary test password>',gen_salt('bf',10)),
        'A02 Browser Passenger','0000000001','PASSENGER','ACTIVE');
```

Open `http://localhost:18088`, log in as the temporary Administrator, select **Tuyến và trạm**, create two Stops and one Route, verify zero-based order, then verify a used Stop cannot be renamed or deleted but can be retired. Log out, log in as the temporary Passenger, and navigate to `#admin-routes`; expect the 403 guard and no Administrator API request. Use a private browser profile and do not save the password. Finally run:

```powershell
docker compose -p ctms23-a02-review-ui -f compose.yaml down --volumes
```

The direct HTTP evidence above used this exact isolated project and was completed; only browser interaction was blocked.


### Final integrated run

The final `docker compose -p ctms23-a02-review -f compose.test.yaml run --rm backend-test` completed Maven clean verify on Java 21.0.12.1 and PostgreSQL 16.16 with Surefire 375 tests and Failsafe 404 tests, all with 0 failures, 0 errors and 0 skipped. Flyway applied V1-V7 on the clean test database and dedicated schemas; A02 history, concurrency and the real HTTP session test passed. The final frontend run on Node 24.13.0 passed lint, typecheck, 102 Vitest tests in 15 files, and production build. `.nvmrc` requires 24.19.0. Both isolated Compose projects were shut down; their own volumes were removed. Remote CI has not run; it awaits an authorized commit and push.

## Reproducible manual QA cases

Use a fresh PostgreSQL 16 demo database with V1–V7 and an Administrator session once P02 is available. Record the build/commit used. These are unexecuted cases.

### QA-A02-01 — Ordered creation and invalid input

**Data:** Stops `QA-A`, `1 Test Street` and `QA-B`, `2 Test Street`; Route code `QA-A02-01`, name `QA A to B`.

**Steps:** Create both Stops through `#admin-routes`. Create a Route with A then B. Read its detail. Try one Stop, repeated A/A, and the same code again.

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
