> Status: independent test design, 2026-12-11. Not executed. Written from the requirements only; no implementation exists.

# WW-91 — Concurrency and tenant-isolation test design

These cases complement [WW-91-vehicle-activation.feature](WW-91-vehicle-activation.feature). They run as integration tests against real PostgreSQL 18 (Testcontainers), with the backend connected as the application user (`workwheels_app`, checked `rolbypassrls = false` and not a superuser at test start), never as the Flyway owner.

## Common technique

**Deterministic interleaving, not sleeps.** Each racing operation runs in its own thread and its own transaction. A test hook (a latch in the application service, or a separate JDBC "probe" connection that holds a lock) pauses one transaction at a named point. The test then waits until the second transaction is *observed* blocked, by polling `pg_stat_activity` for its backend with `wait_event_type = 'Lock'` (row lock: `wait_event = 'tuple'` or `'transactionid'`; advisory lock: `wait_event = 'advisory'`), with a 5 s timeout that fails the test. Only then is the first transaction released. Each case runs in **both orders** (A first, B first).

**Free race.** After the two forced orders, the same case runs **100 times** with both threads released by one `CountDownLatch` and no hook, to catch interleavings the hooks did not model. Every repetition uses fresh synthetic rows.

**Oracle on persisted rows.** After each run, assertions read committed rows in a new transaction (system scope): vehicle row, lifecycle history, bookings, tickets, hub occupancy. Response codes are checked too, but the invariant is what decides. A deadlock (SQLState `40P01`) or a lock timeout always fails the test.

**Lock order under test** (XD-17): `account → membership → organization → department → maintenance advisory lock (per vehicle) → ticket → booking → trip → vehicle → hub`. Deactivate and retire take the vehicle row only; the reassignment runs afterwards in its own transaction (booking → vehicles in ascending id). The removal confirmation (FR-006a) takes the maintenance advisory lock of the vehicle, then the vehicle row. These tests check each pair of operations; they do not prove global deadlock freedom (test-strategy.md:58).

**Global invariants checked after every case**
- I1: no vehicle is `RETIRED` and `IN_USE` at once, and no trip started on a vehicle after its retirement or deactivation committed.
- I2: for each vehicle, the number of lifecycle entries whose `(state, active)` differs from the previous entry equals the number of committed effective changes; versions are unique and strictly increasing per vehicle; the last entry's version equals `vehicle.version` (ALLOCATED/DEALLOCATED are counted apart, see README F-02).
- I3: no Confirmed, not-started booking stays on an inactive or retired vehicle after the reassignment and the recovery sweep have run, unless it has the no-equivalent outcome (P3/A, pending).
- I4: no two bookings of one vehicle overlap including the turnaround buffer (exclusion constraint).
- I5: a deallocated vehicle has no current hub and, under Q16, no unresolved ticket.
- I6: hub occupancy ≤ effective capacity.

## Concurrency cases

| # | Race | Locks involved | Forced orders and expected outcome | Invariant | Needs |
| --- | --- | --- | --- | --- | --- |
| C1 | **Retire vs trip start** on the same Reserved/Available active vehicle with an open-window booking | retire: vehicle; trip start: account (shared) → booking → trip → vehicle | Retire first: trip start re-reads the vehicle under its lock, sees RETIRED and is refused; vehicle RETIRED, no trip. Trip first: vehicle IN_USE; retire then gets `409 VEHICLE_LIFECYCLE_CONFLICT` with `currentState=IN_USE`. Note: a Reserved vehicle cannot be retired at all (Figure 3.3), so the retire-first order needs an Available vehicle whose booking window opens in the same instant; until WW-87 exists the trip start is emulated by a fixture transaction that locks the vehicle row, checks `state ∈ {AVAILABLE, RESERVED}` and `active`, and sets `IN_USE` | I1, I2; exactly one of {RETIRE entry, TRIP_START entry} exists | WW-87 (emulated until then) |
| C2 | **Deactivate vs trip start** | deactivate: vehicle; trip start: … → vehicle | Deactivate first: trip start sees `active=false` and is refused (or swapped by WW-87). Trip first: deactivate refused `409`, `currentState=IN_USE` (P1/B) | I1, I2 | WW-87 |
| C3 | **Two operators, same version**: activate vs deactivate (and retire vs deactivate) on one vehicle | vehicle (optimistic version) | Exactly one `200`, the other `409 VEHICLE_VERSION_CONFLICT`; history has exactly one new entry; at most one VehicleWithdrawn | I2 | — |
| C4 | **Deactivation vs booking creation** on the same vehicle (FR-012) | booking: account (shared) → department → vehicle; deactivate: vehicle | Booking first: the booking commits on the active vehicle, then the deactivation commits and the reassignment finds and moves it. Deactivation first: the booking re-checks `active` under the vehicle lock and does not use the vehicle (refused or another vehicle). Also run with the booking transaction paused *after* its availability read and *before* its vehicle lock, which is the stale-read window FR-012 targets | I3, I4 | WW-30 |
| C5 | **Removal confirmation vs ticket opening** on the same retired vehicle | both: maintenance advisory lock (vehicle) → … → vehicle | Ticket first: the confirmation waits on the advisory lock, then sees the unresolved ticket: `409 VEHICLE_HAS_UNRESOLVED_TICKETS` (Q16, pending PO). Confirmation first: the vehicle is deallocated; the ticket opening then runs on a deallocated, hub-less vehicle; its result is **undefined in the requirements** (README F-06), so only I5 is asserted. Hook: a probe connection takes `pg_advisory_xact_lock(<vehicle key>)` to prove both operations queue on the same key | I5; no deadlock | WW-116 |
| C6 | **Removal confirmation vs ticket resolution** (WW-35 release) of the vehicle's last unresolved ticket | both: advisory → ticket → vehicle | Resolution first: confirmation succeeds afterwards. Confirmation first: refused (Q16), resolution then succeeds. Never: deallocated with the ticket still unresolved | I5 | WW-35 |
| C7 | **Retire vs blocking ticket opening** on an Available vehicle | retire: vehicle; ticket: advisory → ticket → vehicle | Retire first: ticket opens, vehicle stays RETIRED (blocking never moves a retired vehicle; WW-35 release says `NOT_IN_MAINTENANCE`). Ticket first: vehicle MAINTENANCE, then retire succeeds (MAINTENANCE → RETIRED allowed). No deadlock: retire never takes the advisory lock | I1, I2 | WW-116 |
| C8 | **Two removal confirmations** of one retired vehicle, same version | advisory → vehicle | One `200` with one DEALLOCATED entry; the other `200` no-op (if it re-reads after the first commits) or `409 VEHICLE_VERSION_CONFLICT` (stale version). Which one is undefined (README F-01); the test accepts either but asserts one DEALLOCATED entry, hub occupancy decreased by exactly 1, F decreased by exactly 1 | I2, I5, I6 | WW-105 |
| C9 | **Removal confirmation vs a return to the same full hub** (WW-88) | confirmation: advisory → vehicle; return: trip → vehicle (another) → hub | Hub North 10/10. Confirmation first: return accepted, North 10/10. Return first (confirmation paused after its vehicle lock): return refused `HUB_FULL` (the place is not free yet), North 9/10 after the confirmation. Never 11/10 | I6 | WW-88, WW-105 |
| C10 | **Reactivation vs pending reassignment** (FR-019) | reassignment: booking → vehicles | Deactivate, pause the booking handler before its locks, reactivate, release: outcome `SKIPPED`, booking stays on the original vehicle, no warning | I3 | WW-30 |
| C11 | **Cancellation or trip start vs reassignment** of the same booking | booking row | Cancellation first: `SKIPPED`. Reassignment first: the cancellation applies to the moved booking (same id) | I3, I4 | WW-30, WW-31 |
| C12 | **Two reassignments competing for one candidate**: deactivate two vehicles whose bookings both fit only vehicle V | booking → vehicles ascending id; exclusion constraint | Exactly one booking lands on V; the other tries the next candidate or gets the no-equivalent outcome; never an overlap | I4 | WW-30 |
| C13 | **Lost signal / crash after fleet commit** (FR-018, SC-007) | — | Commit the deactivation with the event listener disabled (or kill the handler thread), then run the recovery sweep twice: each affected booking processed exactly once; second sweep changes nothing | I3 | WW-30 |
| C14 | **Duplicate and stale signal**: deliver the same VehicleWithdrawn twice, and an old one after a reactivation | — | No second move, no warning, no history entry | I2, I3 | WW-30 |
| C15 | **Deadlock probe with telemetry**: removal confirmation (advisory → vehicle) vs telemetry blocking fault that also opens a ticket | telemetry: vehicle → (advisory?) | XD-17 open point (WW-28): if telemetry takes the vehicle row before the advisory lock, this pair can deadlock. Test: 100 free races; any `40P01` is a finding against WW-28, not WW-91 | no deadlock | WW-28 |

Repetitions: C1–C9 forced in both orders plus 100 free races; C10–C14 forced order only (they are single-booking idempotency cases) plus 20 free races; C15 100 free races.

## Tenant-isolation cases

Fixture: organizations **A** ("Hospital da Ria") and **B** ("Org-B Test Clinic"), each with one hub, one allocated vehicle and lifecycle entries (A: 2, B: 3); one unallocated vehicle; one retired-and-deallocated vehicle that belonged to A. Identities from `TestJwtConfiguration`: fleet manager, client manager A, client manager B, employee A, technician, admin, and a token without roles.

| # | Who | What | Expected |
| --- | --- | --- | --- |
| T1 | no token | every lifecycle route (activate, deactivate, retire, confirm-removal) on A's vehicle | 401; nothing changed |
| T2 | client manager A, employee A, technician, admin | every lifecycle route on A's vehicle **and** on B's vehicle | 403 on both, identical bodies (the role check precedes the lookup, so a 403 never reveals whether B's vehicle exists); nothing changed (XD-14, XD-15) |
| T3 | client manager A | an unknown vehicle id vs B's vehicle id on an organization-scoped read | both 404 `VEHICLE_NOT_FOUND`, byte-identical bodies apart from `instance` (FR-015). Which read route this is remains to be named (README F-08) |
| T4 | fleet manager | lifecycle routes on A's and B's vehicles | 200 on both (cross-organization by design); history entries carry the organization of each vehicle |
| T5 | database, as `workwheels_app` | `SELECT` on `vehicle_lifecycle_change` with `app.organization` = A | only A's rows (2) |
| T6 | database, no tenant context | `SELECT` and `INSERT` | 0 rows; `INSERT` refused (fail-closed, like `TenantIsolationIT`) |
| T7 | database, `app.cross_organization = on` | `SELECT` | all rows |
| T8 | database, as `workwheels_app` | `UPDATE` / `DELETE` on lifecycle entries in any scope | refused (append-only, FR-011) |
| T9 | database, scope A | the DEALLOCATED entry of the vehicle that belonged to A | **visible to A** if its `organization_id` is A (needed by WW-90 for A's active periods). If it is written with `null`, A loses it under RLS: README F-03 |
| T10 | C3 query, called under scope A | `changesBetween` / `latestBefore` | only A's rows; B's vehicle absent even if it changed in the period |
| T11 | booking side (WW-30) | reassignment of an A booking when the only same-type free vehicle is B's | never moved to B's vehicle (BR17, SC-004) |
| T12 | VehicleWithdrawn handler | event for B's vehicle | the handler binds B's organization before its transaction (XD-16); a probe asserts the transaction's `app.organization` equals B and never switches to system scope inside it |
| T13 | migration | BASELINE backfill with vehicles of A and B under forced RLS | one BASELINE row per existing vehicle of both organizations (the migration sets `app.cross_organization`), verified in `FlywayUpgradeIT` |

Body ids: lifecycle requests carry only `version` in the body; all ids are in the path. There is no body id to probe for WW-91.
