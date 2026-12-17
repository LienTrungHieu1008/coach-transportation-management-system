# CTMS-24 / A03 implementation handoff

16 December 2026. Final PR workspace: `D:\06_SE\Projects\ctms24-a03-clean`, branch `feat/ctms24-a03-final`, based on `origin/main` at `1b72532` (A01, A02, Trip Operations, P06, P08, AI, Security already merged) with cherry-pick `2594a53` (from `c3f9168`) plus D05/D06 and independent review fixes. This document records implementation choices and handoff boundaries, not formal UC or maintainer approval.

## Sources and scope

- Jira CTMS-24 assigns A03 to Phương and calls for Schedule and Trip create/update, eligible Route/Vehicle assignment, search visibility and conflict handling. Its only comment requests decisions from Hiếu; no answer was found.
- `docs/requirements/Team 11 - rup_ucspec-v2_final.extracted.md`, A03 pages 40–42 and TC47–TC50, specifies preview and confirmation, a maximum 30-day window, complete ordered Stop times, consecutive nonnegative fares, nonretroactive Schedule edits, and unused Trip deletion.
- `pa/PA5/C1_DECISIONS.md`, `docs/contracts/architecture.md`, `docs/contracts/data-and-api.md`, `docs/contracts/trip-operations-contract-proposal.md` and `docs/contracts/trip-operations-integration.md` provide the module and locking contracts. `docs/frontend-handoff-pa5.md` assigns the A01–A04 admin area to Phương/admin owners.
- Upstream prerequisites (A01, A02, Trip Operations, P06, P08, AI, Security) are merged on `origin/main` (`1b72532`). Allocation plan: `V7` A02, `V8` P08, `V9` P09, `V10` P10, `V11` S04, and `V12` CTMS-24/A03.

## Provisional implementation decisions accepted by Phương — pending Hiếu review.

These choices were authorized for implementation by Phương. They are not formal maintainer approval.

| Topic | Implemented choice | Review point |
| --- | --- | --- |
| Duplicate identity | Unique `(schedule_id, departure_date)` in SQL and application checks; any duplicate rejects the whole confirmation. | Cancelled history still occupies the identity. |
| Calendar | Inclusive start/end, at most 30 calendar dates; operating day and departure date in `Asia/Ho_Chi_Minh`; timestamps stored as `timestamptz`. | Confirm with Hiếu. |
| Vehicle interval | Half-open `[departure, arrival)`; adjacent trips allowed; zero turnaround; Cancelled trips excluded. | Other statuses continue to reserve time. |
| Retirement | `retired` prevents generation and preserves Trips; no destructive Schedule deletion. | Confirm whether retirement can be reversed; current API is one-way. |
| Schedule Route | **D05 (approved):** Route change is permitted on an active Schedule even after Trips have been generated. Existing Trips keep their original Route, Stops, timestamps, fares, and identity; subsequent generations use the updated Route. | `SCHEDULE_ROUTE_USED` guard removed; `V12` keeps `trip_schedule_fk` + `trip_schedule_departure_uk`. |
| Trip code | **D06 (approved):** Immutable `TRP-` plus zero-padded minimum 6-digit sequence (`TRP-000123`), never truncating above `999999` (`lpad(..., GREATEST(6, length(...)), '0')` via `a03_format_trip_code`). | Unique (`trip_code_uk`) and preserved on Trip edit; confirm display/format with S01 owner if needed. |
| Preview/confirm | Preview does not write or mint a token. Confirm rechecks database state under locks and writes atomically. | A replay returns conflict rather than silently skipping or duplicating. |
| Stale discovery | Full transaction rolls back with `STALE_DISCOVERY` conflict; caller may retry; no automatic retry. | Confirm retry policy. |
| Migration | New provisional V12, without changing earlier migrations. | Hiếu must confirm allocation and integration with V8–V11 when those arrive. |
| Batch | One Schedule per request, matching the UC flow. | The UC does not require multiple Schedules in one confirmation. Any future multi-Schedule batch needs a separate contract. |
| Route/Stop locks | Lock A02 Route and Stop rows in ascending UUID order before Schedule → Vehicle → Trip. | A02's trigger may reacquire Route/Stop on writes. This order coordinates with A02 writers; Hiếu and A02 owner must review global ordering. |

## Implemented A03 workflow

The backend exposes Administrator-only `/api/v1/admin` endpoints. State-changing calls retain Spring Security CSRF protection and the existing error envelope.

| Method and path | Result |
| --- | --- |
| `GET /schedules`, `GET /schedules/{id}` | List and details. |
| `POST /schedules`, `PUT /schedules/{id}` | Create/update operating dates, days, Route and first departure time. Generated Trips are not rewritten. |
| `PATCH /schedules/{id}/retire` | Retire without deleting Trips. |
| `POST /trip-generations/preview` | Validate proposed Schedule, Vehicle, Stops, fares, dates and conflicts without writes. |
| `POST /trip-generations` | Revalidate and atomically persist Trip, ordered TripStop and consecutive LegFare rows. |
| `GET /trips`, `GET /trips/{id}` | List and details. |
| `PUT /trips/{id}` | Edit eligible Trip with history and allocation guard. |
| `DELETE /trips/{id}` | Delete an unused/unreferenced Trip after guard validation. |

The frontend mounts `AdminScheduleTripPage` in the existing admin route. It provides Schedule create/edit/retire, Trip generation preview/confirm, Trip list/details/edit/delete, and a link to the A02 Route/Stop admin page. It uses the shared authenticated API client and CSRF handling.

Validation covers operating range and weekdays, target Route eligibility (active/complete on create/update/generate, allowing moves off inactive/incomplete Routes), Vehicle eligibility (active + complete layout for new assignments or Vehicle switches; keeping an existing inactive Vehicle on same-Vehicle Trip edit requires layout completeness, Booking/Hold guards, and overlap checks without reactivating the Vehicle or reopening sales), ordered Stop times, full consecutive fares including zero, duplicate identities, intra-request and existing Vehicle overlaps. The edit path excludes its own Trip from overlap detection and disables edit/delete on the frontend for non-`Scheduled` Trips while retaining backend guards. Existing TripStop IDs are retained on same-Route edits so Booking references and snapshots survive. Route/Vehicle changes are blocked when Booking history exists; effective allocations block hour/price changes. Contradictory `BookingTripGuardPort` payloads fail closed with 503 `BOOKING_GUARD_UNAVAILABLE`. Database foreign keys prevent deletion of referenced Trips. S04 cancellation and Schedule `DELETE` (pending Hiếu's retire/delete decision) are outside this implementation.

## Transactions, ownership and production dependency

Coordinated writes use caller-owned `REQUIRED`, `READ_COMMITTED` transactions. A03 discovers candidates, locks all affected A02 Routes, then Stops, then Schedule, Vehicles and Trips. Multiple IDs in a tier use canonical UUID string order, matching Trip Operations; Java's signed UUID natural order is deliberately avoided. It rechecks authoritative facts after waits and captures a fresh server `asOf` before invoking the Trip Operations `BookingTripGuardPort` MANDATORY participant. V6/V7 triggers may reacquire already held rows. A02's RouteStop writer locks its Route before Stops but takes Stop IDs in request order; Route-level serialization covers edits to an existing Route. A02 Stop activation takes only its Stop lock. A global Route/Stop tier has not been approved by all owners, so no claim of global deadlock freedom is made.

Booking's production `BookingTripGuardPort` adapter is absent. A03 has no false/zero production stub and does not read Booking-owned tables. Operations that need Booking facts (Trip edit/delete) return 503 `BOOKING_GUARD_UNAVAILABLE` in production until Huy provides the real adapter. Tests use an explicitly test-scoped guard double. Generation and Schedule operations do not require Booking guard facts. Trip Operations PR #48 still needs owner review and merge.

## Migration and compatibility

`V12__a03_schedule_trip_management.sql` adds nullable Schedule operating dates for legacy rows, a retirement flag, a Trip code sequence/helper function `a03_format_trip_code`/default/backfill (`TRP-` + minimum 6 digits, e.g. `TRP-000123`, without truncating > `999999`)/unique constraint, and unique `(schedule_id, departure_date)`. It replaces the composite `(schedule_id, route_id)` FK with a simple Schedule FK while keeping Trip's own Route FK. Legacy Schedules with unknown operating dates remain readable but cannot generate until updated. Existing Trip IDs, Route IDs, Stop rows and Booking references are preserved. Preexisting duplicate schedule/date rows cause V12 to fail, requiring owner-led data repair before deployment. Application-level Vehicle row serialization enforces overlap for A03 writers; there is no database exclusion constraint for arbitrary direct SQL writers.

**Migration order & Flyway checksum note:** `origin/main` currently has `V1`–`V8` (`V7` A02, `V8` P08). `V9` (P09), `V10` (P10), and `V11` (S04) remain reserved for unmerged PRs, and `V12` is retained for CTMS-24/A03. Because `V12` had not yet been merged to `main` or applied to shared environments, updating `V12` directly for D06 is safe on this branch; if `V12` had already been applied to a shared database, modifying `V12` in place would cause a Flyway checksum mismatch and would require a new migration instead. Clean initialization and upgrade from populated V4–V7 baseline are covered by `A03MigrationIT` (including > `999999` sequence overflow). Compatibility through the eventual `V9`–`V11` chain remains to be verified once those migrations land.

## Local prerequisite integration

Only the isolated integration branch contains local prerequisite commits: `7e899bd` (Trip Operations `c207957`), `bc74488` (Trip Operations `b96c071`), `cd57e57` (A02 `2d6e0ef`), `67c95d0` (test constructor compatibility), `a1de4aa` (frontend auth test compatibility), `ccee8d9` (A02 snapshot cleanup fixture isolation). They are not A03 commits and were not pushed. A03 source, tests, migration and frontend files remain uncommitted and separable. No official contributor branch was changed.

## Verification and acceptance limits

- Focused Docker Compose PostgreSQL run: 7 `TripConfigurationPolicyTest` unit tests and 15 A03 integration tests passed, with zero failures/errors/skips. Two additional A03 integration tests were then added and passed in the full run. They cover Schedule Route restriction and all-or-nothing duplicate rejection.
- Prior baseline on 13 December: frontend `npm ci`, lint, typecheck, 97 tests and build passed. Host Node was 24.13 while `.nvmrc` requested 24.19; npm emitted an engine warning.
- Prior backend baseline on 13 December: `mvn verify -DfailIfNoTests=true` in a fresh `ctms24-a03-final` Docker Compose project passed 382 unit and 450 PostgreSQL integration tests, zero failures/errors/skips. Earlier integrated fixtures had been adapted to A02 V7 and V12 uniqueness. This is historical evidence superseded by the 14 December review-fix run below.
- QA should execute TC47–TC50 with recorded input/result, plus concurrent generation/assignment, A01 deactivation, A02 Route/Stop edits, Booking Hold/Confirmed/expired-history edits, CSRF and role rejection, historical snapshot preservation, and upgrade through the final migration chain. Real Booking adapter integration and owner review are required for edit/delete acceptance.

## Self-review and changes after testing

- Cross-Route edits now lock all Route rows in ascending UUID order, then all affected Stop rows in ascending UUID order. This removes an interleaving that could have acquired a second Route after Stops from the first Route.
- V12 now requires both Schedule operating dates together; legacy rows may retain both null values. A fresh PostgreSQL database validated the final checksum and clean migration.
- The admin page clears a selected Trip when the user switches back to Schedule generation, preventing stale Trip-edit mode from changing the displayed Route Stops.
- Regression fixtures were updated to create A02-complete Routes and use distinct Schedules for copied Trips under V12's unique key. The earlier substitution of a fare snapshot for the P07 seat snapshot was reversed on 14 December; P07 now verifies a permitted concurrent Trip time change while retaining `getSeatAvailabilityFacts()` and distinct PostgreSQL connections. The inactive served Stop AI catalog case was restored using a legal Route assignment followed by Stop deactivation. No A01/A02/Trip Operations production code was changed.

## Remaining owner actions and acceptance limit

Huy must provide the real Booking `BookingTripGuardPort` implementation and test its effective Pending Hold and Confirmed allocation semantics with A03. Hiếu must review the V12 allocation/DDL, Route/Stop lock order, retire/delete policy for Schedules, and API contract (D05 and D06 are implemented per approved decisions). A02's `RouteStop` writer still locks Stop IDs in request order rather than canonical UUID order; this is handed off to A02/Hiếu rather than modified in A03. A01, A02, Trip Operations, P06, P08, AI, and Security prerequisites are already merged on `origin/main`; the final `V9`–`V11` migration chain must be tested when available. A03 Trip edit/delete are implemented and tested with test-scoped Booking doubles but correctly return 503 `BOOKING_GUARD_UNAVAILABLE` (fail-closed) in production until the Booking adapter exists. A03 now verifies three PostgreSQL races: same-Schedule duplicate confirmation blocked at Route, independent Routes blocked at their shared Vehicle, and A01 Vehicle deactivation blocked A03 assignment. Each uses backend PIDs and `pg_blocking_pids()`, bounded waits and a final row-count assertion. A02 Route/Stop writes versus A03 and real Booking protection races remain for integrated QA.

## Uncommitted file map

- `trip/application/A03ManagementService.java`, `A03Models.java`, `A03Failure.java`: Schedule and Trip services, DTOs and errors.
- `trip/api/AdminScheduleTripController.java`, `AdminScheduleTripExceptionHandler.java`, plus `identity/infrastructure/SecurityConfiguration.java`: Administrator API, error envelope, role gate.
- `trip/domain/TripConfigurationPolicy.java`: ordered Stop/time/fare validation, extended from the original A03 untracked file.
- `db/migration/V12__a03_schedule_trip_management.sql`: Schedule range/retirement, Trip code/duplicate key, Schedule FK compatibility.
- `trip/application/A03ManagementIT.java`, `A03GuardedManagementIT.java`, `A03GenerationRaceIT.java`, `A03LockOrderTest.java`, `trip/infrastructure/A03MigrationIT.java`, `trip/domain/TripConfigurationPolicyTest.java`: A03 PostgreSQL and domain tests.
- `frontend/src/App.tsx`, `frontend/src/features/admin/AdminScheduleTripPage.tsx`, `AdminScheduleTripPage.test.tsx`: admin screen and UI coverage.
- Seven existing backend test files under `trip/api` and `trip/infrastructure` were adapted for integrated A02/V12 fixtures: `AdminVehicleControllerIT.java`, `PostgresTripOperationsLocksIT.java`, `PostgresTripQuerySnapshotIT.java`, `PostgresTripSearchRepositoryIT.java`, `PostgresVehicleRepositoryIT.java`, `TripAiReadIT.java`, `VehicleAssignmentGuardsIT.java`.
- This handoff file records source, decisions, evidence and acceptance limits.

The six existing local integration commits on `local/ctms24-a03-integration` are preserved: `7e899bd`, `bc74488`, `cd57e57`, `67c95d0`, `a1de4aa`, `ccee8d9`. The first three import unmerged Trip Operations/A02 prerequisites; the last three adjust only integration test fixtures. `a1de4aa` changes `src/frontend/src/App.test.tsx`; no A03 implementation is committed. No further Git staging or commits are authorized by Phương. Exact committed file lists are available from `git log --name-only 6c2680d..HEAD` and are included in the final handoff report.

## Independent source review fixes — 14 December 2026

1. **Vehicle overlap fail closed:** A03 now reads every non-Cancelled Trip assigned to the candidate Vehicle, verifies a complete ordered RouteStop/TripStop mapping and chronological first departure through terminal arrival, and rejects `VEHICLE_INTERVAL_UNVERIFIABLE` if any relevant interval cannot be proved. Cancelled Trips and the edited Trip are excluded; verified intervals retain half-open overlap semantics. PostgreSQL tests cover a legal database row whose terminal arrival is unknown, an invalid arrival before departure, and Trip edit against an unknown interval. The database's `trip_stop_time_required` check remains intact.
2. **UUID lock order:** Route, Stop, Vehicle and Trip collections use canonical UUID string ordering. `A03LockOrderTest` uses IDs across the signed UUID boundary where `UUID.compareTo` disagrees with canonical ordering. Route/Stop trigger and A02 writer behavior was inspected; global lock-order approval remains outstanding.
3. **Independent Vehicle races:** `A03GenerationRaceIT` retains the duplicate-generation race and adds different Routes/Stops/Schedules sharing one Vehicle. PostgreSQL `pg_blocking_pids()` observes the second backend waiting for the first, then confirmation returns `VEHICLE_TIME_CONFLICT` and one Trip exists. A separate test invokes the actual A01 `VehicleManagementService.patch` to deactivate a Vehicle while A03 waits and then returns `VEHICLE_INACTIVE_OR_INCOMPLETE` with zero Trips.
4. **Regression coverage restored:** `PostgresTripQuerySnapshotIT` again tests `getSeatAvailabilityFacts()` with a caller-owned repeatable-read snapshot across distinct connections. A concurrent change to first-Stop departure is permitted by V6/V7, advances the new transaction's booking cutoff, and leaves the prior caller snapshot stable. `TripAiReadIT` again checks a Route-served Stop deactivated after legal assignment.
5. **No invented frontend operations:** New Route configuration leaves all mandatory offsets and fares unset. The legitimate first departure offset starts at zero. Explicit zero fare remains valid; clearing a fare produces `null`. Incomplete or invalid configuration disables preview/edit submission. Route changes clear incompatible times and fares.
6. **Preview and edit state:** Trip edit has separate configuration and hides generation actions. Both Schedule selection paths initialize ordered Stops. A revision counter discards stale asynchronous preview responses; all relevant input changes clear preview. Confirmation sends the exact captured preview input, while the server revalidates it. Preview displays dates, Vehicle, local Stop times and fares.

Focused verification after these changes passed 8 unit and 30 PostgreSQL integration tests with zero failures/errors/skips, including all three A03 race cases, the restored P07 and AI cases, and invalid interval cases. Full frontend lint, typecheck, 99 tests and production build passed. Full backend `sh ./mvnw -B -ntp verify -DfailIfNoTests=true` on a fresh PostgreSQL 16 database in dedicated Compose project `ctms24-a03-review` passed on 14 December: **383 unit tests, 455 integration tests, zero failures, zero errors, zero skipped**. The A03 integration subset is 22 tests (12 management, 6 guarded management, 3 races, 1 migration). The original six local commits were preserved; every review fix remains uncommitted. Production acceptance remains pending the owner dependencies and integrated QA above.

### Final focused frontend contract correction — 14 December 2026

The backend `A03Models.GenerationPreview` returns `sampleStops`. The admin frontend now types and renders that exact JSON field; the preview mocks use `sampleStops` too. The successful preview test asserts the returned Vehicle, both Stop times in Asia/Ho_Chi_Minh and the zero fare are visible. The stale-preview test resolves its deferred response inside React Testing Library `act`, waits for the request's busy state to finish, then asserts that no preview is displayed, confirmation stays disabled and no confirmation request was sent. Focused page tests passed **3/3**. Frontend lint, typecheck, all **99 tests** and production build passed after this correction. Backend production code and backend tests were unchanged in this focused correction, so the prior **383 unit / 455 PostgreSQL integration** results above were preserved and the backend suite was not rerun. The six existing local commits and all uncommitted A03 work remain intact.

### Final PR branch verification — 16 December 2026

On `feat/ctms24-a03-final` (based on `origin/main` `1b72532` + cherry-pick `2594a53` + D05/D06 + independent review fixes):
- Targeted backend A03 suite: **8 unit tests** and **27 PostgreSQL integration tests** passed (0 failures, 0 errors, 0 skipped).
- Full backend `mvn clean verify -DfailIfNoTests=true` in Docker PostgreSQL 16: **419 unit tests** and **496 PostgreSQL integration tests** passed (0 failures, 0 errors, 0 skipped).
- Full frontend (`npm.cmd run lint`, `npm.cmd run typecheck`, `npm.cmd test`, `npm.cmd run build`): **16 test files / 107 tests** passed and production build succeeded.
