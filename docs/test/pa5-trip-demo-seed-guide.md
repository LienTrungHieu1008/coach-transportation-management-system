# PA5 CTMS-21 Demo Seed, Reset and Verification

Use only a new, isolated, disposable PostgreSQL database after the application has
applied Flyway V1-V4. The seed contains synthetic schedules, fares, vehicle labels
and seat identities, plus real public terminal names/addresses. It does not create
Accounts, Bookings, Payments or Tickets.

## Reproducible Docker workflow

The commands in this section run from the repository root and use
`compose.test.yaml`. The required starting state is a **fresh Compose project with
no existing `db-test` container**. Its PostgreSQL data directory is a container
`tmpfs`; it does not use the development database or its volume. `docker compose
up` alone is not proof that the database is empty because Compose can reuse an
existing container. The commands therefore stop before `up` when the selected
project already has `db-test`. Inspect that environment and its owner; either
resume it without seeding, choose new project/container names, or use the guarded
reset only after the owner confirms it is disposable.

The combined fixture workflow is **only for a fresh, isolated, disposable test
database**. Never run any fixture in this guide against production, a shared
database, a pre-populated PA4/Booking database, or a database containing data that
must be retained. The combined workflow is the supported way to create PA4,
Booking and PA5 data together from empty state; it is not permission to append PA5
to an existing environment.

The verified combined fixture order is:

1. `identity_accounts.sql`
2. `trip_demo_runtime.sql`
3. `booking_availability_runtime.sql`
4. `pa5_trip_demo.sql`

The application remains connected while the fixtures are loaded, but Booking
expiry cleanup is disabled so it cannot change the runtime Booking fixture. The
four `-f` arguments are passed to one `psql -1` process: any SQL/file error stops
the command and rolls back all four fixtures.

### Windows PowerShell

Docker Desktop must be running. These commands need no JDK or `psql` installation
on the host. Change `$pa5Port` if loopback port 18081 is already in use.

```powershell
$pa5Project = 'team11-ctms21-pa5-seed'
$pa5ApiContainer = 'team11-ctms21-pa5-api'
$pa5Port = 18081
$pa5Compose = @('-p', $pa5Project, '-f', 'compose.test.yaml')

# 1. Refuse to reuse an existing database or API container. Do not reset either
# one until its owner has confirmed that it is disposable.
$existingDb = docker compose @pa5Compose ps -a -q db-test
if ($LASTEXITCODE -ne 0) { throw 'Failed to inspect the selected Compose project' }
if ($existingDb) {
  throw "Existing db-test found for $pa5Project; inspect it or choose new names"
}
docker container inspect $pa5ApiContainer *> $null
if ($LASTEXITCODE -eq 0) {
  throw "Existing API container $pa5ApiContainer found; inspect it or choose a new name"
}

# With no existing db-test container, start a fresh isolated PostgreSQL 16 DB.
docker compose @pa5Compose up -d --wait db-test
if ($LASTEXITCODE -ne 0) { throw 'Failed to start the isolated database' }

# 2. Start the application. A successful health response means Flyway V1-V4 ran.
docker compose @pa5Compose run -d --rm --name $pa5ApiContainer `
  -p "127.0.0.1:${pa5Port}:8080" `
  -e BOOKING_EXPIRY_CLEANUP_ENABLED=false `
  backend-test sh ./mvnw -B -ntp -DskipTests spring-boot:run
if ($LASTEXITCODE -ne 0) { throw 'Failed to start the migration application' }

$pa5Health = $null
for ($attempt = 1; $attempt -le 90; $attempt++) {
  try {
    $pa5Health = Invoke-RestMethod "http://127.0.0.1:$pa5Port/api/health"
    if ($pa5Health.status -eq 'UP') { break }
  } catch { }
  Start-Sleep -Seconds 2
}
if ($pa5Health.status -ne 'UP') {
  docker logs $pa5ApiContainer
  throw 'Backend did not become healthy; fixtures were not loaded'
}

# Require exactly successful Flyway V1-V4 before copying any fixture. Division by
# zero makes psql fail if a version is missing, unsuccessful or unexpected.
# These credentials are the fixed test-only values from compose.test.yaml.
docker compose @pa5Compose exec -T db-test psql -X -v ON_ERROR_STOP=1 `
  -U team11_test -d team11_test `
  -c "SELECT 1 / CASE WHEN count(*) = 4 AND bool_and(success) AND array_agg(version::text ORDER BY installed_rank) = ARRAY['1','2','3','4'] THEN 1 ELSE 0 END AS v1_v4_verified FROM flyway_schema_history;"
if ($LASTEXITCODE -ne 0) { throw 'Required successful Flyway V1-V4 not present; do not seed' }

# 3. Copy exactly the four combined fixtures into the isolated DB container.
$pa5Fixtures = @(
  'identity_accounts.sql',
  'trip_demo_runtime.sql',
  'booking_availability_runtime.sql',
  'pa5_trip_demo.sql'
)
foreach ($fixture in $pa5Fixtures) {
  docker compose @pa5Compose cp `
    "src/backend/src/test/resources/fixtures/$fixture" "db-test:/tmp/$fixture"
  if ($LASTEXITCODE -ne 0) { throw "Failed to copy $fixture" }
}

# Load all four files atomically, in the verified order.
docker compose @pa5Compose exec -T db-test psql -X -v ON_ERROR_STOP=1 -1 `
  -U team11_test -d team11_test `
  -f /tmp/identity_accounts.sql -f /tmp/trip_demo_runtime.sql `
  -f /tmp/booking_availability_runtime.sql -f /tmp/pa5_trip_demo.sql
if ($LASTEXITCODE -ne 0) { throw 'Atomic combined fixture load failed and rolled back' }
```

Verify the combined load with read-only queries:

```powershell
$pa5VerificationSql = @'
SELECT
  (SELECT count(*) FROM route WHERE route_id = '21000000-0000-4000-8000-000000000001') AS pa5_routes,
  (SELECT count(*) FROM route_stop WHERE route_id = '21000000-0000-4000-8000-000000000001') AS pa5_route_stops,
  (SELECT count(*) FROM vehicle WHERE vehicle_id BETWEEN '21000000-0000-4000-8000-000000000201' AND '21000000-0000-4000-8000-000000000204') AS pa5_vehicles,
  (SELECT count(*) FROM physical_seat WHERE vehicle_id BETWEEN '21000000-0000-4000-8000-000000000201' AND '21000000-0000-4000-8000-000000000204') AS pa5_physical_seats,
  (SELECT count(*) FROM trip WHERE trip_id BETWEEN '21000000-0000-4000-8000-000000000501' AND '21000000-0000-4000-8000-000000000504') AS pa5_trips,
  (SELECT count(*) FROM trip_stop WHERE trip_id BETWEEN '21000000-0000-4000-8000-000000000501' AND '21000000-0000-4000-8000-000000000504') AS pa5_trip_stops,
  (SELECT count(*) FROM leg_fare WHERE trip_id BETWEEN '21000000-0000-4000-8000-000000000501' AND '21000000-0000-4000-8000-000000000504') AS pa5_leg_fares,
  (SELECT count(*) FROM identity_account) AS accounts,
  (SELECT count(*) FROM booking) AS bookings,
  (SELECT count(*) FROM booking_seat) AS booking_seats,
  (SELECT count(*) FROM seat_allocation) AS allocations;

SELECT v.vehicle_id, v.capacity, count(ps.physical_seat_id) AS physical_seats
FROM vehicle v JOIN physical_seat ps USING (vehicle_id)
WHERE v.vehicle_id BETWEEN '21000000-0000-4000-8000-000000000201' AND '21000000-0000-4000-8000-000000000204'
GROUP BY v.vehicle_id, v.capacity ORDER BY v.vehicle_id;
'@
$pa5VerificationSql | docker compose @pa5Compose exec -T db-test `
  psql -X -v ON_ERROR_STOP=1 -U team11_test -d team11_test
if ($LASTEXITCODE -ne 0) { throw 'Seed verification failed' }
```

The first result must be `1, 4, 4, 124, 4, 16, 12, 2, 5, 5, 5`.
The capacity rows must be `29/29`, `45/45`, `16/16`, `34/34` in Vehicle ID
order. The Account and Booking-family counts come from the first three fixtures;
the PA5 fixture still creates none of those rows.

Reset only this isolated environment, and only after its owner confirms it is
disposable. The explicit confirmation value, container name and Compose project
prevent an automatic or accidental cleanup. `down` removes the database container
and therefore its `tmpfs` data; do not add `-v` and do not remove any development
volume.

```powershell
$pa5ResetConfirmed = Read-Host "Type CONFIRMED_DISPOSABLE to destroy $pa5Project"
if ($pa5ResetConfirmed -ne 'CONFIRMED_DISPOSABLE') {
  throw 'Reset cancelled; no container was removed'
}
docker container inspect $pa5ApiContainer *> $null
if ($LASTEXITCODE -eq 0) { docker container rm --force $pa5ApiContainer }
docker compose @pa5Compose down --remove-orphans
if ($LASTEXITCODE -ne 0) { throw 'Failed to reset the isolated PA5 environment' }
```

### Bash and Git Bash on Windows

The Bash blocks below were syntax-checked but were not executed end to end in Git
Bash. On Linux/macOS Bash, omit the `MSYS_NO_PATHCONV` line. Git Bash on Windows may
rewrite container paths such as `/tmp/pa5_trip_demo.sql` into host Windows paths
before Docker receives them. `MSYS_NO_PATHCONV=1` disables that argument rewriting
for these Docker commands; it does not change paths inside the container.

```bash
set -euo pipefail

export PA5_PROJECT=team11-ctms21-pa5-seed
export PA5_API_CONTAINER=team11-ctms21-pa5-api
export PA5_PORT=18081
export MSYS_NO_PATHCONV=1 # Git Bash on Windows only

# 1. Refuse to reuse an existing DB/API container. Inspect it or choose new names;
# do not reset it until its owner confirms it is disposable.
existing_db="$(docker compose -p "$PA5_PROJECT" -f compose.test.yaml ps -a -q db-test)"
if [[ -n "$existing_db" ]]; then
  echo "Existing db-test found for $PA5_PROJECT; inspect it or choose new names" >&2
  exit 1
fi
if docker container inspect "$PA5_API_CONTAINER" >/dev/null 2>&1; then
  echo "Existing API container $PA5_API_CONTAINER found; inspect it or choose a new name" >&2
  exit 1
fi

# With no existing db-test container, start a fresh isolated PostgreSQL 16 DB.
docker compose -p "$PA5_PROJECT" -f compose.test.yaml up -d --wait db-test

# 2. Start the application and wait for Flyway V1-V4 plus health.
docker compose -p "$PA5_PROJECT" -f compose.test.yaml run -d --rm \
  --name "$PA5_API_CONTAINER" -p "127.0.0.1:$PA5_PORT:8080" \
  -e BOOKING_EXPIRY_CLEANUP_ENABLED=false \
  backend-test sh ./mvnw -B -ntp -DskipTests spring-boot:run
curl --fail --silent --show-error --retry 90 --retry-connrefused --retry-delay 2 \
  "http://127.0.0.1:$PA5_PORT/api/health"

docker compose -p "$PA5_PROJECT" -f compose.test.yaml exec -T db-test \
  psql -X -v ON_ERROR_STOP=1 -U team11_test -d team11_test \
  -c "SELECT 1 / CASE WHEN count(*) = 4 AND bool_and(success) AND array_agg(version::text ORDER BY installed_rank) = ARRAY['1','2','3','4'] THEN 1 ELSE 0 END AS v1_v4_verified FROM flyway_schema_history;"

# 3. Copy and load the verified combined fixture set atomically.
for fixture in identity_accounts.sql trip_demo_runtime.sql \
  booking_availability_runtime.sql pa5_trip_demo.sql; do
  docker compose -p "$PA5_PROJECT" -f compose.test.yaml cp \
    "src/backend/src/test/resources/fixtures/$fixture" "db-test:/tmp/$fixture"
done

docker compose -p "$PA5_PROJECT" -f compose.test.yaml exec -T db-test \
  psql -X -v ON_ERROR_STOP=1 -1 -U team11_test -d team11_test \
  -f /tmp/identity_accounts.sql -f /tmp/trip_demo_runtime.sql \
  -f /tmp/booking_availability_runtime.sql -f /tmp/pa5_trip_demo.sql
```

Run the same two read-only SQL statements from the PowerShell verification block:

```bash
docker compose -p "$PA5_PROJECT" -f compose.test.yaml exec -T db-test \
  psql -X -v ON_ERROR_STOP=1 -U team11_test -d team11_test <<'SQL'
SELECT
  (SELECT count(*) FROM route WHERE route_id = '21000000-0000-4000-8000-000000000001'),
  (SELECT count(*) FROM route_stop WHERE route_id = '21000000-0000-4000-8000-000000000001'),
  (SELECT count(*) FROM vehicle WHERE vehicle_id BETWEEN '21000000-0000-4000-8000-000000000201' AND '21000000-0000-4000-8000-000000000204'),
  (SELECT count(*) FROM physical_seat WHERE vehicle_id BETWEEN '21000000-0000-4000-8000-000000000201' AND '21000000-0000-4000-8000-000000000204'),
  (SELECT count(*) FROM trip WHERE trip_id BETWEEN '21000000-0000-4000-8000-000000000501' AND '21000000-0000-4000-8000-000000000504'),
  (SELECT count(*) FROM trip_stop WHERE trip_id BETWEEN '21000000-0000-4000-8000-000000000501' AND '21000000-0000-4000-8000-000000000504'),
  (SELECT count(*) FROM leg_fare WHERE trip_id BETWEEN '21000000-0000-4000-8000-000000000501' AND '21000000-0000-4000-8000-000000000504'),
  (SELECT count(*) FROM identity_account), (SELECT count(*) FROM booking),
  (SELECT count(*) FROM booking_seat), (SELECT count(*) FROM seat_allocation);
SELECT v.vehicle_id, v.capacity, count(ps.physical_seat_id)
FROM vehicle v JOIN physical_seat ps USING (vehicle_id)
WHERE v.vehicle_id BETWEEN '21000000-0000-4000-8000-000000000201' AND '21000000-0000-4000-8000-000000000204'
GROUP BY v.vehicle_id, v.capacity ORDER BY v.vehicle_id;
SQL
```

Expected results and safety limits are identical to the PowerShell workflow.
Reset the named isolated environment only after its owner confirms it is
disposable. The confirmation guard prevents automatic cleanup:

```bash
read -r -p "Type CONFIRMED_DISPOSABLE to destroy $PA5_PROJECT: " PA5_RESET_CONFIRMED
if [[ "$PA5_RESET_CONFIRMED" != 'CONFIRMED_DISPOSABLE' ]]; then
  echo 'Reset cancelled; no container was removed' >&2
  exit 1
fi
if docker container inspect "$PA5_API_CONTAINER" >/dev/null 2>&1; then
  docker container rm --force "$PA5_API_CONTAINER"
fi
docker compose -p "$PA5_PROJECT" -f compose.test.yaml down --remove-orphans
unset MSYS_NO_PATHCONV # Git Bash on Windows only
```

## Preconditions and seeding

1. Select and verify a fresh, empty, dedicated demo database; do not use
   production, a shared team database, or any pre-populated database. For the
   Docker workflow, an existing `db-test` container means freshness is not proven.
2. Start the backend against that empty database once so Flyway applies V1-V4.
   Confirm the migration history before seeding.
3. Confirm the PA5 IDs in
   [the manifest](pa5-trip-demo-manifest.md) are not already present.
4. Execute the entire seed in one transaction. `psql -1` makes the whole file
   atomic; `ON_ERROR_STOP` ensures a SQL error makes the command fail and roll back.

For a PA5-only database instead of the combined Docker workflow, run from the
repository root with `psql` installed and an isolated connection string:

```powershell
psql -X -v ON_ERROR_STOP=1 -1 -d "<ISOLATED_DEMO_DATABASE_URL>" -f "src/backend/src/test/resources/fixtures/pa5_trip_demo.sql"
```

Do not add this file to Flyway. The PA5-only command is for an empty isolated DB;
the documented four-file combined workflow is also allowed on an empty isolated
DB. Neither workflow may be used to append to an existing PA4/Booking environment.
The seed intentionally does not use upserts: duplicate IDs indicate the target is
not fresh and should be investigated, not overwritten.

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

For the PA5-only workflow, expected: `1, 4, 4, 4, 124, 12, 0, 0, 0, 0`.
For the combined Docker workflow, the final four values are `5, 5, 5, 2` because
the earlier Booking/Account fixtures are present. Capacity by vehicle should be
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
