# CTMS-25 — UC-S01 handoff

Date: 2026-12-16 (updated from 2026-12-06). Branch: `CTMS-25-s01-upcoming-departures`; PR #35.

## Scope and request flow

`GET /api/v1/staff/upcoming-departures` is a Staff-only, read-only Trip & Operations endpoint. Spring Security checks `ROLE_STAFF` for GET and HEAD before the controller; Spring MVC handles HEAD through the GET mapping. The controller parses strict query parameters, captures one server time, and calls `UpcomingDeparturesService` in a read-only `REPEATABLE_READ` transaction. Its Trip-owned PostgreSQL repository reads Trip, Route, the Route's first Stop (`stop_order = 0`), its planned departure, and assigned Vehicle. The optional Booking-owned `BookingQueryPort` supplies batched Ticket counts if a real provider is installed. The request makes no data changes.

The default date is today in `Asia/Ho_Chi_Minh`. Explicit `fromDate` and `toDate` must both be present, ordered, and span at most seven inclusive calendar dates. `routeId` and exact `Scheduled`, `Departed`, `Completed`, or `Cancelled` status are optional. Missing, blank, duplicate, unknown, and malformed parameters return `400 INVALID_REQUEST`; reversed or overlong ranges return `422 INVALID_DATE_RANGE`. A valid unmatched Route returns `200` with `items: []`.

The date predicate is the first Stop's `trip_stop.planned_departure_time` in a half-open Vietnam-local interval. There is no `trip.departure_date`, later Stop, booking-cutoff, or current-time fallback. All four Trip statuses are included by default. Results sort by departure instant, then canonical UUID order. All endpoint responses use `Cache-Control: no-store`; errors use `code`, `message`, and `fieldErrors`.

Security failures return `401 UNAUTHENTICATED` or the existing `403 ACCESS_DENIED` envelope. Both GET and HEAD require Staff; unrelated public matchers and CSRF behavior remain unchanged. Existing operational Trips remain visible when their Route or Vehicle is inactive.

## Provisional contract decisions

- V3 lacks `trip_code`. Each row exposes `tripId` and explicit `tripCode: null`. The display code is unresolved; neither Route code nor a derived UUID is substituted.
- V4 lacks Ticket persistence. Each row exposes `ticketStatisticsAvailable: false`, `confirmedIssuedTicketCount: null`, and `checkedInTicketCount: null` while no Booking provider exists. This **deviates from the proposal's strict success response** and is provisional pending maintainer review. It does not claim BR-S01-02 acceptance.
- `booking.contract.BookingQueryPort#getTicketCountsByTripIds(List<UUID>)` is a provisional batch port. A real Booking-owned provider must return one aggregate for every requested Trip, count Valid plus Checked In as confirmed-issued, count Checked In separately, exclude Cancelled, and return `(0,0)` only after a successful Ticket query. It must join the caller's transaction with the same DataSource and snapshot. Missing/invalid aggregates, Booking's typed `BookingTicketRetrievalException`, or Spring data-access failures return `503 TRIP_DATA_UNAVAILABLE`; unrelated programming failures reach `500 INTERNAL_ERROR`. Booking, BookingSeat, and SeatAllocation are never counted as Tickets.
- A missing first Route Stop, missing `trip_stop` row, or null first-Stop planned departure yields `503 TRIP_DATA_UNAVAILABLE`. The detection scope is every Trip matching the optional Route and status filters, **even outside the requested date range**, because its operational date cannot be established. This broad conservative scope needs maintainer review.
- Real Staff login, `ROLE_STAFF`, and the 15-minute (`900s`) Staff session inactivity timeout are now integrated from merged P02 (`LoginController` / `LoginService` / `SecurityConfiguration`), and verified with real PostgreSQL `spring_session` integration tests in `UpcomingDeparturesSessionIT`. The endpoint is never public.

## Verification (2026-12-16 integration pass)

- **Targeted backend Docker command:** `docker compose -f compose.test.yaml run --rm backend-test sh ./mvnw -B -ntp verify '-Dtest=UpcomingDeparturesRequestParserTest' '-Dit.test=UpcomingDeparturesIT,UpcomingDeparturesSessionIT,UpcomingDeparturesTicketContractIT,UpcomingDeparturesSnapshotIT' '-DfailIfNoTests=true'` — `BUILD SUCCESS`: 4 Surefire unit tests and 18 Failsafe PostgreSQL integration tests; zero failures, errors, or skips.
- **Full backend Docker command:** `docker compose -f compose.test.yaml run --rm backend-test` — `BUILD SUCCESS`: 415 Surefire unit tests and 487 Failsafe PostgreSQL integration tests; zero failures, errors, or skips (Java 21 + PostgreSQL 16.16 in Docker).
- `docker compose -f compose.test.yaml down` — completed after verification; stopped and removed test containers/network.
- **Targeted frontend tests (`src/frontend`):** `npm.cmd test -- src/App.test.tsx src/features/staff/upcomingDepartures/UpcomingDeparturesPage.test.tsx src/features/staff/upcomingDepartures/upcomingDeparturesApi.test.ts src/shared/api/httpClient.test.ts src/shared/session/SessionProvider.test.tsx` — passed (5 files, 58 tests).
- **Full frontend checks (`src/frontend`):** `npm.cmd ci` (with `EBADENGINE` warnings on Node 24.13.0 vs `.nvmrc` 24.19.0), `npm.cmd run lint` (`eslint . --max-warnings 0`), `npm.cmd run typecheck` (`tsc -b --pretty false`), `npm.cmd test` (17 files, 124 tests), and `npm.cmd run build` (Vite 8.3.8, 48 modules transformed) all passed.
- `git diff --check` — passed.
- **Manual browser QA:** Not run yet.

PostgreSQL tests cover Vietnam midnight boundaries, first-Stop date versus `trip.departure_date`, order and UUID tie-breaker, Route/status filters including all four statuses, missing first-Stop data, retrieval failures, inactive Route/Vehicle visibility, GET/HEAD authorization, real P02 `STAFF`/`PASSENGER`/`ADMINISTRATOR` login sessions, 900-second Staff session timeout expiry, logout invalidation, and `Cache-Control: no-store` error envelopes. Test-only Booking providers check valid zero against unavailable null counts; missing, wrong-ID, negative, and excessive aggregates; typed/data-access 503 versus unexpected 500; and `Cache-Control: no-store` on both error paths. `UpcomingDeparturesSnapshotIT` verifies read-only `REPEATABLE_READ` snapshot sharing between the real Trip repository and `BookingQueryPort`. **Ticket tests remain contract tests, not actual P09 integration.**

### QA Status (`TC5-S01-01..03`)

Expected Results from `pa/PA5/ctms-25-s01-contract-proposal.md` and `docs/test/pa5-test-cases.md` (PR #26) were reviewed:
- `TC5-S01-01` (Today default, departure order, `Valid + CheckedIn` excluding `Cancelled`, `tripCode`): **Not Run** for full acceptance — blocked on PR #55 (`V12` `trip_code`) and PR #39 (`P09` `Ticket` persistence + `BookingTicketQueries`).
- `TC5-S01-02` (7-day inclusive range OK, 8-day / invalid range rejected): Automated API/UI/IT coverage passing; full manual QA on integrated bundle **Not Run**.
- `TC5-S01-03` (Staff 200, Passenger/Admin 403, unauthenticated/expired 401, no data leak): Automated real-session BE (`UpcomingDeparturesSessionIT`) and FE (`App.test.tsx`) coverage passing; full manual browser QA **Not Run**.

## Integration requirements and limits

Trip & Operations (PR #55, `V12__a03_schedule_trip_management.sql`) must merge before S01 queries `trip.trip_code`; `tripCode` remains `null` on the current baseline. Booking/P09 (PR #39, `V9__booking_payment_ticket.sql` and `BookingTicketQueries`) must merge to provide real `Ticket` aggregates via `BookingQueryPort`. Then repeat PostgreSQL integration tests with the real provider and conduct manual Staff UI/authorization QA. No migration, build/dependency, P04/P05/P07 public contract, or other Staff/Admin use case was changed. No commit, push, or PR metadata change was made.

## S01 frontend feature and shared shell integration

`src/frontend/src/features/staff/upcomingDepartures/UpcomingDeparturesPage.tsx` is a responsive Vietnamese page with its own feature CSS and API client. It calls the actual `GET /api/v1/staff/upcoming-departures` using same-origin credentials and `no-store`, validates the response, displays all available Trip/Route/Vehicle/status fields in Vietnam time, and labels a null Trip code as unavailable. A verified Ticket count of zero displays `0`; unavailable null counts display `Chưa có dữ liệu vé`. The page supports date range, exact status, and Route UUID filters. Route suggestions come only from Routes observed in successful API results; this is not a complete Route catalogue.

The page exposes `onSelectTrip(tripId)` with the actual UUID and `onAccessLost(401 | 403)`. Loading, empty, error, retry, and unauthorized states are present. New requests clear the displayed list; effect cleanup aborts and ignores stale responses. A 401/403 clears rows, selected Trip ID, Route suggestions, and the visible Route UUID.

Shared shell integration in `src/frontend/src/App.tsx` and `src/frontend/src/shared/navigation/navigationTypes.ts` mounts `UpcomingDeparturesPage` at `#staff-departures` behind `<RouteGuard allowedRoles={['STAFF']} returnToRoute="staff-departures">` and Staff-only navigation. `upcomingDeparturesApi.ts` uses the shared `apiRequest` client (`httpClient.ts`) so `sessionEpoch` and `notifyUnauthorized` govern `401` handling:
- On `401`: `apiRequest` notifies `SessionProvider` (if the request belongs to the active `sessionEpoch`), clearing `session.user`, setting the expired-session notice, and letting `RouteGuard` present the login gate with `returnTo: 'staff-departures'` without forcing navigation if the user already left the route or started a new session.
- On `403`: `App.tsx` wires `onAccessLost` to `session.syncSession()`, which checks `GET /api/v1/auth/session` in the background without setting `loading` (preventing unmount/remount loops when the session is still `STAFF`), without logging out, and without treating network/`503` errors as session expiry.

`onSelectTrip(tripId)` should be wired to S03 (`#staff-checkin`) navigation once the S03 frontend screen replaces `FeatureSlotPage`. If Staff needs a complete Route picker, provide an authorized Route catalogue API and pass its real data through shared integration.

### Reproducible QA scenarios after shared routing and P02 integration

1. **Dates and filters:** With two Trips whose first-Stop departures straddle 17:00 UTC, open the Staff page near Vietnam midnight. Verify the default date is Vietnam today, a seven-date inclusive range submits, an eight-date range stays on the form, and Route/status filters produce only server-matched Trips. Compare displayed time to `Asia/Ho_Chi_Minh`, not the browser time zone.
2. **Unavailable versus zero:** With V4 and no real Ticket provider, verify rows show `Chưa có dữ liệu vé` for both counts and `Chưa có mã chuyến` for `tripCode: null`. In a controlled environment with an approved test-only provider returning `(0,0)`, verify both counts display `0`. Repeat with actual P09 only after its schema and port are integrated; these two earlier checks do not prove P09.
3. **Access loss:** Load a Staff result, select a Trip, then expire the P02 session or switch to a non-Staff principal and click Làm mới. Verify 401 or 403, no Trip rows or selected Trip remain, Route suggestions disappear, and the shared shell updates session state and offers login via `RouteGuard` on `401`.
4. **Late response:** Throttle two requests, submit a new filter while the old one is pending, then release the old response last. Verify the old Trip list does not replace the newer result or restore data after a 401/403. Repeat after clicking Thử lại on a 503 response.

Full UC-S01 acceptance is **not claimed** until canonical Trip code (PR #55), real Ticket counts (PR #39), and manual QA on the integrated bundle are verified.

## Liên Trung Hiếu review

Please review the provisional `tripCode: null` and Ticket-unavailable response shape against the strict proposal; confirm merge sequencing for PR #55 (`V12` `trip_code`) and PR #39 (`P09` `BookingTicketQueries`). Confirm whether missing first-Stop data should fail the entire route/status read across all dates or a narrower documented scope.
