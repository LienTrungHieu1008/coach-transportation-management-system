# PA5 CTMS-21 Demo Data QA Scenarios

## Execution status

Manual/runtime QA cases below are **NOT RUN**. Do not treat automated Maven
integration tests as completed manual QA or as evidence for these cases. No
screenshots, API captures or bug links have been recorded. All cases use the
stable IDs in the [manifest](pa5-trip-demo-manifest.md) and a fresh isolated
PostgreSQL database seeded by the [seed guide](pa5-trip-demo-seed-guide.md).
`D` means the runtime seed's tomorrow date in `Asia/Ho_Chi_Minh`.

## UC-P04 - Search Trips

### P04-TC-01 - Full route on D (normal)

- **Preconditions:** Fresh isolated DB; PA5 seed succeeded; `D` is known.
- **Steps:** Anonymous GET `/api/v1/trips?fromStopId=<Stop0>&toStopId=<Stop3>&boardingDate=<D>`.
- **Expected Result:** HTTP 200 with exactly four Trips (501, 502, 503 and 504), all on a route whose name has the `DEMO ONLY -` prefix; each of the four corresponding `vehicleType` values also has the `DEMO ONLY -` prefix. Each fare is the sum of three consecutive leg fares.
- **Actual Result:** NOT RUN.
- **Pass/Fail:** NOT RUN.
- **Tester:** NOT RUN (planned QA owner: Đức Hiếu).
- **Execution Date:** NOT RUN.
- **Evidence/Bug Link:** None; no evidence or bug recorded.

### P04-TC-02 - Intermediate boarding on D (normal)

- **Preconditions:** Fresh isolated DB; PA5 seed succeeded; `D` is known.
- **Steps:** Anonymous GET `/api/v1/trips?fromStopId=<Stop1>&toStopId=<Stop3>&boardingDate=<D>`.
- **Expected Result:** HTTP 200 with exactly 3 Trips: 501, 502 and 503. Trip 504 is excluded because its Stop 1 boarding time is on D+1.
- **Actual Result:** NOT RUN.
- **Pass/Fail:** NOT RUN.
- **Tester:** NOT RUN (planned QA owner: Đức Hiếu).
- **Execution Date:** NOT RUN.
- **Evidence/Bug Link:** None; no evidence or bug recorded.

### P04-TC-03 - Overnight boarding on D+1 (date boundary)

- **Preconditions:** Fresh isolated DB; PA5 seed succeeded; `D` is known.
- **Steps:** Anonymous GET `/api/v1/trips?fromStopId=<Stop1>&toStopId=<Stop3>&boardingDate=<D+1>`.
- **Expected Result:** HTTP 200 with only Trip 504; boarding is 00:30 and alighting is 04:45 on D+1; the sales cutoff remains D 22:00 at Stop 0.
- **Actual Result:** NOT RUN.
- **Pass/Fail:** NOT RUN.
- **Tester:** NOT RUN (planned QA owner: Đức Hiếu).
- **Execution Date:** NOT RUN.
- **Evidence/Bug Link:** None; no evidence or bug recorded.

### P04-TC-04 - Reverse the Stop order (negative)

- **Preconditions:** Fresh isolated DB; PA5 seed succeeded; `D` is known.
- **Steps:** Anonymous GET `/api/v1/trips?fromStopId=<Stop3>&toStopId=<Stop0>&boardingDate=<D>`.
- **Expected Result:** HTTP 422 `INVALID_SEGMENT`; no Trip results are presented as a successful empty search.
- **Actual Result:** NOT RUN.
- **Pass/Fail:** NOT RUN.
- **Tester:** NOT RUN (planned QA owner: Đức Hiếu).
- **Execution Date:** NOT RUN.
- **Evidence/Bug Link:** None; no evidence or bug recorded.

## UC-P05 - View Trip Details

### P05-TC-01 - Complete daytime Trip details (normal)

- **Preconditions:** Fresh isolated DB; PA5 seed succeeded; current time is before Trip 501's cutoff.
- **Steps:** Anonymous GET `/api/v1/trips/21000000-0000-4000-8000-000000000501?fromStopId=<Stop0>&toStopId=<Stop3>`.
- **Expected Result:** HTTP 200; four ordered Stops and all planned times are shown; three consecutive fares total 225,000 VND; booking is allowed before cutoff.
- **Actual Result:** NOT RUN.
- **Pass/Fail:** NOT RUN.
- **Tester:** NOT RUN (planned QA owner: Đức Hiếu).
- **Execution Date:** NOT RUN.
- **Evidence/Bug Link:** None; no evidence or bug recorded.

### P05-TC-02 - Overnight selected Segment (date/cutoff boundary)

- **Preconditions:** Fresh isolated DB; PA5 seed succeeded; current time is before D 22:00.
- **Steps:** Anonymous GET Trip 504 details for Stop 1→3.
- **Expected Result:** HTTP 200; boarding is D+1 00:30, alighting is D+1 04:45, Segment fare is 185,000 VND and `bookingClosesAt` is D 22:00 (first Stop), not 30 minutes before the selected boarding time.
- **Actual Result:** NOT RUN.
- **Pass/Fail:** NOT RUN.
- **Tester:** NOT RUN (planned QA owner: Đức Hiếu).
- **Execution Date:** NOT RUN.
- **Evidence/Bug Link:** None; no evidence or bug recorded.

### P05-TC-03 - Reverse the selected Segment (negative)

- **Preconditions:** Fresh isolated DB; PA5 seed succeeded.
- **Steps:** Anonymous GET Trip 501 details with Stop 3 as `fromStopId` and Stop 0 as `toStopId`.
- **Expected Result:** HTTP 422 `INVALID_SEGMENT`; no selected Segment fare is returned.
- **Actual Result:** NOT RUN.
- **Pass/Fail:** NOT RUN.
- **Tester:** NOT RUN (planned QA owner: Đức Hiếu).
- **Execution Date:** NOT RUN.
- **Evidence/Bug Link:** None; no evidence or bug recorded.

### P05-TC-04 - Unknown Trip (exception)

- **Preconditions:** Fresh isolated DB; PA5 seed succeeded.
- **Steps:** Anonymous GET `/api/v1/trips/21000000-0000-4000-8000-000000009999?fromStopId=<Stop0>&toStopId=<Stop3>`.
- **Expected Result:** HTTP 404 `TRIP_NOT_FOUND`; no partial details are returned.
- **Actual Result:** NOT RUN.
- **Pass/Fail:** NOT RUN.
- **Tester:** NOT RUN (planned QA owner: Đức Hiếu).
- **Execution Date:** NOT RUN.
- **Evidence/Bug Link:** None; no evidence or bug recorded.

## UC-P07 - View Seat Availability

### P07-TC-01 - All four physical layouts (normal)

- **Preconditions:** Fresh isolated DB; PA5 seed succeeded; current time is before all cutoffs.
- **Steps:** Anonymous GET seat availability for Trips 501-504 on Stop 1→3.
- **Expected Result:** HTTP 200 for each; capacities are 29, 45, 16 and 34; each response uses its Vehicle's own layout ID and persisted physical-seat IDs; all 124 IDs are unique across Vehicles.
- **Actual Result:** NOT RUN.
- **Pass/Fail:** NOT RUN.
- **Tester:** NOT RUN (planned QA owner: Đức Hiếu).
- **Execution Date:** NOT RUN.
- **Evidence/Bug Link:** None; no evidence or bug recorded.

### P07-TC-02 - Adjacent Segment boundary

- **Preconditions:** Fresh isolated DB; PA5 seed succeeded; Trip 501 is before cutoff.
- **Steps:** GET availability for Trip 501 on Stop 0→1, then Stop 1→2.
- **Expected Result:** Both requests return HTTP 200; each includes the same Vehicle layout and every seat exactly once. Adjacent half-open Segments do not overlap; GET creates no hold.
- **Actual Result:** NOT RUN.
- **Pass/Fail:** NOT RUN.
- **Tester:** NOT RUN (planned QA owner: Đức Hiếu).
- **Execution Date:** NOT RUN.
- **Evidence/Bug Link:** None; no evidence or bug recorded.

### P07-TC-03 - Overnight first-Stop cutoff (exact boundary)

- **Preconditions:** PA5 seed is loaded in isolated PostgreSQL; booking clock can be controlled for this case.
- **Steps:** Request Trip 504 Stop 1→3 just before D 22:00, then exactly at D 22:00 Asia/Ho_Chi_Minh.
- **Expected Result:** Just-before request returns HTTP 200; equality returns HTTP 409 `TRIP_NOT_BOOKABLE`, despite boarding after midnight.
- **Actual Result:** NOT RUN (manual/runtime QA).
- **Pass/Fail:** NOT RUN.
- **Tester:** NOT RUN (planned QA owner: Đức Hiếu).
- **Execution Date:** NOT RUN.
- **Evidence/Bug Link:** None. Automated coverage is in [Pa5TripDemoIT.java](../../src/backend/src/test/java/vn/edu/team11/coach/trip/infrastructure/Pa5TripDemoIT.java); this is not manual QA evidence.

### P07-TC-04 - Reverse the Segment (negative)

- **Preconditions:** Fresh isolated DB; PA5 seed succeeded.
- **Steps:** GET Trip 501 seat availability with Stop 3 as `fromStopId` and Stop 0 as `toStopId`.
- **Expected Result:** HTTP 422 `INVALID_SEGMENT`; no seat map is returned.
- **Actual Result:** NOT RUN.
- **Pass/Fail:** NOT RUN.
- **Tester:** NOT RUN (planned QA owner: Đức Hiếu).
- **Execution Date:** NOT RUN.
- **Evidence/Bug Link:** None; no evidence or bug recorded.

## Demo Seed - database setup and integrity

### SEED-TC-01 - Seed counts and capacities (normal)

- **Preconditions:** New isolated PostgreSQL DB; Flyway V1-V4 succeeded; PA5 IDs absent.
- **Steps:** Run the seed once in one transaction; execute the read-only verification queries in the [seed guide](pa5-trip-demo-seed-guide.md).
- **Expected Result:** 1 Route, 4 Stops, 4 Vehicles, 124 PhysicalSeats, 4 Trips, 16 TripStops, 12 LegFares; capacities are 29/45/16/34; no Account, Booking, BookingSeat or SeatAllocation is created.
- **Actual Result:** NOT RUN.
- **Pass/Fail:** NOT RUN.
- **Tester:** NOT RUN (planned QA owner: Đức Hiếu).
- **Execution Date:** NOT RUN.
- **Evidence/Bug Link:** None; no evidence or bug recorded.

### SEED-TC-02 - Late seed failure (atomicity boundary)

- **Preconditions:** New isolated disposable DB after Flyway; use the integration-test setup that rejects insertion into `leg_fare`.
- **Steps:** Execute the complete seed in one transaction and force the final fare insert to fail.
- **Expected Result:** Transaction rolls back all earlier Route, Stop, Vehicle/seat, Schedule, Trip and TripStop inserts; no partial seed remains.
- **Actual Result:** NOT RUN (manual/runtime QA).
- **Pass/Fail:** NOT RUN.
- **Tester:** NOT RUN (planned QA owner: Đức Hiếu).
- **Execution Date:** NOT RUN.
- **Evidence/Bug Link:** None. Automated coverage is in [Pa5TripDemoIT.java](../../src/backend/src/test/java/vn/edu/team11/coach/trip/infrastructure/Pa5TripDemoIT.java); this is not manual QA evidence.

### SEED-TC-03 - Repeat seed without reset (negative)

- **Preconditions:** Isolated DB already contains the PA5 seed.
- **Steps:** Attempt to seed the same IDs a second time; do not clean or truncate data.
- **Expected Result:** Duplicate-key failure is surfaced; the transaction leaves the original seed unchanged and creates no partial second seed.
- **Actual Result:** NOT RUN.
- **Pass/Fail:** NOT RUN.
- **Tester:** NOT RUN (planned QA owner: Đức Hiếu).
- **Execution Date:** NOT RUN.
- **Evidence/Bug Link:** None; no evidence or bug recorded.

The eight automated PostgreSQL integration tests in `Pa5TripDemoIT` remain
unchanged. Automated Maven results do not change the NOT RUN status of the manual
QA cases above.
