> Status: Draft / Pending independent approval. Approver: none. Owner: WW-88 (module `booking`). Route family `/api/v1/trips` is shared with WW-87 (branch `WW-87-start-use`, `specs/WW-87-start-use/contracts/trip-start-api.md`): cross-story contract to confirm.

# Contract: end a trip (REST) and the trip read additions

Conventions: RFC 9457 `application/problem+json` with extension `code` (ADR 0016, `Problems`); 404 for unknown or other-organization ids (XD-14; the code/ADR discrepancy on 403 vs 404 is noted in `review-questions.md`); 409 for state-dependent refusals; 422 only `VALIDATION_FAILED`. Instants are ISO-8601 UTC.

## POST /api/v1/trips/{id}/end

Role `EMPLOYEE`. Body `{ "hubId": "<uuid>" }`. Optional header `Idempotency-Key` is **not** needed: the trip status is the idempotency (FR-010).

| Status | `code` | When |
| --- | --- | --- |
| 200 | – | Trip completed now, or already completed at the same hub (same body) |
| 401 | `UNAUTHENTICATED` | no session |
| 403 | `ACCESS_DENIED` | role is not EMPLOYEE, or the token's account is deactivated (the role gate gives it no authority; `end` takes no account lock, so no 409 `ACCOUNT_DEACTIVATED` here) |
| 404 | `TRIP_NOT_FOUND` | unknown id, another subject's trip, other organization, trip `STARTING` or `START_FAILED` |
| 404 | `HUB_NOT_FOUND` | well-formed UUID unknown, outside scope or another organization (identical body). Malformed (non-UUID) `hubId` returns `422 VALIDATION_FAILED` (consistent with `WW-29` and `WW-30`) |
| 409 | `HUB_FULL` | hub has no free place now. Trip unchanged except the extension |
| 409 | `TRIP_NOT_ACTIVE` | trip is `RECOVERED` |
| 409 | `TRIP_COMPLETED_AT_OTHER_HUB` | trip completed at a different hub than the one requested (Q88-2) |
| 409 | `VEHICLE_NOT_PLACEABLE` | vehicle has an inconsistent location state (should not happen); nothing changed; metric and log |
| 422 | `VALIDATION_FAILED` + `fields` | `hubId` missing or blank |
| 409 | `VEHICLE_BUSY` (existing code) | optimistic version conflict inside fleet (`VehicleBusyException`); nothing written; retry is safe. Existing mapping: `maintenance/adapter/web/TicketExceptionHandler.java:147-153` @ 07853fa (merge of WW-33 a797945 and WW-24 00954d9), status 409; booking maps the exception the same way |
| 503 | `BOOKING_BUSY` + `Retry-After: 1` | a lock wait timed out (SQLSTATE 55P03) or a deadlock was detected (40P01). **New code**, defined in branch `WW-30-booking`, `specs/WW-30-booking/plan.md`; nothing written; retry is safe |

Check order (first failure wins): auth, role → body validation (a missing `hubId`: 422, before the lookups) → trip (404) → hub (404) → status checks (409).

### 200 body

```json
{ "id": "…", "status": "COMPLETED", "vehicleId": "…", "vehicleIdentifier": "…",
  "endHub": { "id": "…", "name": "…" }, "actualEnd": "2026-12-14T10:20:00Z",
  "plannedEnd": "2026-12-14T10:00:00Z", "fullHubExtensionGrantedAt": null }
```

The body never exposes ledger or provider data (the release outcome of `requestRelease` is not shown). It does not say whether the vehicle went to maintenance (D-04: no consequence for the user).

### 409 `HUB_FULL` body (Problem Details extensions)

```json
{ "type": "…", "title": "Hub is full", "status": 409, "code": "HUB_FULL",
  "detail": "This hub has no free place. You have extra time to reach another hub.",
  "returnBy": "2026-12-14T10:25:00Z", "extensionGrantedNow": true,
  "alternatives": [ { "hubId": "…", "name": "…", "freePlaces": 2, "distanceMeters": 640 } ],
  "alternativesAsOf": "2026-12-14T10:09:30Z" }
```

- `returnBy` = `plannedEnd + grace + 15 min` (grace 10 min by default): the instant after which overtime blocks start, also when that instant is already in the past (P-2b, confirmed in PR #126/Q88-11). `extensionGrantedNow` is `false` on a later refusal; `returnBy` does not move.
- `alternatives`: FR-008 ordering, at most 3, `freePlaces > 0`. A stale read, not a reservation; the next end call decides again.
- The `409` is produced **after** the transaction committed the extension (the refusal is a value, not an exception).

### Steps inside the call (for implementers; the lock order is in `plan.md`)

1. Read the trip (unlocked) for `booking_id` and `vehicle_id` (immutable; 404 `TRIP_NOT_FOUND` if missing, other owner, other org, `STARTING`, or `START_FAILED`).
2. Hub in scope (`Hubs.find`, 404 `HUB_NOT_FOUND` if missing/other org — before status checks per Check order line 26).
3. Lock booking, then trip (`FOR UPDATE`); re-check status: `COMPLETED` → same hub: 200 stored result; other hub: 409. `RECOVERED` → 409. `IN_PROGRESS`/`OVERDUE` → continue.
4. Call `parkAtReturn(vehicleId, hubId, blockedSupplier)` ([contract](fleet-park-at-return.md)): locks the vehicle once (`HubVehicles.lockById` / `lockVehicle`), then under that vehicle lock evaluates `blocked = MaintenanceApi.hasUnresolvedBlockingTicket(vehicleId) OR latest telemetry has a blocking fault code` (`FaultCategories.forCode(code).blocking()`, unknown codes block; any age of reading; Q88-5 PO decision). No double vehicle lock.
6. `HUB_FULL`: set `full_hub_extension_at = now` only if null; commit; answer 409 (alternatives read after commit in a read-only transaction).
7. `PARKED` / `PARKED_IN_MAINTENANCE`: trip `COMPLETED`, `actual_end = now` (injected `Clock`), `end_hub_id`; `Settlement.onTripEnded` ([hand-off](ww118-handoff.md)) calls `Deposits.requestRelease(tripId, TRIP_ENDED)`, which inserts `DEPOSIT_RELEASE PENDING` when a hold exists (`NOTHING_HELD` is an anomaly: metric and alert, the return is not blocked); XD-22 shrinks only `quota_end` to `min(quota_end, actual_end)` while preserving `blocked_until`; commit; answer 200. After commit billing sends the release (not part of this contract) and the `VehicleWithdrawn(BLOCKED)` event, if any, triggers reassignment (WW-30).

## GET /api/v1/trips/{id}: fields added by WW-88

WW-87 owns the route, the `EMPLOYEE` role entry, the 404 `TRIP_NOT_FOUND` policy (unknown, other owner, other organization, `STARTING`, `START_FAILED`) and the base `TripView {id, bookingId, status, vehicleIdentifier, vehicleSwapped, startHubId, actualStart, plannedEnd, warnings[]}` (branch `WW-87-start-use`, `specs/WW-87-start-use/contracts/trip-lifecycle.md`). WW-88 adds:

| Field | Meaning |
| --- | --- |
| `returnBy` | see rules below; null when `COMPLETED` or `RECOVERED` |
| `actualEnd`, `endHubId` | set when `COMPLETED` |
| `warnings[]` (content) | `{code, at, returnBy}`; derived from the clock at read time; empty unless `IN_PROGRESS` |

Warning rules (pure function of `now`, `plannedEnd`, booked minutes, grace, extension flag):

| Code | Shown when | Notes |
| --- | --- | --- |
| `END_APPROACHING` | `plannedEnd − 5 min ≤ now < plannedEnd` and booked duration `> 15 min` | exactly 15 min: not shown (BR13 "longer than 15 minutes") |
| `RETURN_BY` | `now ≥ plannedEnd` | "return by HH:MM", `returnBy` = `plannedEnd + grace (+15 min when the extension was granted)` per ADR 0012 and PO decision Q88-1 in PR #126; independent QA must confirm the display time zone |
| `OVERTIME_RUNNING` | `now > returnBy` | informational; the amount is WW-118's. `at` is the reminder in force, `returnBy + ⌊(now − returnBy) / 15 min⌋ · 15 min`, so it changes every 15 minutes (Q88-9, PO decision PR #126); the client shows each `at` once |

Boundaries: exactly `plannedEnd − 5 min` shows the first warning; exactly `plannedEnd` shows the second; exactly `returnBy` shows no overtime warning (BR13 "end at exactly planned end plus grace: no charge").

Clients poll (30 s proposed); no push in the MVP (ADR 0012, ADR 0017). The grace is read through `organization.api` (today the constant `RuleDefaults.OVERTIME_GRACE`, 10 min); the 15-minute allowance has no constant yet: named constant in `booking.domain` until WW-23 provides one (shortcut, upgrade when the rule becomes per organization).

## Frontend (minimal; the dashboard is WW-89)

On the active-trip view created by WW-87: warning banner (`aria-live="polite"`, text not colour only), an "End trip" action with a hub selector from `GET /api/v1/hubs` (readable by EMPLOYEE), the full-hub message with the alternatives (each can be chosen as the next hub), and the completed confirmation. At most 3 screens from "end" to confirmation (SLO8 spirit). Playwright with axe (Jira design).

## Approval

Independent QA oracle approval remains pending. The Q88-1 time-zone oracle remains open; Q88-9 was decided in PR #126 (2026-12-17) and is implemented; the published decisions for Q88-1's warning value, Q88-5, and XD-22 are recorded above and in `decisions.md`.
