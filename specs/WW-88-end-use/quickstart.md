> Status: Draft / Pending independent approval. Approver: none. How a reviewer validates WW-88 end to end **once implemented**. Nothing below has been run.

# Quickstart: validate "End a trip at a hub"

Prerequisites: stack with WW-105, WW-30, WW-87 and WW-88 on a composed branch; synthetic data with two hubs of one organization (hub A capacity 2 holding 1 vehicle, hub B capacity 1 holding 1 vehicle), one employee with a trip in progress on vehicle V1, a second employee with a trip on V2, and a second organization with its own hub. Provider: the Stripe stub of WW-87 (no real credentials).

1. **Valid return (AC1).** As the owner, `POST /api/v1/trips/{trip1}/end {hubA}`. Expect 200 `COMPLETED`; `GET /api/v1/vehicles/{V1}` shows state `AVAILABLE` and current hub A; hub A occupancy 2 of 2; one `DEPOSIT_RELEASE` row `PENDING` (via `requestRelease`), then `SUCCEEDED` after the worker runs.
2. **Blocking issue (AC1).** Repeat with a vehicle that has an open blocking ticket: vehicle ends in `MAINTENANCE` at the hub; with a cosmetic ticket it is `AVAILABLE`; its future bookings are moved to another vehicle.
3. **Full hub (AC2).** `POST .../end {hubB}` for trip 2: expect 409 `HUB_FULL`, `returnBy = plannedEnd + 25 min`, `extensionGrantedNow: true`, alternatives listing hub A or others with space, trip still `IN_PROGRESS`. Repeat: `extensionGrantedNow: false`, same `returnBy`.
4. **Last place (AC3).** With one free place, send two end requests from two trips at the same time (script or the concurrency test): exactly one 200, one 409; occupancy equals capacity.
5. **Wrong hub (AC4).** End at an unknown id and at the other organization's hub: identical 404 `HUB_NOT_FOUND`; trip, vehicle and ledger unchanged.
6. **Twice (AC5).** Repeat the call of step 1: 200 with the same body; still one release row. Repeat with another hub: 409 `TRIP_COMPLETED_AT_OTHER_HUB`.
7. **Provider failure.** Make the stub refuse or time out the cancellation: the end call is still 200 and fast; the ledger row stays `PENDING` and is retried; when the stub recovers the release succeeds once. Restart the application in between: the pending release is still sent once.
8. **Warnings (AC6).** With the test clock, read `GET /trips/{id}` at planned end −5 min (booking above 15 min: warning), at the planned end (return-by warning), at the end of the grace (no overtime yet), one minute later (overtime running). Booking of 15 minutes: no first warning.
9. **Capacity change.** Lower the rule capacity of a hub to its occupancy while a return is pending: either the return fits and the change is refused, or the change commits and the return is `HUB_FULL`.
10. **UI.** Playwright journey with axe: warning banner, end action, full-hub panel, completed confirmation; keyboard only.

Checks to run in the repository: `make test`, `make integration`, `make frontend-build`, `make verify`. Expected: all pass, plus the new `@REQ_WW-88` scenarios. (Docs: `make docs-build` only if it needs no network installs.)
