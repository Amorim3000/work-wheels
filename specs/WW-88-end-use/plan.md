> Status: Draft / Pending independent approval. Approver: none. The plan needs approval together with the spec (QA Manual §2.3).

# Implementation Plan: WW-88 — End a trip at a hub

## Summary

Add the return side of the trip inside the `booking` module, one new operation in `fleet.api` (`parkAtReturn`), and one call into billing. Reuse, do not rebuild: `HubCapacity.admitVehicle` and `Hubs` (WW-105), `MaintenanceApi.hasUnresolvedBlockingTicket`, `LatestTelemetryQuery` and `FaultCategories`, the trip and ledger tables of WW-87, `reassignBooking` of WW-30.

## Technical context

Java 21, Spring Boot 4, PostgreSQL 18 (Testcontainers `postgres:18-alpine`), Flyway, Cucumber 8, jqwik, PIT, Playwright + axe. Verified refs are on the merge of `WW-33-relocate-vehicles` a797945 and `WW-24-department-usage` 00954d9 (07853fa; carries WW-105 code); none of this is on `main` 20e7711 (only `fleet`, `telemetry` and identity are). Domain code has no Spring/JPA; modules talk through `api` only.

## Constitution check (`.specify/memory/constitution.md`)

| Principle | Result |
| --- | --- |
| 1 QA process: Gherkin AC, unit tests for domain, integration for adapters | Planned; oracles by an independent designer |
| 2 Domain isolation, `api` only | Pass. Tension: Table 4.4 does not list booking → maintenance / telemetry (Q88-8); existing code contracts already require it |
| 3 Scope: only what is requested | Pass. Overtime, recovery, dashboard, KPIs excluded |
| 4 Tests independent of implementation | Oracles from the Product Specification, not from code |
| 5 No secrets | Pass; provider data stays in billing |

## Module layout

```text
booking/api       TripLifecycle, TripReads (texts in WW-87), CompletedTrips   (WW-88 implements)
booking/domain    Trip (end rules), ReturnTiming (warnings, returnBy), NearestHubs (ordering),
                  BlockedDecision (pure)                              no framework imports
booking/application  EndTripService (transaction), TripWarnings, AlternativesQuery
booking/adapter/web  TripController (end, read additions), Problem mappings
booking/adapter/persistence  trip repository additions (conditional updates)
fleet/api         VehicleHubs.parkAtReturn, ReturnResult             (interface owner: fleet)
fleet/application VehiclePlacementService.parkAtReturn on assignHub  (WW-88 implements)
billing/api       Settlement.onTripEnded -> Deposits.requestRelease (WW-87 module; WW-88 calls, WW-118 extends)
frontend          active-trip view: warnings banner, end action, full-hub panel
```

## Data model summary

WW-88 adds **no migration**: the return columns, the FK and the two CHECKs are requested from WW-87's `trip_and_ledger` migration (to confirm). Merge order: WW-30's first PR (any `booking..` class fails ArchUnit until both ports exist), then WW-29, WW-31, WW-87, then WW-88. Details in `data-model.md`.

## The end transaction

```text
(before the transaction: tenant scope bound; trip read unlocked for booking_id, vehicle_id)
1 booking   FOR UPDATE            (XD-17: booking before trip)
2 trip      FOR UPDATE            re-read status
3 vehicle   FOR NO KEY UPDATE     via fleet (FleetApi.findByIdForUpdate / parkAtReturn)
4 reads under the vehicle lock    hasUnresolvedBlockingTicket, latest telemetry (no lock, no advisory lock)
5 hub       FOR UPDATE            inside HubCapacity.admitVehicle
6 writes    vehicle (hub, state, history), trip, booking range (if XD-22)
7 ledger_entry insert (last)      Settlement.onTripEnded -> Deposits.requestRelease(tripId, TRIP_ENDED); no Stripe call
commit; then: VehicleWithdrawn(BLOCKED) -> WW-30 reassignBooking (own tx, no lock held), release to provider (billing, no tx)
```

- **Difference from the XD-17 text (PR #102, "End trip: trip → vehicle → hub")**: the end also writes the booking range and the ledger, so the order is `booking → trip → vehicle → hub → ledger_entry` (Global order: `account (SHARE for the acting user, UPDATE for admin) -> membership -> organization (SHARE inside lockQuota, UPDATE for allocation or capacity) -> department (UPDATE) -> maintenance advisory lock -> ticket -> booking -> trip -> vehicle (FOR NO KEY UPDATE) -> hub (FOR UPDATE) -> ledger_entry`; rows of one type ascending by id; `lockQuota` never after a booking, trip, vehicle or hub lock.). `ledger_entry` is the last lock. Booking is locked first because the booking id is immutable on the trip, so the unlocked read is safe. Request to the register editor and Afonso: update the XD-17 row.
- Account lock: none (see spec "Security").
- Scope: bound before the transaction begins (`TenantTransactionManager` reads the scope at `begin`). `MaintenanceApi` and `FleetApi.findById*` open a system scope: inside this transaction the scope already bound wins, so they must not be used to widen it (rule: no cross-organization read through them; the trip's organization equals the caller's).
- Isolation: READ COMMITTED (default). Correctness comes from row locks and conditional updates, not from isolation level.
- `HUB_FULL` path: same transaction up to step 5; then only `UPDATE trip SET full_hub_extension_at = :now WHERE id = :id AND full_hub_extension_at IS NULL`, commit, then read alternatives in a separate read-only transaction.
- Reassignment of future bookings never runs inside this transaction (it locks booking → vehicles and would invert the order); it starts after commit with no booking, trip or vehicle lock held.
- Lock waits: `SET LOCAL lock_timeout` and the mapping of 55P03 / 40P01 to 503 `BOOKING_BUSY` are new code, defined by WW-30's plan.
- Why no deadlock with neighbours: hub capacity change `organization → hub`; relocation `advisory → ticket → vehicle (→ hub)`; ticket `advisory → vehicle → ticket`; start trip `account → booking → trip → vehicle` (no hub). A return never takes organization or advisory locks, and nothing that holds a hub lock waits for a vehicle, booking or trip. The "hub UPDATE" is the sink of every path. Evidence must come from per-operation concurrency tests (XD-17 itself says so).

## Failure behaviour

| Failure | Result |
| --- | --- |
| Crash or exception before commit | full rollback; trip still active; user retries |
| `HUB_FULL` | committed extension, 409; retry is safe and does not extend again |
| Provider down | no effect on the end; release `PENDING`, retried by billing's reconciler (WW-87) |
| Lost 200 | repeat returns 200 with the stored result |
| `Settlement.onTripEnded` technical failure | whole return rolls back; retry safe |
| `requestRelease` returns `NOTHING_HELD` | return succeeds; anomaly metric and alert |
| Optimistic conflict in fleet (`VehicleBusyException`) | 409 `VEHICLE_BUSY`, nothing written, retry safe |
| Lock wait timeout or deadlock | 503 `BOOKING_BUSY`, `Retry-After: 1`, nothing written |
| Lost `VehicleWithdrawn(BLOCKED)` | WW-30 sweep reassigns at its next tick or at start |
| Restart | nothing is held in memory; extension, completion and `PENDING` release are rows |

## Observability

Per-route latency from `http.server.requests{uri=…}` (`workwheels.api.requests` has no `uri` tag). New meters (proposals, no subject, booking, trip or organization tags, XD-18): `workwheels.trip.end{outcome=COMPLETED|HUB_FULL|HUB_NOT_FOUND|ALREADY_COMPLETED|NOT_ACTIVE|NOT_PLACEABLE}`; `workwheels.trip.end.to_maintenance` counter; no own meter for `NOTHING_HELD`: the anomaly is counted by the metric of WW-87's `Settlement.onTripEnded` (`workwheels.billing.release.nothing_held`) (alert if above 0); lock wait timing is measured in the load run, not as a meter.

## Security

Role EMPLOYEE (entry in `SecurityConfiguration`, Francisco); ownership by `subject`; 404 for other organizations; RLS on trip and ledger tables (created by WW-87); no card data; no provider call under a lock; logs carry trip id only at debug level, no names.

## Rollout and implementation order

Position: build order WW-30 (first PR) → WW-29, WW-31, WW-87 → WW-88 → WW-118. Dependency heads: WW-105 `88539de` (PR #109), WW-33 `a797945` (composed 07853fa), WW-24 `00954d9`, PR #80 `a1670bd`, PR #102 `c1d6ae5`. Slices: (1) `parkAtReturn` in fleet with contract tests; (2) domain functions; (3) end transaction without billing, with a fake `Settlement`; (4) `Settlement` release request; (5) warnings and trip read; (6) hand-off hooks; (7) UI; (8) concurrency, restart and failure suites.

## Risks

| Risk | Mitigation |
| --- | --- |
| Dependencies not on `main`; integration base never merged | develop on a local composed branch; rebase after Francisco's stack merges (XD-20) |
| Hand-off with WW-118 not agreed (Jira WW-88/WW-118 scope, P-1) | `contracts/ww118-handoff.md`; WW-88 ships release only |
| `parkAtReturn` shape not agreed (Q88-7) | contract first, fake in tests |
| Return held up by a long lock on the hub row | locks are short; measure hold time; no provider call inside |
| Hidden second capacity rule | contract test and ArchUnit rule: booking never reads `effectiveCapacity` or `currentCount` for a decision (only for alternatives) |
| XD-22, XD-05, XD-19 answers change the data | apply the published decisions: early-return `quota_end` only; no exceptional tier; exclude recovered trips from usage |

## Complexity tracking

One extra interface method in fleet and one hook set in booking; no new module, no new table, no new capacity mechanism, no webhook.
