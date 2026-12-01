# PA5 CTMS-21 Demo Data QA Scenarios

## Execution status

Reviewer Đinh Đức Hiếu externally executed the manual/runtime QA on 2026-12-01
against commit `2044534`, using a fresh isolated PostgreSQL 16 database after
Flyway V1-V4. The runtime seed produced `D = 2026-12-02` in
`Asia/Ho_Chi_Minh`. The results are recorded from the
[PR #24 approved review](https://github.com/LienTrungHieu1008/coach-transportation-management-system/pull/24#pullrequestreview-6124040783),
not from execution by the author, Do Minh Phuong or the agent editing this file.
This was PR-branch QA, not post-merge QA on `main`.

Summary reported by the reviewer: **15 manual scenarios — 14 PASS, 0 FAIL,
1 NOT RUN**. P07-TC-03 remains NOT RUN because the exact cutoff boundary requires
the real boundary or a controlled application clock. All cases use the stable IDs
in the [manifest](pa5-trip-demo-manifest.md) and the isolated database rules in the
[seed guide](pa5-trip-demo-seed-guide.md). Expected results and case definitions
below are unchanged.

## UC-P04 - Search Trips

### P04-TC-01 - Full route on D (normal)

- **Preconditions:** Fresh isolated DB; PA5 seed succeeded; `D` is known.
- **Steps:** Anonymous GET `/api/v1/trips?fromStopId=<Stop0>&toStopId=<Stop3>&boardingDate=<D>`.
- **Expected Result:** HTTP 200 with exactly four Trips (501, 502, 503 and 504), all on a route whose name has the `DEMO ONLY -` prefix; each of the four corresponding `vehicleType` values also has the `DEMO ONLY -` prefix. Each fare is the sum of three consecutive leg fares.
- **Actual Result:** Reviewer reported HTTP 200 with Trips 501-504, fares 225,000/210,000/325,000/265,000 VND, and `DEMO ONLY -` labels on the Route and all Vehicle types.
- **Pass/Fail:** PASS (reviewer-reported).
- **Tester:** Đinh Đức Hiếu.
- **Execution Date:** 2026-12-01.
- **Evidence/Bug Link:** [PR #24 review by Đinh Đức Hiếu](https://github.com/LienTrungHieu1008/coach-transportation-management-system/pull/24#pullrequestreview-6124040783).

### P04-TC-02 - Intermediate boarding on D (normal)

- **Preconditions:** Fresh isolated DB; PA5 seed succeeded; `D` is known.
- **Steps:** Anonymous GET `/api/v1/trips?fromStopId=<Stop1>&toStopId=<Stop3>&boardingDate=<D>`.
- **Expected Result:** HTTP 200 with exactly 3 Trips: 501, 502 and 503. Trip 504 is excluded because its Stop 1 boarding time is on D+1.
- **Actual Result:** Reviewer reported HTTP 200 with only Trips 501-503; boarding times were 08:00, 11:00 and 15:00 on D.
- **Pass/Fail:** PASS (reviewer-reported).
- **Tester:** Đinh Đức Hiếu.
- **Execution Date:** 2026-12-01.
- **Evidence/Bug Link:** [PR #24 review by Đinh Đức Hiếu](https://github.com/LienTrungHieu1008/coach-transportation-management-system/pull/24#pullrequestreview-6124040783).

### P04-TC-03 - Overnight boarding on D+1 (date boundary)

- **Preconditions:** Fresh isolated DB; PA5 seed succeeded; `D` is known.
- **Steps:** Anonymous GET `/api/v1/trips?fromStopId=<Stop1>&toStopId=<Stop3>&boardingDate=<D+1>`.
- **Expected Result:** HTTP 200 with only Trip 504; boarding is 00:30 and alighting is 04:45 on D+1; the sales cutoff remains D 22:00 at Stop 0.
- **Actual Result:** Reviewer reported HTTP 200 with only Trip 504; boarding was D+1 00:30, arrival was 04:45 and cutoff remained D 22:00.
- **Pass/Fail:** PASS (reviewer-reported).
- **Tester:** Đinh Đức Hiếu.
- **Execution Date:** 2026-12-01.
- **Evidence/Bug Link:** [PR #24 review by Đinh Đức Hiếu](https://github.com/LienTrungHieu1008/coach-transportation-management-system/pull/24#pullrequestreview-6124040783).

### P04-TC-04 - Reverse the Stop order (negative)

- **Preconditions:** Fresh isolated DB; PA5 seed succeeded; `D` is known.
- **Steps:** Anonymous GET `/api/v1/trips?fromStopId=<Stop3>&toStopId=<Stop0>&boardingDate=<D>`.
- **Expected Result:** HTTP 422 `INVALID_SEGMENT`; no Trip results are presented as a successful empty search.
- **Actual Result:** Reviewer reported HTTP 422 `INVALID_SEGMENT`.
- **Pass/Fail:** PASS (reviewer-reported).
- **Tester:** Đinh Đức Hiếu.
- **Execution Date:** 2026-12-01.
- **Evidence/Bug Link:** [PR #24 review by Đinh Đức Hiếu](https://github.com/LienTrungHieu1008/coach-transportation-management-system/pull/24#pullrequestreview-6124040783).

## UC-P05 - View Trip Details

### P05-TC-01 - Complete daytime Trip details (normal)

- **Preconditions:** Fresh isolated DB; PA5 seed succeeded; current time is before Trip 501's cutoff.
- **Steps:** Anonymous GET `/api/v1/trips/21000000-0000-4000-8000-000000000501?fromStopId=<Stop0>&toStopId=<Stop3>`.
- **Expected Result:** HTTP 200; four ordered Stops and all planned times are shown; three consecutive fares total 225,000 VND; booking is allowed before cutoff.
- **Actual Result:** Reviewer reported HTTP 200 with four Stops, leg fares 70,000/55,000/100,000 VND, total fare 225,000 VND and `allowed=true`.
- **Pass/Fail:** PASS (reviewer-reported).
- **Tester:** Đinh Đức Hiếu.
- **Execution Date:** 2026-12-01.
- **Evidence/Bug Link:** [PR #24 review by Đinh Đức Hiếu](https://github.com/LienTrungHieu1008/coach-transportation-management-system/pull/24#pullrequestreview-6124040783).

### P05-TC-02 - Overnight selected Segment (date/cutoff boundary)

- **Preconditions:** Fresh isolated DB; PA5 seed succeeded; current time is before D 22:00.
- **Steps:** Anonymous GET Trip 504 details for Stop 1→3.
- **Expected Result:** HTTP 200; boarding is D+1 00:30, alighting is D+1 04:45, Segment fare is 185,000 VND and `bookingClosesAt` is D 22:00 (first Stop), not 30 minutes before the selected boarding time.
- **Actual Result:** Reviewer reported HTTP 200; boarding was D+1 00:30, arrival was 04:45, fare was 185,000 VND and `bookingClosesAt` was D 22:00.
- **Pass/Fail:** PASS (reviewer-reported).
- **Tester:** Đinh Đức Hiếu.
- **Execution Date:** 2026-12-01.
- **Evidence/Bug Link:** [PR #24 review by Đinh Đức Hiếu](https://github.com/LienTrungHieu1008/coach-transportation-management-system/pull/24#pullrequestreview-6124040783).

### P05-TC-03 - Reverse the selected Segment (negative)

- **Preconditions:** Fresh isolated DB; PA5 seed succeeded.
- **Steps:** Anonymous GET Trip 501 details with Stop 3 as `fromStopId` and Stop 0 as `toStopId`.
- **Expected Result:** HTTP 422 `INVALID_SEGMENT`; no selected Segment fare is returned.
- **Actual Result:** Reviewer reported HTTP 422 `INVALID_SEGMENT` with no `selectedSegment`.
- **Pass/Fail:** PASS (reviewer-reported).
- **Tester:** Đinh Đức Hiếu.
- **Execution Date:** 2026-12-01.
- **Evidence/Bug Link:** [PR #24 review by Đinh Đức Hiếu](https://github.com/LienTrungHieu1008/coach-transportation-management-system/pull/24#pullrequestreview-6124040783).

### P05-TC-04 - Unknown Trip (exception)

- **Preconditions:** Fresh isolated DB; PA5 seed succeeded.
- **Steps:** Anonymous GET `/api/v1/trips/21000000-0000-4000-8000-000000009999?fromStopId=<Stop0>&toStopId=<Stop3>`.
- **Expected Result:** HTTP 404 `TRIP_NOT_FOUND`; no partial details are returned.
- **Actual Result:** Reviewer reported HTTP 404 `TRIP_NOT_FOUND`.
- **Pass/Fail:** PASS (reviewer-reported).
- **Tester:** Đinh Đức Hiếu.
- **Execution Date:** 2026-12-01.
- **Evidence/Bug Link:** [PR #24 review by Đinh Đức Hiếu](https://github.com/LienTrungHieu1008/coach-transportation-management-system/pull/24#pullrequestreview-6124040783).

## UC-P07 - View Seat Availability

### P07-TC-01 - All four physical layouts (normal)

- **Preconditions:** Fresh isolated DB; PA5 seed succeeded; current time is before all cutoffs.
- **Steps:** Anonymous GET seat availability for Trips 501-504 on Stop 1→3.
- **Expected Result:** HTTP 200 for each; capacities are 29, 45, 16 and 34; each response uses its Vehicle's own layout ID and persisted physical-seat IDs; all 124 IDs are unique across Vehicles.
- **Actual Result:** Reviewer reported HTTP 200 for layouts 301-304 with 29/45/16/34 seats and 124 distinct physical-seat IDs.
- **Pass/Fail:** PASS (reviewer-reported).
- **Tester:** Đinh Đức Hiếu.
- **Execution Date:** 2026-12-01.
- **Evidence/Bug Link:** [PR #24 review by Đinh Đức Hiếu](https://github.com/LienTrungHieu1008/coach-transportation-management-system/pull/24#pullrequestreview-6124040783).

### P07-TC-02 - Adjacent Segment boundary

- **Preconditions:** Fresh isolated DB; PA5 seed succeeded; Trip 501 is before cutoff.
- **Steps:** GET availability for Trip 501 on Stop 0→1, then Stop 1→2.
- **Expected Result:** Both requests return HTTP 200; each includes the same Vehicle layout and every seat exactly once. Adjacent half-open Segments do not overlap; GET creates no hold.
- **Actual Result:** Reviewer reported both adjacent Segments used the same layout, each seat appeared once and all seats were FREE; Booking and allocation counts remained zero.
- **Pass/Fail:** PASS (reviewer-reported).
- **Tester:** Đinh Đức Hiếu.
- **Execution Date:** 2026-12-01.
- **Evidence/Bug Link:** [PR #24 review by Đinh Đức Hiếu](https://github.com/LienTrungHieu1008/coach-transportation-management-system/pull/24#pullrequestreview-6124040783).

### P07-TC-03 - Overnight first-Stop cutoff (exact boundary)

- **Preconditions:** PA5 seed is loaded in isolated PostgreSQL. For an exact manual/runtime boundary check, either wait for the actual D 22:00 cutoff or run the application with an explicitly controlled test clock; production runtime uses `Clock.systemUTC()` and exposes no client clock parameter.
- **Steps:** With evidence of the application clock, request Trip 504 Stop 1→3 just before D 22:00, then exactly at D 22:00 Asia/Ho_Chi_Minh. If neither the actual boundary nor a controlled application clock is available, record this manual case as NOT RUN rather than approximating the times.
- **Expected Result:** Just-before request returns HTTP 200; equality returns HTTP 409 `TRIP_NOT_BOOKABLE`, despite boarding after midnight.
- **Actual Result:** NOT RUN (manual/runtime QA).
- **Pass/Fail:** NOT RUN.
- **Tester:** Đinh Đức Hiếu (reported this case as NOT RUN).
- **Execution Date:** NOT RUN.
- **Evidence/Bug Link:** [PR #24 review by Đinh Đức Hiếu](https://github.com/LienTrungHieu1008/coach-transportation-management-system/pull/24#pullrequestreview-6124040783). Automated integration coverage exists in `Pa5TripDemoIT.overnightSeatMapClosesAtFirstStopCutoffEvenWhenBoardingAfterMidnight`, which controls `bookingClock` at one microsecond before and exactly at cutoff. Its result is automated evidence only; it is not manual/runtime evidence and does not make this manual case PASS. Do not mark manual QA PASS without captured requests/responses, `serverTime`/controlled-clock evidence and execution time.

### P07-TC-04 - Reverse the Segment (negative)

- **Preconditions:** Fresh isolated DB; PA5 seed succeeded.
- **Steps:** GET Trip 501 seat availability with Stop 3 as `fromStopId` and Stop 0 as `toStopId`.
- **Expected Result:** HTTP 422 `INVALID_SEGMENT`; no seat map is returned.
- **Actual Result:** Reviewer reported HTTP 422 `INVALID_SEGMENT` with no seat layout returned.
- **Pass/Fail:** PASS (reviewer-reported).
- **Tester:** Đinh Đức Hiếu.
- **Execution Date:** 2026-12-01.
- **Evidence/Bug Link:** [PR #24 review by Đinh Đức Hiếu](https://github.com/LienTrungHieu1008/coach-transportation-management-system/pull/24#pullrequestreview-6124040783).

## Demo Seed - database setup and integrity

### SEED-TC-01 - Seed counts and capacities (normal)

- **Preconditions:** New isolated PostgreSQL DB; Flyway V1-V4 succeeded; PA5 IDs absent.
- **Steps:** Run the seed once in one transaction; execute the read-only verification queries in the [seed guide](pa5-trip-demo-seed-guide.md).
- **Expected Result:** 1 Route, 4 Stops, 4 Vehicles, 124 PhysicalSeats, 4 Trips, 16 TripStops, 12 LegFares; capacities are 29/45/16/34; no Account, Booking, BookingSeat or SeatAllocation is created.
- **Actual Result:** Reviewer reported counts `1,4,4,124,4,16,12,0,0,0,0`; capacities 29/45/16/34 matched the corresponding physical-seat counts.
- **Pass/Fail:** PASS (reviewer-reported).
- **Tester:** Đinh Đức Hiếu.
- **Execution Date:** 2026-12-01.
- **Evidence/Bug Link:** [PR #24 review by Đinh Đức Hiếu](https://github.com/LienTrungHieu1008/coach-transportation-management-system/pull/24#pullrequestreview-6124040783).

### SEED-TC-02 - Late seed failure (atomicity boundary)

- **Preconditions:** New isolated disposable DB after Flyway; use the integration-test setup that rejects insertion into `leg_fare`.
- **Steps:** Execute the complete seed in one transaction and force the final fare insert to fail.
- **Expected Result:** Transaction rolls back all earlier Route, Stop, Vehicle/seat, Schedule, Trip and TripStop inserts; no partial seed remains.
- **Actual Result:** Reviewer reported an injected failure on the final `leg_fare` insertion; `psql` exited 3 and every checked table remained empty.
- **Pass/Fail:** PASS (reviewer-reported).
- **Tester:** Đinh Đức Hiếu.
- **Execution Date:** 2026-12-01.
- **Evidence/Bug Link:** [PR #24 review by Đinh Đức Hiếu](https://github.com/LienTrungHieu1008/coach-transportation-management-system/pull/24#pullrequestreview-6124040783). Automated coverage remains in [Pa5TripDemoIT.java](../../src/backend/src/test/java/vn/edu/team11/coach/trip/infrastructure/Pa5TripDemoIT.java); it is separate from this reviewer-reported manual result.

### SEED-TC-03 - Repeat seed without reset (negative)

- **Preconditions:** Isolated DB already contains the PA5 seed.
- **Steps:** Attempt to seed the same IDs a second time; do not clean or truncate data.
- **Expected Result:** Duplicate-key failure is surfaced; the transaction leaves the original seed unchanged and creates no partial second seed.
- **Actual Result:** Reviewer reported the second seed failed with duplicate key `route_pk`; all row counts remained unchanged.
- **Pass/Fail:** PASS (reviewer-reported).
- **Tester:** Đinh Đức Hiếu.
- **Execution Date:** 2026-12-01.
- **Evidence/Bug Link:** [PR #24 review by Đinh Đức Hiếu](https://github.com/LienTrungHieu1008/coach-transportation-management-system/pull/24#pullrequestreview-6124040783).

The eight automated PostgreSQL integration tests in `Pa5TripDemoIT` remain
unchanged. Their results are separate from the reviewer-reported manual QA above
and do not change the NOT RUN status of P07-TC-03.
