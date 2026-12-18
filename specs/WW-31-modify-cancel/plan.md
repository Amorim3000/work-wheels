> Status: **Draft / Pending independent approval.** Approver: none. Design written 2026-12-13. Implemented on 2026-12-18 under an explicit development authorization from Francisco (see [handoff.md](handoff.md)); that authorization is **not** PO, oracle or QA approval. Where the code differs from this plan, [review-questions.md](review-questions.md) says so: the routes live in `BookingController` (no `BookingChangeController`), and the batch cancel was corrected.

# Implementation Plan: WW-31 — Modify or cancel a booking

**Spec:** [spec.md](spec.md) | **Base:** `origin/main` 20e7711 | **Depends on:** WW-30 (branch `WW-30-booking`, `specs/WW-30-booking/`), WW-87 for the trip-related parts.

## 1. Summary

Two use cases in the `booking` module: `ChangeBooking` and, for cancel, `BookingCancellation.cancelOne` added to WW-30's `BookingCancellation` service (which already holds `cancelAllOf` for `PersonBookingsPort`). Both reuse WW-30's transactional core: the `booking` table and exclusion constraint, `RefusalClassifier`, `BookingDeadlines`, `Availability`, `VehicleSelector`, the quota SQL, `UseRulesApi.lockQuota`, `FleetApi.findByIdForUpdate`. No table, no migration, no new lock type. The design choice that matters: cancel never takes the department lock and always locks the vehicle after the booking and before it writes; change takes the same locks as create, in the same order.

Assumption (not read, because the other stories are written in parallel): WW-30 provides the table with the columns it defines in its `data-model.md` (summarised in [data-model.md](data-model.md)), the `Availability` service, `VehicleSelector`, and the quota predicate as one SQL fragment. Each is listed in [review-questions.md](review-questions.md) (Q9, Q12) as a cross-story contract to confirm.

## 2. Module layout (`app/backend/src/main/java/pt/ua/workwheels/booking/`, planned)

| Package | New in WW-31 | Reuses from WW-30 |
|---|---|---|
| `domain` | `Booking.reschedule(newRange, rules, vehicle, at)` (pure, returns a result or a refusal; no Spring, no JPA) | `Booking`, `Booking.cancel(now, CancelReason)`, status, `BookingRange`, `BookingDeadlines`, `RefusalClassifier` |
| `application` | `BookingCancellation.cancelOne(bookingId, subject)` (owner), `ChangeBooking`; `validateInterval` shared by change (and by create in WW-30) | `BookingCancellation.cancelAllOf` and its per-booking step, `Availability` / `AvailabilityService` (extend shared facts/queries for self-exclusion; see integration notes), `VehicleSelector`, quota SQL, `Clock` |
| `adapter/web` | `BookingChangeController` (`PATCH`, `POST …/cancel`), request/response records, exception mapping to Problem Details | `Problems`, `BookingResponse` |
| `adapter/persistence` | booking lookups `findOwnedForUpdate`, `findOwned`, conditional `UPDATE` statements | repository |
| `adapter` (port) | none: the single `PersonBookingsAdapter` is WW-30's | `PersonBookingsAdapter` |

Boundaries: only `fleet.api`, `organization.api`, `billing.api` (after WW-87) and `telemetry.api` are called (the last two are not listed in Product Specification Table 4.4: documentation request, see WW-30); the domain package imports nothing else (ArchUnit `BookingArchitectureTest`, WW-30). `application` never imports `adapter`.

## 3. Transactions and lock order

### 3.1 Global order and what the code really does

Global order: `account (SHARE for the acting user, UPDATE for admin) -> membership -> organization (SHARE inside lockQuota, UPDATE for allocation or capacity) -> department (UPDATE) -> maintenance advisory lock -> ticket -> booking -> trip -> vehicle (FOR NO KEY UPDATE) -> hub (FOR UPDATE) -> ledger_entry`; rows of one type ascending by id; `lockQuota` never after a booking, trip, vehicle or hub lock. `UseRulesApi.lockQuota` takes the organization row `FOR SHARE` and then the department row `FOR UPDATE`; its javadoc forbids calling it after a booking, trip, vehicle or hub lock and forbids taking the organization row `FOR UPDATE` afterwards. The XD-17 table row "Modify booking: account (shared) → department → booking → vehicle" omits the organization share; the code wins and the register text should be corrected (Q15).

Three invariants (shared with WW-30; written here because cancel depends on them):

- **I1 vehicle before booking write.** Any INSERT, UPDATE or DELETE of a booking row (even a bare `version` bump makes an inserter wait) runs only after the transaction holds the row lock of every vehicle involved (old and new on a swap). Without it: cancel holds booking B and has updated it (uncommitted), then waits for vehicle V; a create holds V and its exclusion check on the insert waits for B's uncommitted update. That is a cycle. With I1 the canceller cannot be holding an updated B while waiting for V. (Implementer: confirm in a PostgreSQL test that the exclusion check blocks on an uncommitted `UPDATE` of a conflicting row but not on a row that is only `FOR UPDATE`-locked; the plan does not depend on the second half, only on writing after the vehicle lock.)
- **I2 batch lock by type.** Several bookings in one transaction: lock all bookings ascending, then all vehicles ascending, then write.
- **I3 no external call under locks; no advisory lock after a booking, trip, vehicle or hub lock; `lockQuota` never after one of them.**

### 3.2 Cancel by the owner (`POST /api/v1/bookings/{id}/cancel`)

| # | Step | Lock / statement | Why this place |
|---|---|---|---|
| 0 | Role gate EMPLOYEE (403), tenant scope bound **before** the transaction | none | XD-16: RLS reads the scope at transaction begin |
| 1 | No account lock (PO Q15(a), 15 Dec) | none | The request role gate remains. A concurrently admitted cancel and deactivation serialize on the booking; whichever runs second replays/skips it without duplicate effects. |
| 2 | `SELECT … FROM booking WHERE id=:id AND subject=:subject FOR UPDATE` | booking row | Ownership and lock in one statement: other user or organization yields 0 rows, 404, no leak. Reading the vehicle id under this lock is stable because swaps and reassignments lock the booking first |
| 3 | Branch on `status` under the lock | — | `CANCELLED`: return 200 now (no further locks, no write). `RELEASED`: 409. `STARTED`: `TripReads.productTripStatusOfBooking(bookingId)`: `IN_PROGRESS`/`OVERDUE` gives 409 `BOOKING_IN_PROGRESS` + `tripId`, `COMPLETED`/`RECOVERED` gives 409 `BOOKING_ALREADY_USED` (Q13); before WW-87 `STARTED` is unreachable and the answer is `BOOKING_IN_PROGRESS` without `tripId`. Trip state is stable here because end-trip locks the booking before the trip |
| 4 | After WW-87: the `STARTING` attempt of the booking `FOR UPDATE` | trip row | booking → trip |
| 5 | `FleetApi.findByIdForUpdate(vehicleId)` | vehicle `FOR NO KEY UPDATE` | I1: before any write to the booking |
| 6 | `UPDATE booking SET status='CANCELLED', status_changed_at=:now, cancel_reason='USER', version=version+1 WHERE id=:id AND status='CONFIRMED'`; assert 1 row | booking write | The status change *is* the quota release; no counter exists. `now` read from `Clock` after step 2 |
| 7 | After WW-87, in the shared per-booking step: `VehicleHubs.releaseReservation(vehicleId)` | vehicle (held) | Idempotent, tolerant outcome (Q11). Called only when no other `CONFIRMED` booking of the vehicle has `start_at <= now` (checked under the vehicle lock), not only "if window open": the clock job opens windows with a lag. Before WW-87 nothing is reserved |
| 8 | After WW-87, only if a `STARTING` attempt exists: `START_FAILED(BOOKING_CANCELLED)`; `Deposits.requestRelease(tripId, BOOKING_CANCELLED)` | trip; ledger last | the ledger is the last row type; no Stripe call here (I3) |
| 9 | Commit → 200 | — | 200 only after both cancellation and applicable durable DEPOSIT_RELEASE intent commit; billing sends/retries the void asynchronously, even when Stripe is unavailable (Q19) |

No department lock: cancelling only lowers usage, so it cannot break BR2, and it keeps working when the department row is gone. A concurrent create that counts before this commit sees the booking and may refuse conservatively; it can never admit over quota.

### 3.3 Change by the owner (`PATCH /api/v1/bookings/{id}`)

| # | Step | Lock / statement | Why |
|---|---|---|---|
| 0 | Role gate; syntax checks on **provided** fields (422): at least one field, parseable instants, `durationMinutes` ≥ 1, `start` (if provided) not `"now"`, `> now`, and `<= now + 30 days` | none | First failure wins (`bookings-change-cancel-rest.md`) |
| 1 | `AccountGuard.requireActiveShared` + `Role.EMPLOYEE` check (`bookingDepartmentOf`) | account `FOR SHARE` | as create (proves both ACTIVE and EMPLOYEE) |
| 2 | Read the booking **unlocked**, owner-scoped (404 if absent): status, `start_at`, `version`, `department_id`, `hub_id`, `vehicle_type`, `vehicle_id`, `end_at` | none (404 if absent) | Fast-fail status (`409` states) and `version` (`409 BOOKING_VERSION_CONFLICT`) **before** `MAX_DURATION` and `lockQuota` |
| 3 | `UseRulesApi.lockQuota(department_id)` | organization `FOR SHARE`, then department `FOR UPDATE` | Same as create. Never after a booking lock |
| 4 | `SELECT … FROM booking WHERE id=:id AND subject=:s FOR UPDATE`; re-check status (`CONFIRMED`, `now < start_at`), `version` (if given → `409 BOOKING_VERSION_CONFLICT`). If `(newStart, newDuration)` equals locked `(start_at, end_at)` → commit/return `200` no-op (`version` unchanged) | booking row | Department-then-booking is the global order; serialises cancel, change, start, and reassignment |
| 5 | Re-read `rulesFor(org)` (no department type deny-list in MVP) under `lockQuota`; check resulting duration ≤ `rulesFor(org).maxDuration` (`422 MAX_DURATION`) and `start > now` (`422`) | none | Closed-rule consistency under lock (`bookings-change-cancel-rest.md` precedence) |
| 6 | Quota: maximum simultaneity of the department on the new usage interval, **excluding this booking**, plus one, against `effectiveQuota` → 409 `QUOTA_EXCEEDED` (Q6: skip quota entirely for a new usage interval contained in the old one); the classifier reports quota before any vehicle refusal | none | Before vehicle locks: fail fast |
| 7 | Lock candidate vehicles and current vehicle in one ascending-id set; extend shared fleet API if needed (do not lock an omitted old vehicle out of order) | vehicles `FOR NO KEY UPDATE` (1 batch query) | I1; ascending ids avoid vehicle-vehicle cycles (WW-30's pattern) |
| 8 | Under the locks, on fresh rows: call `Availability.assign(request, facts)` once with facts built using the excluded booking id (so `RefusalClassifier` sees `currentVehicle` too); keep `currentVehicle` if in `ranked`, else `ranked.getFirst()` (BR20, D-17); none → `RefusalClassifier`: 409 `OVERLAP` or `VEHICLE_UNAVAILABLE`. Preserve stored type and use live operational facts; no department type deny-list | — | Ranking is WW-30's BR20 revision 2: gap ≥60 min group first (battery then gap), below 60 min gap then battery; stable ties |
| 9 | `UPDATE booking SET start_at, end_at, blocked_until, quota_end, no_show_deadline (BookingDeadlines), vehicle_id, rule snapshot, version=version+1` under per-candidate `SAVEPOINT` (on `23P01` try next ranked candidate, else `409 OVERLAP` + metric) | booking write | Exclusion constraint (`23P01`) stays the last safeguard |
| 10 | Commit → 200 (+ `VEHICLE_CHANGED` warning if the vehicle changed) | — | A refusal anywhere rolls back; no fleet write exists in a change, so rollback restores everything |

A change touches no fleet state because it requires `now < start_at` and a new start strictly in the future: the vehicle is AVAILABLE and no window is open on either old or new vehicle.

### 3.4 Batch cancel for the port (`cancelBookingsWithoutTrip(subject)`; WW-30's `cancelAllOf`)

WW-30 builds and tests the adapter; this is the lock sequence it shares with `cancelOne`. It runs in the caller's transaction (`Propagation.MANDATORY`) after the caller holds account `UPDATE` and, for the last-Client-Manager guard, organization `UPDATE`.

1. `SELECT id, vehicle_id FROM booking WHERE subject=:s AND status='CONFIRMED' ORDER BY id FOR UPDATE` (all, ascending).
2. After WW-87: the `STARTING` attempts of those bookings, ascending.
3. Distinct vehicle ids ascending, `findByIdForUpdate` each (I2).
4. One `UPDATE … SET status='CANCELLED', cancel_reason='PERSON_UNAVAILABLE', status_changed_at=:now … WHERE id = ANY(:ids) AND status='CONFIRMED'`; then (WW-87) `releaseReservation` per vehicle, attempts to `START_FAILED`, `requestRelease` per attempt; return the number of rows updated. A repeat finds none and returns 0.
5. No department lock, for the reason above. `STARTED` bookings are skipped (the caller has refused `ACTIVE_TRIP` already; skipping is defence in depth).

### 3.5 Interleavings and why none cycles

| Pair | Outcome | Mechanism |
|---|---|---|
| cancel vs cancel (same booking) | one transition, the rest replay 200 | second waits on the booking lock, sees `CANCELLED` (step 3) |
| cancel vs create (same vehicle) | create first: create holds V, its exclusion check sees B still `CONFIRMED` (cancel has only locked B), create refuses with `OVERLAP` (time-blocked only, official BR1), releases V, cancel proceeds. Cancel first: create waits for V, then sees `CANCELLED` and may take it | I1: cancel writes only after it holds V; create never holds a booking row lock |
| cancel vs start (WW-87) | exactly one: cancel wins, start refused; or start wins, cancel 409 `BOOKING_IN_PROGRESS`; or start Tx1 committed (`STARTING`), cancel fails the trip | start takes account SHARE; both then lock booking → trip → vehicle (ledger last), cancel has no account lock |
| cancel vs no-show job | exactly one of `CANCELLED` / `RELEASED` | both lock the booking first; loser re-reads status |
| cancel vs window-opening job | job re-reads under the booking lock, sees `CANCELLED`, does not reserve | WW-87 requirement (dependencies contract) |
| cancel vs reassignment (swap) | serialised on the booking; `reassignBooking` (`REQUIRES_NEW`, called with no lock held) sees `CANCELLED` → `SKIPPED` | booking → vehicles ascending in both |
| change vs create | one gets the vehicle slot, the other `OVERLAP` (or another vehicle if one fits) or `QUOTA_EXCEEDED`; same department serialises on the department lock before any vehicle lock | dept lock; vehicles ascending; exclusion constraint |
| change vs change (same booking) | serialised on booking; second validates against the first's result, or `BOOKING_VERSION_CONFLICT` | booking lock |
| change vs quota change (WW-23: organization SHARE → department UPDATE) | serialised on the department: the change is judged by whichever quota committed first; existing bookings are kept (BR2) | same order, no inversion |
| change vs allocation or removal (organization UPDATE → advisory → vehicle) | allocation waits until the change commits (it holds organization SHARE) | `lockQuota` rule: the change never upgrades to organization UPDATE |
| change or cancel vs relocation start (advisory → ticket → vehicle → `hasUnfinishedBooking`) | relocation refused while the booking exists; a vehicle in transit is skipped by the change | both end on the vehicle row; the booking path never takes the advisory lock |
| cancel vs deactivation (account UPDATE → org UPDATE → bookings → vehicles) | a cancel admitted by the role gate either wins or replays 200 after deactivation; batch skips an already-cancelled booking. A new request after deactivation gets 403 | booking → trip → vehicle → ledger; no account or department lock on owner cancel |
| change or cancel vs ticket open (advisory → vehicle → ticket) | ticket first: vehicle MAINTENANCE, change re-selects or refuses, cancel succeeds; booking first: ticket proceeds | vehicle lock; cancel tolerant (FR-016) |

This table is analysis, not evidence. XD-17 says deadlock freedom is shown by per-operation concurrency tests; see [test-strategy.md](test-strategy.md).

## 4. Failure behaviour

| Failure | Behaviour |
|---|---|
| Any refusal in a change | rollback; response 409/422/404; original row identical |
| Lock wait ends (`SET LOCAL lock_timeout`, SQLSTATE 55P03; or deadlock 40P01), surfacing as Spring's `PessimisticLockingFailureException`/`CannotAcquireLockException` (new code: nothing maps it today) | 503 `BOOKING_BUSY` + `Retry-After: 1`, nothing changed. `VehicleBusyException` (409 `VEHICLE_BUSY`) stays for fleet's optimistic version conflict |
| `releaseReservation` returns `NOT_RESERVED` or `NOT_APPLICABLE` | success, logged at debug; cancel proceeds |
| `releaseReservation` throws (technical) | whole cancel rolls back; the user retries; replay is safe |
| `Deposits.requestRelease` throws | rollback of the cancel (the ledger insert is in the same transaction) |
| Port batch throws | caller's deactivation rolls back entirely (`MANDATORY`) |
| SQLSTATE 23P01 in a change after the classifier accepted | 409 `OVERLAP`, metric `workwheels.booking.exclusion_violations` +1 and an alert; indicates an I1 bug |
| Stripe slow or down | 200 after booking and durable release intent commit; billing retries asynchronously (Q19); no Stripe call in transaction |

## 5. Migration plan

None, and no fallback: WW-31 adds no migration. Every column it uses is in WW-30's booking migration (named by purpose, number at rebase, XD-20), and WW-30 merges first.

## 6. Observability

New meters (Proposed; no subject or booking id tags; no organization tag, XD-18): `workwheels.booking.change{outcome=ACCEPTED|NO_OP|QUOTA_EXCEEDED|VEHICLE_UNAVAILABLE|MAX_DURATION|NOT_MODIFIABLE|VERSION_CONFLICT}`, `workwheels.booking.cancel{outcome=CANCELLED|REPLAY|IN_PROGRESS|RELEASED|ALREADY_USED}`, `workwheels.booking.cancel.batch{size}` histogram. The shared `workwheels.booking.exclusion_violations` stays 0. Per-route latency comes from `http.server.requests{uri}`; `workwheels.api.requests` is only the aggregate (no `uri` tag).

## 7. Security

Role gate on both routes (`SecurityConfiguration` entry for `EMPLOYEE`, owned by Francisco; same as WW-30's routes). Ownership inside the locking statement. RLS from WW-30's table. CSRF for browser sessions. Problem Details without personal data. No secrets. Logging: ids only, never subject names.

## 8. Rollout and implementation order

1. Contracts agreed (Q9–Q13, Q15): `AccountGuard`, `releaseReservation`, `Availability` with `excludeBookingId`.
2. WW-30's first PR merges first (any `booking..` class fails ArchUnit until both ports exist): table, `Availability`, adapter, `BookingCancellation.cancelAllOf`.
3. **WW-31**: `cancelOne`, `ChangeBooking`, the two routes, idempotent replay, port semantics tests, concurrency tests. Build order WW-30, then WW-29/WW-31/WW-87 in parallel, then WW-88.
4. Integrate WW-87/88 (#162) when available (reuse batch cancellation and `productTripStatusOfBooking`): the `STARTING`-trip branch and the no-show/start races (tests R1, R15).

See [integration-notes.md](integration-notes.md) for inspected upstream SHAs, verified interfaces, reuse deltas, and integration risks. This is a proposed sequence, not a dependency merge or implementation claim.

## 9. Risks

| Risk | Mitigation |
|---|---|
| WW-30 builds `Availability` without `excludeBookingId`, forcing a duplicate query | Q12; add an optional self-exclusion to existing BookingStore query/fact builders, with existing callers using no exclusion; no parallel query |
| Cancel after WW-87 must call code that does not exist yet | reuse the actual WW-87/88 implementation after integration, test the real paths; see integration notes (tasks T040, T061 marked blocked) |
| `requestRelease` leaves a `SUCCEEDED` hold unreleased | Q10; test with a stub |
| Department lock contention on changes | accepted (ADR 0003); measure with the WW-30 k6 mix |
| Terminal state of `STARTED` booking | Q13 |
| Conflict between XD-17 table text and code | register fix proposed (Q15) |

## 10. Constitution check

1. QA process: Gherkin per AC, unit tests on the pure domain, integration tests for adapters. Pass (planned).
2. Domain isolation: domain package framework-free; cross-module only through `api`. Pass (planned; relies on the A-additions being exposed in `fleet.api`).
3. Scope: only the two use cases and the port; BR26 extension, UI and manager cancel are excluded and named. Pass.
4. Testing integrity: oracles by an independent designer; no assertion weakened. Pass (planned).
5. Secrets and privacy: none used; synthetic data. Pass.
