# PA5 CTMS-21 Demo Seed, Reset and Verification

Use only a new, isolated, disposable PostgreSQL database after the application has
applied Flyway V1-V4. The seed contains synthetic schedules, fares, vehicle labels
and seat identities, plus real public terminal names/addresses. It does not create
Accounts, Bookings, Payments or Tickets.

## Preconditions and seeding

1. Select and verify a dedicated demo database; do not use production, a shared
   team database, or a development database containing Booking data.
2. Start the backend against that empty database once so Flyway applies V1-V4.
   Confirm the migration history before seeding.
3. Confirm the PA5 IDs in
   [the manifest](pa5-trip-demo-manifest.md) are not already present.
4. Execute the entire seed in one transaction. `psql -1` makes the whole file
   atomic; `ON_ERROR_STOP` ensures a SQL error makes the command fail and roll back.

From the repository root, with `psql` installed and an isolated connection string:

```powershell
psql -X -v ON_ERROR_STOP=1 -1 -d "<ISOLATED_DEMO_DATABASE_URL>" -f "src/backend/src/test/resources/fixtures/pa5_trip_demo.sql"
```

Do not add this file to Flyway or run it against a database shared with PA4/Booking.
It intentionally does not use upserts: duplicate IDs indicate the target is not a
fresh database and should be investigated, not overwritten.

## Read-only verification

The fresh database must have the following counts after seeding:

```sql
SELECT
  (SELECT count(*) FROM route WHERE route_id = '21000000-0000-4000-8000-000000000001') AS routes,
  (SELECT count(*) FROM route_stop WHERE route_id = '21000000-0000-4000-8000-000000000001') AS route_stops,
  (SELECT count(*) FROM vehicle WHERE vehicle_id BETWEEN
      '21000000-0000-4000-8000-000000000201' AND '21000000-0000-4000-8000-000000000204') AS vehicles,
  (SELECT count(*) FROM trip WHERE trip_id BETWEEN
      '21000000-0000-4000-8000-000000000501' AND '21000000-0000-4000-8000-000000000504') AS trips,
  (SELECT count(*) FROM physical_seat WHERE vehicle_id IN (
      '21000000-0000-4000-8000-000000000201', '21000000-0000-4000-8000-000000000202',
      '21000000-0000-4000-8000-000000000203', '21000000-0000-4000-8000-000000000204')) AS physical_seats,
  (SELECT count(*) FROM leg_fare WHERE trip_id BETWEEN
      '21000000-0000-4000-8000-000000000501' AND '21000000-0000-4000-8000-000000000504') AS leg_fares,
  (SELECT count(*) FROM booking) AS bookings,
  (SELECT count(*) FROM booking_seat) AS booking_seats,
  (SELECT count(*) FROM seat_allocation) AS allocations,
  (SELECT count(*) FROM identity_account) AS accounts;
```

Expected: `1, 4, 4, 4, 124, 12, 0, 0, 0, 0`. Capacity by vehicle should be
29, 45, 16, 34; each capacity must equal its `physical_seat` count. Stop order is
0..3, every Trip has four chronological `trip_stop` rows and three consecutive
fare rows, and all four Trips use tomorrow in `Asia/Ho_Chi_Minh` as their first-stop
departure date. See the integration tests for those structural assertions and
public GET checks.

Use public GET `/api/v1/stops`, `/api/v1/trips`, `/api/v1/trips/{tripId}` and
`/api/v1/trips/{tripId}/seat-availability` for the end-to-end read-only checks in
the [QA scenarios](pa5-trip-demo-qa.md). Public GETs must leave account/booking/
allocation counts unchanged.

## Reset

There is no row-level reset script. To reset, dispose of only the dedicated
disposable database/container chosen for this seed, recreate a new isolated DB,
apply Flyway again, verify it is empty, and reseed once. Have the database owner
confirm the target before disposing it. Do not truncate tables, drop schemas, use
`docker compose down -v`, or run cleanup against a shared environment.

The date is evaluated at seed time and does not roll forward on later days. Recreate
and reseed a fresh isolated database when a new D is needed.
