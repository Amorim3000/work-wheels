> Status: **Draft / Pending independent approval.** Designed only, not executed. Companion of [features/WW-31-modify-cancel.feature](features/WW-31-modify-cancel.feature). Oracles come from BR1, BR2, BR9, BR21, BR22 and the ACs; no lock order or schema is assumed.

# WW-31 — Concurrency, isolation, idempotency and failure design

## Technique (valid for any implementation)

- Real PostgreSQL (Testcontainers), application connected as a non-superuser role without RLS bypass (check at start: not superuser, `rolbypassrls = false`), real transactions, a deterministic clock. No mocks of repositories.
- **Forced interleaving.** Each operation runs in its own thread. A probe connection or a latch at a named service point (after the booking is read, before commit) holds the first operation while the test polls `pg_stat_activity` until the second backend waits (`wait_event_type = 'Lock'`) or until a 5 s timeout fails the test. Run each pair in both orders. Because no lock is assumed, a pair where nothing waits is accepted: then the invariants alone decide.
- **Free race.** Then 100 repetitions per pair with one `CountDownLatch` releasing all threads, fresh rows each repetition, a fixed seed for any choice of times, plus a bounded retry only for SQLSTATE `40001` if the implementation itself retries (otherwise `40001`/`40P01` fails the test; deadlock `40P01` always fails).
- **Oracle on committed data** read in a new transaction in system scope: booking status and columns, vehicle blocked intervals, per-department simultaneity, ledger entries, trip state. The HTTP answers are checked against the allowed set only.
- **Flakiness control.** No sleeps for synchronisation; latches and wait-event polling only. Assertions never depend on which request won, only on the set of allowed final states. Fresh ids per repetition; the test fails (not skips) on a timeout.
- **Global invariants (checked after every case, cheap SQL):**
  I1 no two ACTIVE (`CONFIRMED`/`STARTED`) bookings of one vehicle have overlapping `[start, end + buffer)`;
  I2 for every department and every instant, the number of ACTIVE bookings covering it ≤ the effective quota at the time each was accepted (never exceeded by a **new** acceptance; lowering never cancels);
  I3 a booking is in exactly one status; `CANCELLED` and `RELEASED` are terminal and never overwritten;
  I4 `CANCELLED` ⇒ no quota counted, no vehicle blocked, no trip `IN_PROGRESS`;
  I5 usage never negative and equals the number of ACTIVE bookings covering the instant;
  I6 side effects (vehicle release effect, `DEPOSIT_RELEASE`, notifications) count ≤ 1 per cancelled booking.

## Concurrency cases

| # | Pair | Setup | Attempts / sync | Allowed outcomes (oracle) | Not allowed |
| ---: | --- | --- | --- | --- | --- |
| C1 | cancel ‖ cancel (N = 50) | one CONFIRMED booking, quota 1 of 1 | 50 threads, one latch, 20 repetitions | all 200 with equal bodies; one transition; usage 0 | usage < 0; two `cancelledAt`; 2 release effects; 40P01 |
| C2 | cancel ‖ create same vehicle and slot | single vehicle, quota 1 | 100 × both orders | cancel 200; create accepted, or refused OVERLAP (`@pending_po`; was VEHICLE_UNAVAILABLE) / QUOTA_EXCEEDED; a retry after both succeeds | I1/I2 broken; the creator accepted while the old booking still active |
| C3 | cancel ‖ create, other vehicle, same department at quota | two vehicles, quota 1 | 100 | same as C2 | quota exceeded at any instant |
| C4 | change ‖ create onto the same target slot | single vehicle | 100 × both orders | exactly one holds the vehicle at the target; the other 409 OVERLAP (`@pending_po`; was VEHICLE_UNAVAILABLE) | both hold; the booking lost both old and new |
| C5 | change ‖ create onto the last quota slot | quota 1 at target, two vehicles | 100 | exactly one succeeds; other QUOTA_EXCEEDED | simultaneity 2 |
| C6 | change ‖ quota lowered by the client manager | quota 2→1 | 100 × both orders | (change 200, quota 1, booking kept) or (change 409, original) | change accepted after the lowered quota was visible to it; existing bookings cancelled by the lowering |
| C7 | change ‖ vehicle withdrawn (maintenance/deactivation) | vehicle of booking, an equivalent exists | 100 | change moves to equivalent or refuses; booking never ends on a withdrawn vehicle without a warning/reassignment mark | I1; silent loss |
| C8 | cancel ‖ change (same booking) | free target | 100 × both orders | cancel 200 always; final CANCELLED; change applied-then-cancelled or 409 BOOKING_CANCELLED | final CONFIRMED after cancel 200 |
| C9 | change ‖ change (same booking, X=15:00+60, Y=17:00+90) | | 100 | final interval is X or Y whole; quota/vehicle hold only that | mixed values (15:00+90, 17:00+60); leftovers |
| C10 | change A→B slot ‖ change B→A slot | two bookings, one vehicle | 100 | each ends 200 or refused; I1 holds | 40P01; both refused forever on a free system (livelock check: a serial retry succeeds) |
| C11 | cancel ‖ start trip | open window, can pay | 100 × both orders | (CANCELLED, no trip, no hold) or (STARTED, IN_PROGRESS, cancel 409 BOOKING_IN_PROGRESS) | CANCELLED with trip IN_PROGRESS; hold with no trip |
| C12 | change ‖ start trip | start near | 100 | (changed, start refused) or (started, change 409 BOOKING_IN_PROGRESS/WINDOW_OPEN) | started with moved interval |
| C13 | cancel ‖ no-show release at the deadline | now = start + 15 min | 100 × both orders | exactly one of CANCELLED/RELEASED; loser answers per contract; no charge | both timestamps set; terminal status overwritten |
| C14 | deactivation (person cancel) ‖ own cancel ‖ new booking | marta with one booking | 100 | each booking cancelled once; count consistent; no CONFIRMED booking of marta after deactivation commits | booking created after deactivation committed; count 2 for one booking |

Plus (not pairs): quota-lowering with N concurrent changes (C6 with 10 changers) and a 1,000-interleaving soak per pair of C2, C4, C5, C8, C10 and C11 in a nightly job; target "no 40P01 in 1,000 interleavings" (SC-003).

## Idempotency, retry, restart and failure injection

| # | Case | Method | Oracle |
| ---: | --- | --- | --- |
| F1 | cancel replay after answer is lost | client retries with identical request | 200 same body, original `cancelledAt`; I6 |
| F2 | replay after another user took the slot | joao books after the first cancel, then marta repeats | joao's booking and usage unchanged |
| F3 | crash/exception after the status write but before vehicle release | inject exception in the vehicle-release step | cancel is all-or-nothing: either (CANCELLED and vehicle released) or (CONFIRMED and vehicle held); never CANCELLED with vehicle still blocked |
| F4 | exception after quota/vehicle write during a change | inject after each persistence step in turn | booking identical to the pre-change snapshot (SC-002) |
| F5 | process restart between cancel and deposit void | kill the app, restart | hold voided exactly once by the reconciliation; booking CANCELLED (P-4, `@pending_afonso`) |
| F6 | deposit provider unreachable, then back | fake provider returns error twice | void once; no double release; duplicate provider callbacks ignored |
| F7 | no external call inside the cancel transaction | spy on the provider client + transaction state | zero calls while the transaction is open (FR-017) |
| F8 | deactivation transaction fails after the person cancel | inject exception | all bookings still CONFIRMED, account still active |
| F9 | clock boundaries | fixed clock at start−1 s, start, start+1 s, deadline | cancel/change decisions per feature rows; one `now` per request |
| F10 | same cancel twice with idempotency header (if WW-30 adds one) | | not designed: no source says it exists |

## Isolation cases

| # | Case | Oracle |
| ---: | --- | --- |
| I-1 | Org-A user cancels / changes an Org-B booking id | response equals an unknown id apart from `instance`; Org-B rows unchanged |
| I-2 | same department name "Sales" in both organizations | cancel in Org-A changes only Org-A usage; Org-B usage constant |
| I-3 | change of an Org-A booking cannot select an Org-B vehicle (even free) | 409 if no Org-A vehicle fits |
| I-4 | colleague of the same department (marta vs joao) | denial, no data, no change |
| I-5 | other hub, other type vehicles never chosen as swap | 409 |
| I-6 | bearer token and browser session give the same result; CSRF missing on browser POST/PATCH | 403/denied, no change (ADR 0014) |
| I-7 | person-level cancel for Org-A subject leaves Org-B bookings untouched | per feature |
| I-8 | response bodies and Problem Details contain no personal data of another user | schema/regex check on 404, 403, 409 bodies |
| I-9 | database role cannot bypass tenant filtering (negative probe with a raw session without tenant context returns zero booking rows) | zero rows |
| I-10 | unknown-id vs foreign-id timing is not compared (not testable reliably); excluded on purpose | — |

## Property-based (jqwik) statements, pure domain only

P1 for any CONFIRMED booking, `cancel` returns CANCELLED and `cancel(cancel(b)) = cancel(b)` (same `cancelledAt`).
P2 for any booking sets and any change request, `accepted ⇔` (duration ≤ max ∧ start in `(now, now+30 d]` ∧ no other ACTIVE booking of the chosen vehicle overlaps `[start, end+buffer)` ∧ department simultaneity of others over `[start, end)` < quota); the change never reads the booking's own old interval.
P3 a refused change returns a state equal to the input state (all fields).
P4 an accepted change preserves id, owner, department and keeps `end = start + duration`.
P5 for any sequence of creates, changes and cancels, usage at each instant equals the count of ACTIVE bookings covering it, and is never negative.
P6 boundary generators: end+buffer = next start accepted, one minute less refused; duration = max accepted, +1 refused; start = now+30 d accepted, +1 s refused.

## Metamorphic relations

M1 cancelling a booking is equivalent for others to the booking never having existed (availability and quota queries equal).
M2 change then change back to the original values leaves an observable state equal to the original (no drift, `version` aside).
M3 shifting every instant of a scenario by the same offset (including across a DST change in a local zone) leaves all outcomes unchanged.
M4 adding bookings of another organization leaves every outcome unchanged.
M5 raising the quota by one never turns an accepted change into a refusal; lowering the maximum duration never turns a refusal into an acceptance.

## Stateful / model-based sketch

State: set of bookings {id, owner, dept, vehicle, [start,end), status}, vehicles, quotas, clock. Actions: create, change(owner, id, start?, duration?), cancel(owner, id), advance clock (open window, no-show job), start trip, end trip, lower quota, withdraw vehicle, deactivate account. The model is a trivial in-memory function of BR1, BR2, BR3, BR9, BR21, BR22, BR26 (no code shared with the product). After each action compare: response class and code (allowed set), booking list, usage per instant, vehicle blocked intervals. Run 200 random sequences of 30 actions with a fixed seed; shrink to the minimal failing sequence.

## Mutation-testing targets (PIT, by rule)

Rules whose mutants must be killed: the buffer boundary (`<` vs `<=`, ±1 minute, both before and after a booking), the half-open interval end, quota comparison (`<` vs `<=`, adjacent intervals), maximum duration comparison, horizon comparison, excluding the booking itself from its own checks, "release only when the transition happened" (removing the guard that stops a second release), the status guard for in-progress bookings, owner check, tenant filter, "keep original on refusal" (any early write before validation), cancel replay returning the original `cancelledAt`, the no-show deadline recomputation on change, the count returned by the person-level cancel. Target mutation score ≥ the QA manual threshold for the domain package; survivors reported, not waived.
