# CTMS-25 — UC-S01 handoff

Date: 2026-12-06. Branch: `CTMS-25-s01-upcoming-departures`; base `7b7713c`.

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
- Real Staff login, verified role provisioning, and the 15-minute Staff session timeout remain P02 dependencies. Security tests use test identities only; the endpoint is never public.

## Verification

- Correction-pass focused Docker command: `docker compose -f compose.test.yaml run --rm backend-test sh ./mvnw -B -ntp clean verify '-Dtest=UpcomingDeparturesRequestParserTest' '-Dit.test=UpcomingDeparturesIT,UpcomingDeparturesTicketContractIT,UpcomingDeparturesSnapshotIT' '-DfailIfNoTests=true'` — `BUILD SUCCESS`: 4 Surefire unit tests and 17 Failsafe PostgreSQL integration tests; zero failures, errors, or skips.
- Correction-pass full Docker command: `docker compose -f compose.test.yaml run --rm backend-test` — `BUILD SUCCESS`: 303 Surefire unit tests and 313 Failsafe PostgreSQL integration tests; zero failures, errors, or skips. Java 21 and PostgreSQL 16.16 ran inside Docker.
- Previous S01 baseline full Docker run: 303 Surefire unit tests and 307 Failsafe integration tests passed before this correction pass. These are historical results, not evidence for the corrected code.
- Diagnostic red runs before the fixes: focused S01 test run failed 2/10 integration tests on the `FORBIDDEN` code; the next failed 1/10 because HEAD returned 200 to Passenger; focused provider tests failed 1/6 and errored 1/6 on unexpected exception classification and a Mockito restubbing issue. Those findings were corrected and superseded by the successful focused and full runs above.
- `docker compose -f compose.test.yaml down` — completed after verification; stopped and removed the test containers/network without `-v`, retaining the Compose volume.
- `git diff --check` — passed.
- Frontend feature checks (this iteration, from `src/frontend`): `npm.cmd ci` succeeded with `EBADENGINE` warnings because host Node is 24.13.0 and `.nvmrc` specifies 24.19.0; `npm.cmd run lint` passed; `npm.cmd run typecheck` passed; `npm.cmd test` passed (9 files, 71 tests); `npm.cmd run build` passed (Vite 8.3.8, 24 modules transformed). The first lint run failed on ref access during render; the corrected run passed. Focused API and page suites each passed 5 tests. Manual browser QA was not run.

PostgreSQL tests cover Vietnam midnight boundaries, first-Stop date versus `trip.departure_date`, order and UUID tie-breaker, Route/status filters including all four statuses, missing first-Stop data, retrieval failures, inactive Route/Vehicle visibility, GET/HEAD authorization, and error envelopes. Test-only Booking providers check valid zero against unavailable null counts; missing, wrong-ID, negative, and excessive aggregates; typed/data-access 503 versus unexpected 500; and `Cache-Control: no-store` on both error paths. A separate integration test uses the real Trip repository and proxied service without a test-managed outer transaction: PostgreSQL reports read-only and repeatable-read, and the provider sees the original snapshot after another connection commits a Trip update. **These are contract tests, not actual P09 integration.**

## Integration requirements and limits

Trip & Operations must agree and implement canonical Trip code through a separately reviewed additive migration. Booking/P09 must own Ticket persistence and implement the batch port using real Ticket records in the same transaction. Identity/P02 must provide real Staff login, role and session expiry. Then repeat PostgreSQL integration tests with the real provider and conduct manual Staff UI/authorization QA. No migration, build/dependency, P04/P05/P07 public contract, or other Staff/Admin use case was changed. No commit, stage, push, merge, or PR was made.

## S01 frontend feature and Hoàng integration

`src/frontend/src/features/staff/upcomingDepartures/UpcomingDeparturesPage.tsx` is a responsive Vietnamese page with its own feature CSS and API client. It calls the actual `GET /api/v1/staff/upcoming-departures` using same-origin credentials and `no-store`, validates the response, displays all available Trip/Route/Vehicle/status fields in Vietnam time, and labels a null Trip code as unavailable. A verified Ticket count of zero displays `0`; unavailable null counts display `Chưa có dữ liệu vé`. The page supports date range, exact status, and Route UUID filters. Route suggestions come only from Routes observed in successful API results; this is not a complete Route catalogue.

The page exposes `onSelectTrip(tripId)` with the actual UUID and `onAccessLost(401 | 403)`. Loading, empty, error, retry, and unauthorized states are present. New requests clear the displayed list; effect cleanup aborts and ignores stale responses. A 401/403 clears rows, selected Trip ID, Route suggestions, and the visible Route UUID. There is no fake login or S03 operation.

Hoàng should mount `UpcomingDeparturesPage` in the existing shared application shell under a Staff-only route once P02 provides authenticated Staff session state. The current `App.tsx` is Passenger-only and was deliberately not edited; therefore this feature is not yet reachable from the built application bundle. Hoàng should wire `onAccessLost` to the shared unauthorized/session handling so any other protected state is cleared and real login navigation is offered. Wire `onSelectTrip(tripId)` to S03 navigation only when S03 exists. If Staff needs a complete Route picker, provide an authorized Route catalogue API and pass its real data through shared integration; the S01 response only reveals Routes present in its current results. No shared App, global navigation, session, or CSRF files were changed.

### Reproducible QA scenarios after shared routing and P02 integration

1. **Dates and filters:** With two Trips whose first-Stop departures straddle 17:00 UTC, open the Staff page near Vietnam midnight. Verify the default date is Vietnam today, a seven-date inclusive range submits, an eight-date range stays on the form, and Route/status filters produce only server-matched Trips. Compare displayed time to `Asia/Ho_Chi_Minh`, not the browser time zone.
2. **Unavailable versus zero:** With V4 and no real Ticket provider, verify rows show `Chưa có dữ liệu vé` for both counts and `Chưa có mã chuyến` for `tripCode: null`. In a controlled environment with an approved test-only provider returning `(0,0)`, verify both counts display `0`. Repeat with actual P09 only after its schema and port are integrated; these two earlier checks do not prove P09.
3. **Access loss:** Load a Staff result, select a Trip, then expire the P02 session or switch to a non-Staff principal and click Làm mới. Verify 401 or 403, no Trip rows or selected Trip remain, Route suggestions disappear, and the shared shell clears any other protected data. A real login path remains a P02 integration requirement.
4. **Late response:** Throttle two requests, submit a new filter while the old one is pending, then release the old response last. Verify the old Trip list does not replace the newer result or restore data after a 401/403. Repeat after clicking Thử lại on a 503 response.

Full UC-S01 acceptance is **not claimed** until Trip code, real Ticket counts, P02 integration, and manual QA are verified.

## Liên Trung Hiếu review

Please review the provisional `tripCode: null` and Ticket-unavailable response shape against the strict proposal; confirm the canonical Trip-code owner/format and Booking provider delivery. Confirm whether missing first-Stop data should fail the entire route/status read across all dates or a narrower documented scope. Coordinate P02 Staff authentication and timeout before calling this operational screen ready. Review the `BookingQueryPort` signature, typed `BookingTicketRetrievalException`, and same-snapshot requirement with the Booking owner before a real implementation is added. The passing test-only provider and real Trip repository snapshot test verify the S01 boundary, not actual P09 Ticket integration.
