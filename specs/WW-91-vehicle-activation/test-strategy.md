> Status: Draft — review consolidated 2026-12-07; not approved.

# WW-91 — Test strategy

These are **test designs, not executed tests.** Nothing here has run. They follow the QA Manual: selective TDD for critical rules (reassignment overlap and quota), independent oracles (the matrix in the spec, not the code), Gherkin scenarios with Xray traceability, and real evidence only.

## Test levels per AC

| AC | Unit (JUnit) | Integration (Testcontainers, PostgreSQL 18) | Cucumber (`@REQ_WW-91`) | Playwright + axe | k6 |
| --- | --- | --- | --- | --- | --- |
| AC1 activate; inactive never offered | Decision table: activate keeps state; repeat is a no-op | API IT: 200, state unchanged, version bumped; repeat 200 with no history. *"Never offered"*: owned by WW-29/WW-30 tests, re-run once they exist | Yes | Activation status column and action | — |
| AC2 activation doesn't clear blocking | Decision table: MAINTENANCE + activate → MAINTENANCE | API IT after `markUnderMaintenance` | Yes | — | — |
| AC3 deactivation moves bookings; notice only if none | Fleet: signal published once, after commit, with the vehicle version; none on rollback/no-op/refusal. Booking: C4 rules (TDD, owned with WW-30) | Fleet signal IT. **Waiting for WW-30 code and the C4 contract:** end-to-end with and without an equivalent vehicle, open-window booking, retirement, race with booking creation, crash recovery | Yes, once C4 exists; part 2 outcome subject to P3/A PO approval | Warning shown in My Bookings (WW-30 UI) | — |
| AC4 in use can't be retired; retired is final; error shows state | Decision table: IN_USE and RESERVED retire refused; RETIRED × every op refused, with `currentState`; retire sets active=false | API IT: 409 body has `currentState`; edit of retired has `currentState`; concurrency retire vs trip start; retirement keeps organization and hub (XD-12) | Yes | Retire confirmation and refusal message | — |
| AC5 every change recorded with time and user | Transition carries before/after | History IT across all paths; count equality (SC-003) with REGISTER/BASELINE counted apart; actor USER vs SYSTEM; ordering by version; fixed `Clock`; BASELINE upgrade path | Yes (operator path) | — | — |
| AC6 operators only; no cross-organization reach | — | 401; 403 for CLIENT_MANAGER, EMPLOYEE, TECHNICIAN and ADMIN; RLS two-tenant test on the history table; 404 for an organization-scoped read | Yes | axe on refused screens, if UI | — |

No SLO covers these operations, so k6 does not apply. SLO1/SLO2 belong to booking and search.

## Decision table (oracle from the spec, not from the code)

The table has 5 states × 2 flags × 3 operations = 30 cells (see [data-model.md](data-model.md)).
- Every cell is decided (P1/B, P2/A, Q7, Q8, Q10). The IN_USE + inactive and RETIRED + active cells are covered even though they should not occur.
- **Each refused cell asserts three things:** the vehicle is unchanged, no history row is written, and the error names the current state.
- **Each no-op cell asserts:** 200, version unchanged, no history row, no signal.

## Boundary values

- **Retire:** IN_USE and RESERVED are refused; AVAILABLE and MAINTENANCE are accepted.
- **Bookings in scope (P2/A):**
  - start = deactivation time − 1 s, trip not started (window open: in scope);
  - start = deactivation time (in scope);
  - start = deactivation time + 1 s (in scope);
  - start deadline min(start + no-show, end) already passed (expired: out of scope);
  - trip already started (out of scope; the deactivation of an In use vehicle is refused anyway).
- **Target vehicle overlap (BR1/BR22):** the affected booking starts at 10:10 and the target's previous booking ends at 10:00 → accepted; ends at 10:01 → not a candidate.
- **Candidate location (P5/A):** a vehicle at the hub now is a candidate; a vehicle in a trip that is planned to return to the hub before the booking is not.
- **History period query:** half-open `[from, to)`; a change exactly at `to` is excluded; `latestBefore(from)` returns the BASELINE entry when nothing else precedes it.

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
4. **Reassignment target race** (booking side): two deactivations whose bookings compete for the same equivalent vehicle. There is never an overlap; the loser tries the next candidate or is kept with a warning.
5. **Reactivation racing reassignment** (booking side): the vehicle is reactivated between the fleet commit and the booking handling; the handler skips the booking.
6. **Crash recovery** (SC-007): the event is dropped after the fleet commit; the recovery sweep processes each affected booking exactly once.

The lock order (XD-17) is a proposal; these tests check each operation, they do not prove global deadlock freedom.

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
| `make frontend-build` | Vitest for UI actions |
| `make e2e` | Playwright + axe operator journey |

## Not tested here, and why

- **"Inactive never offered" in search and booking results:** owned by WW-29/WW-30. WW-91 re-runs their scenarios after merge but does not own them.
- **Reserved/InUse transitions (WW-87), blocking faults (WW-28/WW-32), restore (WW-35):** not tested here. WW-91 only checks that these changes, when they happen, are recorded.
- **KPI values (WW-90):** WW-91 tests only the history query contract.
- **External notifications:** extension (ADR 0017).
- **AC3 end to end:** not testable until WW-30 code and the C4 contract exist. It stays pending, never marked passing; AC3 is not marked done without reassignment tested with the real booking module.

## Ownership of tests

- **Owned by WW-91:** decision table, lifecycle API, history and C3 query, RLS on history, fleet concurrency, C2 publication, UI actions, AC3 end-to-end acceptance scenarios.
- **Owned with WW-30 (booking module):** C4 unit/integration tests (TDD), recovery sweep (inactive or retired vehicles only), warning derived at read time.
- **Owned by consumer stories:** "inactive never offered" (WW-29/WW-30), trip-start swap (WW-87), KPI values (WW-90), BLOCKED reason (WW-28/WW-32).
