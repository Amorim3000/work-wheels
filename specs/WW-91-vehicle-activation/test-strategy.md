> Status: Draft for review, not approved. Prepared 2026-12-07.

# WW-91 — Test strategy

These are **test designs, not executed tests.** Nothing here has run.

## Test levels per AC

| AC | Unit (JUnit) | Integration (Testcontainers, PostgreSQL 18) | Cucumber (`@REQ_WW-91`) | Playwright + axe | k6 |
| --- | --- | --- | --- | --- | --- |
| AC1 activate; inactive never offered | Decision table: activate keeps state | API IT: 200, state unchanged, version bumped. *"Never offered"*: owned by WW-29/WW-30 tests, re-run once they exist | Yes | If UI (Q12) | — |
| AC2 activation doesn't clear blocking | Decision table: MAINTENANCE + activate → MAINTENANCE | API IT after `markUnderMaintenance` | Yes | — | — |
| AC3 deactivation moves bookings; notice only if none | Fleet: signal emitted once, after commit; none on rollback/no-op. Booking: C4 rules (TDD) | Fleet signal IT. **Pending WW-30/Q1–Q5:** end-to-end with and without an equivalent vehicle; race with booking creation | Pending (Q1, Q3–Q5; D-17 confirmation Q2) | If UI | — |
| AC4 in use can't be retired; retired is final; error shows state | Decision table: IN_USE retire refused; RETIRED × every op refused, with `currentState` | API IT: 409 body has `currentState`; edit of retired has `currentState`; concurrency retire vs trip start | Yes | If UI | — |
| AC5 every change recorded with time and user | Transition carries before/after | History IT across all paths; count equality (SC-003); actor USER vs SYSTEM; fixed `Clock` | Yes (operator path) | — | — |
| AC6 operators only; no cross-organization reach | — | 401; 403 for CLIENT_MANAGER, EMPLOYEE, TECHNICIAN and ADMIN; RLS two-tenant test on the history table; 404 for an organization-scoped read | Yes | axe on refused screens, if UI | — |

No SLO covers these operations, so k6 does not apply. SLO1/SLO2 belong to booking and search.

## Decision table (oracle from the spec, not from the code)

The table has 5 states × 2 flags × 3 operations = 30 cells (see [data-model.md](data-model.md)).
- **Pending cells** (Q6 deactivate Reserved/InUse; Q7 retire Reserved; Q8 flag after retire; Q10 repeats) are written disabled with the question id, never guessed.
- **Each refused cell asserts three things:** the vehicle is unchanged, no history row is written, and the error names the current state.

## Boundary values

- **Retire:** IN_USE is refused; AVAILABLE and MAINTENANCE are accepted; RESERVED is pending Q7.
- **"Future" booking (Q5):**
  - start = deactivation time − 1 s;
  - start = deactivation time;
  - start = deactivation time + 1 s;
  - a booking in its open window that has not started (D-15).
- **Target vehicle overlap (BR1/BR22):** the affected booking starts at 10:10 and the target's previous booking ends at 10:00 → accepted; ends at 10:01 → not a candidate.
- **History period query:** half-open `[from, to)`; a change exactly at `to` is excluded.

## Two-tenant test

- **Setup:** organizations A and B, each with an allocated vehicle and history rows; a client manager of A; a client manager of B; one fleet manager.
- **Assertions:**
  - The client manager of A gets 403 on lifecycle routes for both vehicles.
  - Under A's scope, raw `SELECT` on `vehicle_lifecycle_change` returns only A's rows.
  - With no scope, nothing is visible and nothing can be inserted (fail-closed, as `TenantIsolationIT.withoutAnyContextNothingIsVisibleAndNothingCanBeWritten`).
  - Reassignment (once it exists) never picks a vehicle of another organization.

## Concurrency tests

1. **Retire racing a trip start:** two transactions on the same vehicle, coordinated with a latch, repeated ≥ 50 times. Exactly one commits; the other gets a version conflict or a lifecycle conflict.
2. **Two operators:** activate and deactivate in parallel with the same version. One wins with 200, the other gets 409 `VEHICLE_VERSION_CONFLICT`. History has one row.
3. **Deactivation racing a booking creation** (needs WW-30): either the booking is refused or it is reassigned. No Confirmed future booking stays on the inactive vehicle unprocessed.
4. **Reassignment target race** (booking side): two deactivations whose bookings compete for the same equivalent vehicle. There is never an overlap; the loser tries the next candidate or gets a notice.

## Test data

Synthetic only:
- identifiers like `WW-TEST-91xx`;
- fake OIDC subjects from `TestJwtConfiguration`;
- no personal data.

Reserved and In use are set through the repository as a fixture, as `vehicle-registration.feature` already does, until WW-87 exists.

## Which checks prove it

| Command | Covers |
| --- | --- |
| `make test` | Unit decision table, ArchUnit (new fleet → booking rule) |
| `make integration` | API, history, RLS, concurrency, Cucumber |
| `make frontend-build` | Vitest for UI actions (Q12 only) |
| `make e2e` | Playwright + axe operator journey (Q12 only) |

## Not tested here, and why

- **"Inactive never offered" in search and booking results:** owned by WW-29/WW-30. WW-91 re-runs their scenarios after merge but does not own them.
- **Reserved/InUse transitions (WW-87), blocking faults (WW-28/WW-32), restore (WW-35):** not tested here. WW-91 only checks that these changes, when they happen, are recorded.
- **KPI values (WW-90):** WW-91 tests only the history query contract.
- **External notifications:** extension (ADR 0017).
- **AC3 end to end:** not testable until WW-30 exists and Q1–Q5 are answered. It stays pending, never marked passing.
