# PR #34 description update

## Scope

Integrates UC-A02 Route/Stop management with main `6c2680d9f41d60c67ea9bfac8a422cf5b5a9a935` from A02 `2d6e0ef64bcd681ad47ea4cb3265fdac76b97e59`.

## Approved decisions

The maintainer approved BR-A02-03 and V7 in review 6314876789. A Stop becomes permanently used when it enters a RouteStop, even without a Trip. Historically used Stops may change active status, but name/address changes and deletion are rejected. `V7__route_stop_management.sql` is unchanged.

## Integration

A02 is available at `#admin-routes` from the shared Administrator navigation under `RouteGuard`. The page uses the common session and CSRF API client. `SecurityConfiguration` grants all A02 Administrator endpoints to `ROLE_ADMINISTRATOR` while retaining registration, login, logout, public GET, and CSRF rules. Snapshot cleanup is limited to dedicated A02 test schemas and rejects unrelated rows.

## Regression coverage transition

V7 PostgreSQL constraints reject missing or malformed RouteStop configurations that older repository/TripQueryPort tests could inject. `TripDetailsPolicyTest` and `TripSearchPolicyTest` retain defensive domain coverage, which is not fully equivalent to the former integration coverage, especially exception-code mapping. Production query implementations are unchanged and constraints were not weakened.

## Verification and QA

Local clean verify on Java 21 / PostgreSQL 16 passed Surefire 375 and Failsafe 404 tests, with zero failures/errors/skips. Frontend lint, typecheck, 102 tests and build passed on Node 24.13.0; `.nvmrc` pins 24.19.0. An isolated runtime HTTP session verified Administrator login/session restoration, Stop and Route creation with ordered membership, historical Stop rename/delete rejection, Stop retirement, missing/invalid CSRF rejection, Passenger denial, public Stop access and logout invalidation. No real Staff session was exercised. Browser UI QA was not executed because the browser host was unavailable. See `pa/PA5/CTMS-23-A02-HANDOFF.md` for exact evidence and reproduction steps. GitHub CI must run after the reviewed changes are committed and pushed; no remote CI result is claimed here.

## Reviewer response summary

- Synced with main without history rewriting and resolved security, frontend and snapshot fixture conflicts.
- Preserved approved Stop history policy and V7.
- Added Administrator navigation, real-session HTTP regression and isolated fixture cleanup.
- Request review of the integrated diff and the GitHub CI result after publication.
