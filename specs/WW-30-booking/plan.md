> Status: PO-approved input (approval provenance in `ai-log.md`); implementation plan in progress. Independent implementation review remains pending.

# Plan: WW-30 — Book a vehicle

Spec: [spec.md](spec.md). Decisions and alternatives: [research.md](research.md). Data: [data-model.md](data-model.md). Contracts: [contracts/](contracts/). C = composed tree (WW-33 a797945 + WW-24 00954d9); `…/` = `app/backend/src/main/java/pt/ua/workwheels/`.

## 1. Module layout (modular monolith, ADR 0001)

```
booking/
  api/          BookingReassignment, QuotaUsage read (WW-87 adds TripReads, TripLifecycle; WW-88 CompletedTrips)
  domain/       Booking, BookingStatus, BookingInterval, AcceptedConditions, QuotaPolicy, VehicleSelector,
                RefusalClassifier, BookingDeadlines, BookingRequestPolicy      (no Spring, no JPA)
  application/  CreateBooking (reused by WW-87's immediate use), MyBookings, BookingCancellation, Reassignment,
                ReassignmentSweep, Availability (internal; contract text WW-29, code in this story's first PR),
                ports: BookingRepository, VehicleCandidates, AccountGate, Rules, Clock
  adapter/
    persistence/ JdbcBookingRepository (SQL, exclusion-constraint mapping)
    fleet/ organization/ telemetry/   adapters over the other modules' api only
    web/        BookingController, ProblemMapping
    (booking.adapter)  PersonBookingsAdapter (both PersonBookingsPort methods), VehicleBookingsAdapter
    job/        ReassignmentScheduler, VehicleWithdrawnListener
```
Rules: `domain` depends on nothing; `application` does not depend on `adapter`; other modules are reached through `fleet.api`, `organization.api`, `telemetry.api`, `maintenance.api` only; `booking` is added to `ArchitectureTest` (a `BookingArchitectureTest` like `MaintenanceArchitectureTest`). Jdbc is used for the locking SQL, as in `JdbcUseRulesRepository`.

## 2. Domain functions (the PIT and jqwik targets)

| Function | Input | Output | Rule |
|---|---|---|---|
| `BookingRequestPolicy.validate` | request, `UseRules`, `now` | field errors or `MAX_DURATION` | BR3, BR26, FR-004 |
| `BookingInterval.of(start, minutes, turnaround)` | | `[start,end)`, `blockedUntil` | BR1, BR22 |
| `QuotaPolicy.peak(existing, requested)` | intervals of the department overlapping the request | max simultaneity `m` | BR2. Accept if `m + 1 <= effective`. Peak is evaluated at the request start and at each existing start inside it |
| `RefusalClassifier.classify(quotaExceeded, excluded)` | quota result and the `excluded` map of `AssignResult` | `QUOTA_EXCEEDED`, `OVERLAP` or `VEHICLE_UNAVAILABLE` | FR-008; one place for create, WW-31, WW-87 |
| `BookingDeadlines.noShowDeadline(start, end, noShow)` | | instant | BR21; WW-31 recomputes with it, WW-87 reads the column |
| `Availability.assign` → `VehicleSelector.rank(eligible)` | eligible vehicles with raw previous `end_at` gap and battery | group >=60 min or unlimited first (battery/gap), then group <60 min (gap/battery); identifier/id final ties | BR20 revision 2, PO decision 2026-12-16; supersedes revision 1; shared by create and reassignment |

Quota is computed in Java from the overlapping rows (`booking_quota` index returns only those) so PIT can mutate it; SQL does not hold the rule. The single instant predicate `status IN ('CONFIRMED','STARTED') AND start_at <= t < quota_end` is one SQL fragment shared by the enforcement query and the usage read.

## 3. Create transaction and lock order

Global order: `account (SHARE for the acting user, UPDATE for admin) -> membership -> organization (SHARE inside lockQuota, UPDATE for allocation or capacity) -> department (UPDATE) -> maintenance advisory lock -> ticket -> booking -> trip -> vehicle (FOR NO KEY UPDATE) -> hub (FOR UPDATE) -> ledger_entry`; rows of one type ascending by id; `lockQuota` never after a booking, trip, vehicle or hub lock. (XD-17 extended with the real code.) Create touches only: account SHARE, organization SHARE, department UPDATE, vehicles ascending, then the booking insert.

```mermaid
sequenceDiagram
    participant C as Client
    participant B as booking (create)
    participant O as organization.api
    participant F as fleet.api
    participant T as telemetry.api
    participant DB as PostgreSQL
    C->>B: POST /bookings
    B->>B: syntax + key format; read-only idempotency lookup (before MAX_DURATION/locks)
    B->>O: hub & destinationHub find (404 if foreign)
    B->>DB: BEGIN (tenant scope bound)
    B->>O: AccountGuard.requireActiveShared (account FOR SHARE) + EMPLOYEE role check
    B->>O: bookingDepartmentOf
    B->>O: lockQuota (org SHARE, dept UPDATE)
    B->>O: re-read rulesFor(org) under lockQuota
    B->>DB: idempotency re-check (still before MAX_DURATION/start-in-past); validate policy
    B->>DB: overlapping department rows, QuotaPolicy.peak
    B->>F: HubVehicles.lockByIds(hub, type) (1 SQL query, ascending id FOR NO KEY UPDATE)
    B->>T: LatestTelemetryQuery.findByVehicleIds (1 batch query, only for "now" and ranking)
    B->>DB: blocked rows and previous slack for locked ids
    B->>B: classify / rank
    B->>DB: INSERT booking per candidate under SAVEPOINT (23P01 -> next candidate)
    B->>DB: COMMIT (linearization point of acceptance)
    B-->>C: 201 (refusal: ROLLBACK, then alternatives, 409)
```

| Step | Lock | Why |
|---|---|---|
| account `FOR SHARE` | first | serialises with deactivation and department moves (`FOR UPDATE`, WW-86, WW-22): a booking commits wholly before or after them |
| `lockQuota` | org SHARE → dept UPDATE | closes the quota write-skew; F stays fixed against allocation (org UPDATE); never upgrade to org UPDATE; **mismatch:** XD-17's table omits the organization SHARE and ADR 0003 says only the department (the code wins) |
| vehicles, **all candidates, ascending id** | `FOR NO KEY UPDATE` each | engineering proposal of this spec (RQ-09); copies the `VehicleTicketGuard.inLockOrder` idea; deadlock-free by construction. A "lock the best one and move on" loop can lock a lower id after a higher one. Cost: bookings of one hub and type serialise; measure under SLO1 |
| insert | booking row | exclusion constraint is checked here |

**Invariants (Proposed, verified by deterministic tests):**
- **I1** No `INSERT`/`UPDATE`/`DELETE` of a booking row happens before every vehicle involved is locked. A lock-only `SELECT … FOR UPDATE` of the booking before the vehicle locks is allowed (it does not block an inserter's exclusion check; a pending update does). Verify with a two-session test.
- **I2** Batches (person cancel, reassignment of several bookings) lock all bookings ascending, then all vehicles ascending, then write.
- **I3** No external call under any lock. The maintenance advisory lock is never taken while holding a booking, trip, vehicle or hub lock; `lockQuota` is never called after one. Swaps (`reassignBooking`) run `REQUIRES_NEW` with no lock held by the caller.
- **I4** Every writer that can **raise** a department's usage (create, WW-31 modify, a future extension) takes the department `FOR UPDATE`. Writers that only lower it (cancel, release, early return) do not.

`lock_timeout` is set per transaction (`SET LOCAL`, value Proposed: 5 s, to calibrate in SLO1). No `lock_timeout` or `55P03` handling exists in the code today (`git grep` in C: 0 hits), so this is **new code**: booking catches Spring's `PessimisticLockingFailureException`/`CannotAcquireLockException` for SQLSTATE 55P03 and 40P01 (deadlock) and answers 503 `BOOKING_BUSY` with `Retry-After: 1`. `VehicleBusyException` stays what it is (409 `VEHICLE_BUSY`, optimistic version conflict). Isolation stays READ COMMITTED: after each lock the next statement sees everything committed before the lock was granted.

### Interleavings the design must survive (planned tests, test-strategy.md §4)
| Pair | Result |
|---|---|
| create vs create (last vehicle / last slot) | one wins; dept lock and vehicle locks serialise; exclusion constraint backs it |
| create vs maintenance ticket opening on the chosen vehicle | ticket: advisory → vehicle; create: vehicle (no advisory). No cycle. Booking first → ticket moves the vehicle to `MAINTENANCE` → sweep reassigns; ticket first → create sees `MAINTENANCE` under the lock |
| create vs quota change (WW-23) | both take org SHARE then dept UPDATE: serialised; booking uses whichever committed first; existing bookings kept |
| create vs allocation / removal (org UPDATE) | allocation waits for the booking's org SHARE |
| create vs relocation start | relocation: maintenance advisory → ticket → booking rows → old/candidate vehicles ascending → hub if needed; atomic reassignment re-reads booking ids after vehicle locks and aborts on a changed set; create either commits first and is included or waits and sees transit |
| create vs deactivate / retire vehicle | deactivate takes the vehicle only, then the event; booking sees `active=false` under the lock, or is reassigned by the listener/sweep |
| create vs account deactivation | account SHARE vs UPDATE |
| create vs person cancel of the same subject | account order again |
| reassignment vs create | booking lock-only → vehicles ascending → write (I1) |
| cancel (WW-31) vs create on the same vehicle | cancel: booking lock-only, vehicle, then write; no wait cycle |
| withdrawal vs booking | as above; lost event covered by the sweep |

## 4. Failure behaviour
- Business refusal: rollback, then (separate read-only transaction, no locks, ≤ 20 probe points, no time limit of its own by PO decision of 2026-12-16) the alternatives. A failure of the alternatives search is swallowed and logged: the refusal still returns. WW-29's route uses the same service and the same "advice only" rule.
- `DepartmentNotFoundException`, any `lockQuota` exception: the transaction is rollback-only; map to 403 `ACCESS_DENIED` (department) or 500 (unexpected). A non-`ACTIVE` account found by A5: 409 `ACCOUNT_DEACTIVATED`.
- SQLSTATE 55P03 (lock timeout) and 40P01 (deadlock), through Spring's locking exceptions: 503 `BOOKING_BUSY`. A `VehicleBusyException` from an optimistic version conflict is 409 `VEHICLE_BUSY`.
- SQLSTATE 23P01 (exclusion violation) raised after the classifier accepted: returned as 409 `OVERLAP`, counted by `workwheels.booking.exclusion_violations` only when an overlapping row exists in the caller's visible organization or no candidate remains (a 23P01 from an RLS-invisible row of another organization after re-allocation is handled by the candidate savepoint loop without leaking that row). Each candidate insert runs under its own `SAVEPOINT` (validated in the PostgreSQL 18 spike: rolling back to the savepoint clears `23P01` without aborting the transaction so the next candidate can insert). SQLSTATE 23505 on `booking_idempotency` (possible when concurrent requests span a department transfer): **never** query inside the aborted `25P02` transaction — roll back the transaction and re-read in a fresh read-only transaction (validated in the PostgreSQL 18 spike).
- Crash mid-transaction: PostgreSQL rolls back; nothing is stored. There is no outbox for create.
- Listener or sweep failure: logged, retried by the next sweep; never blocks the publishing transaction.

## 5. Migration
One Flyway file named `booking` (btree_gist, table, constraints, RLS, indexes). First free number in C is V22 (no remote branch uses it); **take the number at rebase**, and update `FlywayUpgradeIT` counts. Risks: unmerged stacks (WW-28 head V11, Francisco's V12-V21) move the number; a database already above V11 refuses lower versions without `outOfOrder`; the migration role must be allowed `CREATE EXTENSION btree_gist` (trusted since PostgreSQL 13) on the Testcontainers image (`postgres:18-alpine`) and on the VM: verify before coding (RQ-19). The exclusion constraint and `booking_quota` use the range expression; check with `EXPLAIN` on the 10 000-booking dataset.

## 6. Alternatives, availability, performance
Per create: 1 fast-fail hub/destinationHub read + 1 `HubVehicles.lockByIds(hub, type)` batch lock query (replacing `candidates` + `N × findByIdForUpdate` + `candidates`, avoiding `3N+2` round-trips) + 1 overlap query (`vehicle_id = ANY(:ids)` served by the exclusion index) + 1 preceding-booking query (`booking_vehicle_previous`) that returns the same relevant row's `end_at` and `blocked_until` + 1 batched `LatestTelemetryQuery.findByVehicleIds` (A7, battery for eligibility and ranking) + 1 quota query. Battery data is loaded for ranking future requests too; the existing battery eligibility check remains limited to immediate starts. Budget target: lock hold time < 20 ms per transaction at the SLO1 load. Past bookings are outside every range predicate. The alternatives search is outside every lock.

## 7. Security and tenancy
EMPLOYEE role gate; tenant scope bound before the transaction; RLS on `booking`; foreign ids 404 (`HUB_NOT_FOUND`, `BOOKING_NOT_FOUND`); `PersonBookingsPort` and the sweep filter by `organization_id`; jobs: the listing runs in its own short read-only system-scope transaction (`TenantContext.system(() -> tx.execute(...))`, pattern of `JdbcMembershipService.inSystemScope`), each row is then processed in a new transaction under `TenantContext.call(Scope.of(row.organizationId()), …)`, the organization comes from the listed row or event, never from a payload; system scope is not authorization (XD-16). CSRF as for other browser writes.

## 8. Observability
SLO1 per route comes from `http.server.requests{uri=…}`; `workwheels.api.requests` has no `uri` tag (only `server_error`, optionally `organization`) and stays the aggregate. Proposed meters, no subject or booking-id tags, no organization tag (XD-18): `workwheels.booking.decisions{outcome=ACCEPTED|QUOTA_EXCEEDED|OVERLAP|VEHICLE_UNAVAILABLE|MAX_DURATION|VALIDATION|BUSY}` (tells expected refusals from technical errors for SLO1); `workwheels.booking.exclusion_violations`; `workwheels.booking.lock_wait` timer; `workwheels.booking.reassignment{outcome}`. SLO4 evidence is a database invariant check after the run (overlap self-join = 0; per-department peak ≤ quota at every accepted start).

## 9. Implementation order
**Position:** WW-30's first PR merges first among the Booking/Trip stories, after Francisco's stack (WW-105, WW-23, WW-22, WW-86, WW-91): it carries the table, both ports with `PersonBookingsAdapter` and `BookingCancellation`, the `Availability` code, `RefusalClassifier`, `VehicleSelector`, `BookingDeadlines`, A1 and A8. Then {WW-29, WW-31, WW-87} and WW-88; WW-85 is independent. Migrations by purpose, numbers at rebase: `booking`, then WW-87's `trip_and_ledger`; `FlywayUpgradeIT` counts are updated by whoever merges.
1. Contracts agreed (A1, A5, A8 signatures; port semantics; alternatives with WW-29).
2. Spike: PostgreSQL facts (btree_gist role, exclusion on expression, I1 behaviour with a pending update, lock timeout behaviour).
3. **Independent test design with QA-approved oracles, RED commits for BR1/BR2/BR3/BR22** (tasks.md).
4. Domain functions GREEN → migration → persistence → create endpoint → ports (both in the first PR that adds a `booking` class) → list/by-id → reassignment and sweep → UI.
5. SLO4 test, SLO1 k6 run (WW-84 dataset), PIT, jqwik, PICT, axe/Playwright.

### AI4 evidence chain (QA Manual §6.4 case B; all rows planned, none done)
| # | Stage | Artefact | Owner | Status |
|---|---|---|---|---|
| 1 | Approved input frozen | spec.md, plan.md and the Gherkin of test-design/ at one recorded commit SHA; features move under `app/` only after approval at that SHA | PO (spec, plan), QA (oracles) | planned |
| 2 | Agent run recorded | tool, model and session in the AI log (`qa/ai-log-template.md`) | implementer | planned |
| 3 | Agent PR | scoped PR with the actual implementation SHA | implementer | planned |
| 4 | CI | `make verify` and main CI on that SHA | CI | planned |
| 5 | Independent AI review | review against the approved criteria (not the agent's plan), by a reviewer that is not the implementing agent | independent reviewer | planned |
| 6 | Human dispositions | each finding: severity, file/line, evidence, accepted / rejected / false positive, verification | assignee, QA | planned |
| 7 | Convergence | corrected commit, initial and corrected outputs kept, final CI run | implementer | planned |
| 8 | Decision | PO and QA acceptance; Xray execution import on the integrated revision | PO, QA | planned |

## 10. Risks
| Risk | Mitigation |
|---|---|
| lock-all-candidates serialises a hub and type under SLO1 | measure; lock only candidates that pass the cheap filters; the department lock already serialises one department |
| PostgreSQL behaviour of I1 differs from assumption | the spike test; fallback: take the vehicle locks before any booking `FOR UPDATE` in every operation |
| `btree_gist` not allowed to the migration role | resolve before the PR; a one-time DBA step is a deployment change, needs the team |
| open decisions (XD-09 incl. the no-show formula of BR21, XD-22, XD-11) | snapshot columns isolated; enforcement does not read them |
| vehicle deallocated with `CONFIRMED` bookings | WW-91 owner; sweep keeps them with a derived warning |
| merge order (booking cannot compile without WW-105/23/22/86/91; any `booking..` class fails ArchUnit until both ports exist) | Francisco's stack first, then this PR, then the other Booking/Trip stories; renumber at rebase |
| `Availability` built twice | RQ-14: one package, this story's first PR creates it; WW-29 adds only the route |

## 11. Constitution check
1 QA process: Gherkin ACs, unit and integration tests, planned (not yet checked against code). 2 Domain isolation: PASS (domain pure, api-only). 3 Scope: PASS, no trips, no billing; the UI is limited to the booking journey and My bookings (RQ-24). 4 Testing integrity: PASS, oracles are designed independently and protected. 5 Secrets: PASS, synthetic fixtures. Nothing was run; this is a design check.
