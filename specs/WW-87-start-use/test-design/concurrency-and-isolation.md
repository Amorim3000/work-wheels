> Status: **Draft / Pending independent approval.** Independent test design, 2026-12-13. Designed, not executed, not approved. Nothing here is a result.

# WW-87 — Concurrency, failure injection, restart, SLO7 and isolation: test design

Derived from the Jira acceptance criteria, the Product Specification (BR4, BR5, BR12, BR14, BR19, BR21, SLO7, Table 3.8), decisions D-03, D-05, D-08, D-16, P-3, P-4, P-5 and the public contracts. No expected value here depends on how the start is implemented. Where an outcome is a free choice of the implementation, the oracle is an **invariant**, not a result (marked INV).

## 1. Harness rules (apply to every case)

1. **Real PostgreSQL** (Testcontainers), the real application context, the real migrations. H2 or mocks of the repositories are not accepted for any case in sections 2, 4, 5, 6, 7.
2. **Assertions on committed data only**, read through a **separate** JDBC connection that uses the *application's* database role for tenant tests and a *privileged* role only for the global invariant queries. Never read through the code under test.
3. **Provider layers.** Cases marked `[stub]` run against the HTTP stub of the payment provider's API. The stub is a test dependency with its own control API: release a held answer, inject a fault per call, read counters and a request log. The stub is *not* an oracle for the provider's behaviour (see section 8). No case here runs against the real provider; the opt-in test-mode cases are listed in section 9 and are never executed in default CI and not now.
4. **Time.** The application clock is injected and moved by the test. No `Thread.sleep` to wait for a state. A condition is awaited by polling the committed data with a bounded timeout (10 s) and fails with the last observed state.
5. **Synchronisation.** Concurrent actors start behind a `CyclicBarrier` (all threads parked, then released together). Where one actor must be *inside* an operation when another acts, the test uses (a) the stub's **held answer** (the provider call is open and does not answer until the test releases it) or (b) a **conflicting row lock** taken by the test on a row the operation must update (vehicle, booking), released by the test. Both are black-box: no seam in production code and no test-only flag in production code.
6. **Determinism.** Every random choice (delays, fault schedule, interleaving order) comes from a seed printed on failure; the failing seed is re-run first in the next run. Repetition counts: 100 for races between two actors, 200 for the no-show deadline race (SC-3), 20/100 for N-way start storms. Race tests are **not** retried on failure; a failure is a finding.
7. **Isolation of runs.** Each repetition uses fresh bookings, vehicles and employees (unique identifiers `WW-TEST-87nn-<run>-<i>`), so one repetition cannot hide another's duplicate.
8. **Global invariants** (section 3) are evaluated after **every** test in this document, not only the ones that mention them.
9. **Self-validation of each race**: every race test also reports how many repetitions ended in each *allowed* outcome. A race in which one outcome never occurred in 100 repetitions is flagged "not exercising the race" (a warning for review, not a failure), because a barrier that always lets one actor win proves nothing.

## 2. Concurrency cases

Actors: **S** start, **R** no-show release (clock job), **W** window tick (clock job), **C** cancellation, **M** blocking ticket (maintenance), **X** relocation start, **D** vehicle deactivation, **U** account deactivation, **Q** reassignment of the booking to another vehicle, **K** reconciler.

| Id | Scenario | Setup | Actors, N, synchronisation | Allowed outcomes | Invariants asserted on committed data | Expected counts |
|---|---|---|---|---|---|---|
| C-01 | A6.08, A6.08b | one `CONFIRMED` booking, clock at the deadline instant, accepting provider | S and R, 200 repetitions, barrier | (a) trip active, booking `STARTED`; (b) booking `RELEASED`, no trip | INV-6 xor; INV-3 (b ⇒ 0 funds held after reconciliation; a ⇒ 1); INV-4; no vehicle `IN_USE` or `RESERVED` for a `RELEASED` booking | both outcomes expected to occur; never both; 0 violations in 200 |
| C-02 | A6.09 | held answer, S at 14:14:59 | S inside the provider call, clock moved to 14:15:00, R runs, then answer released | (a) `STARTED` with hold; (b) `RELEASED`, hold voided | as C-01 | 0 funds held on a released booking |
| C-03 | A4.03, A4.04 | one booking | S × N (2, 20, 100) identical, barrier | exactly one 201; others 200 or 409 `PAYMENT_PENDING`; never 5xx | INV-1, INV-2, INV-11; hub occupancy −1 once | 1 trip, 1 ledger entry, 1 PaymentIntent |
| C-04 | A3.10 | no booking, same idempotency key | immediate-use × 20, barrier | exactly one 201; others 200 or 409 `PAYMENT_PENDING` | one booking, one trip, one ledger entry | 1, 1, 1 |
| C-05 | A2.10 | two bookings, one spare vehicle | S1 and S2, barrier, 100 repetitions | exactly one swaps in; the other 409 `VEHICLE_UNAVAILABLE` with no ledger entry | INV-4; INV-3 total = 1 | 1 funds held in total per repetition |
| C-06 | A5.05 | one booking | owner S and intruder S, barrier | owner 201, intruder 404 | INV-1; attribution to the owner's department | 1 entry |
| C-07 | X.01, A2.12 | booking, spare vehicle, held answer variant | S and M, barrier (100) and held-answer variant | trip on vehicle (spare or original if M lost), never `IN_USE` + `MAINTENANCE` | INV-4 `IN_USE ⇒ no blocking ticket open`; INV-2; INV-3 | 1 deposit or (no trip and 0 deposits) |
| C-08 | X.02 | vehicle at hub, booking with window open, relocation ready to start | S and X, barrier, 100 | trip active xor vehicle in transit | no vehicle both `IN_USE` and in transit; INV-4, INV-7 | exactly one of the two |
| C-09 | X.04, X.05 | booking, vehicle `RESERVED` | S (held answer) and D, then release; also S and D barrier ×100 | vehicle never `IN_USE` once inactive; swap or refuse | INV-4; vehicle inactive ⇒ not `IN_USE` unless the trip began first and D was refused | INV-3 |
| C-10 | A8c.06 | booking, held answer | S in flight, C and answer release at the same instant, ×100 | `STARTED` with hold (cancel refused) xor `CANCELLED` with hold voided | INV-6, INV-3, never `CANCELLED` with an active trip | 0 violations |
| C-11 | A8c.08 | booking, held answer | S in flight, U (deactivate account), release | deactivation refused (active trip) xor account deactivated with no trip and no hold | never a deactivated account with an active trip; INV-3 | 0 violations |
| C-12 | A7.07 | booking, window opens | W and C, barrier, 100 | booking `CANCELLED`, vehicle `AVAILABLE` after the next tick | INV-5: vehicle `RESERVED` ⇒ a `CONFIRMED` booking with open window | 0 stranded reservations |
| C-13 | A7.08 | booking, window opens | W and M, barrier, 100 | vehicle `MAINTENANCE` | INV-5; vehicle never `RESERVED` with an open blocking ticket | 0 |
| C-14 | X.07 | held answer | S in flight and Q (reassignment) | trip on exactly one vehicle | INV-4: exactly one vehicle `IN_USE` for the trip, the other not reserved for the booking | 1 deposit |
| C-15 | A8c.02, R.05 | pending hold, booking ended | K × 2 instances × 10 runs, barrier | one void executed | stub counters | 1 executed cancellation, 0 creations after the end |
| C-16 | A8b.04 | held answer | S1 in flight, S2 arrives | S2 answers 409 `PAYMENT_PENDING` immediately (does not wait for the provider) | stub: 1 creation | S2 latency < 1 s while the provider is still held (assertion on elapsed time of S2 only, with a generous bound; informational, not a gate) |
| C-17 | A6.10 | pending hold, booking expires | R and K and S (retry) at the same instant, ×100 | `RELEASED` with hold voided, or `STARTED` with hold | INV-3, INV-6 | no active hold on a released booking |
| C-18 | I.05 | two bookings, two vehicles | S1 and S2, barrier | two independent trips | distinct ledger entries, holds | 2 and 2 |
| C-19 | A6.04, R.04 | one expired booking | R × 2 instances, barrier ×50 | `RELEASED` once | one lifecycle history row per real change | 1 row |
| C-20 | A1.03, A1.04 | held answer, random delays | reader polls committed data every 5 ms while S runs | trip never active before the hold is recorded accepted | INV-2 evaluated on **each poll** | 0 polls with a violation |

Notes.

- **C-16 latency bound.** The requirement is "a concurrent start answers at once" (FR-87-08 in the spec, an engineering decision). It is not in the Jira ACs; the oracle (second request does not create a second hold, and does not wait for the first provider answer) is kept because an implementation that blocks the second request on the provider would hold a database lock across a provider call, which the lock-order rule forbids. Mark the *latency* assertion `@pending_afonso`.
- **C-17** is the only case with three actors. If it proves flaky because of a barrier artefact, split it into R+K and R+S; do not loosen the invariants.
- Cases that need other stories (C-08 needs WW-33, C-10 needs WW-31, C-09 needs WW-28 for deactivation) are tagged `@needs_WW-nn` in the feature and run only when that story exists.

## 3. Global invariants (checked after every test)

All are statements about **committed state**; none mentions how the system is built.

| Id | Statement |
|---|---|
| INV-1 | For every (trip, charge kind) there is at most one ledger entry. |
| INV-2 | A trip that is active (`IN_PROGRESS`) has a deposit-hold ledger entry recorded as accepted, and the provider reports funds held for it. (BR12, D-16, AC1) |
| INV-3 | For every booking, the number of deposits for which the provider reports funds held is at most 1 at every observation; it is 0 for a booking that ended without a trip once the reconciler has nothing left to do. (AC8c, AC4) |
| INV-4 | A vehicle is `IN_USE` if and only if exactly one active trip references it; an `IN_USE` vehicle has no current hub; a vehicle has at most one active trip. (D-05) |
| INV-5 | A vehicle is `RESERVED` only if exactly one `CONFIRMED` booking assigned to it has an open window (after the next clock tick). It is never `RESERVED` or `IN_USE` while a blocking maintenance condition is open or while it is in transit. (FR-O3, BR18, D-05) |
| INV-6 | A booking is `STARTED` if and only if it has (or had) a trip that reached `IN_PROGRESS`. A `RELEASED` or `CANCELLED` booking never has an active trip, never gains one, and has no funds held. (AC6) |
| INV-7 | For every hub, occupancy = number of vehicles whose current hub is that hub, and occupancy ≤ capacity. (D-05, BR11) |
| INV-8 | After the reconciler has run to quiescence there is no ledger entry still `PENDING` for a booking that ended without a trip. A `PENDING` entry for a live booking is allowed only while its retry is possible. (AC8, P-4) |
| INV-9 | This story never captures funds and never charges a fee: captured amount is 0, no fee attributed to a department for a cancelled, released or refused booking. (BR21, BR12) |
| INV-10 | The organisation of a trip, its booking, its vehicle and its ledger entries is the same. (XD-16) |
| INV-11 | At the provider, at most one PaymentIntent exists per trip (stub counter) and at most one cancellation is executed per PaymentIntent. (SLO7, D-08) |

Provider-neutral invariants (INV-2, INV-3, INV-9) read the provider through one adapter: the stub's counters in CI, the provider's own API in the opt-in test-mode run.

## 4. Failure-injection matrix (all `[stub]`)

Operations of the hold, as seen from outside: **create the hold**, **confirm it**, **look it up**, **void it**. Faults per call: F1 answer delayed beyond the client timeout *after* executing; F2 delayed beyond the timeout *without* executing; F3 connection reset *after* executing; F4 reset *before* executing; F5 HTTP 500 *after* executing; F6 HTTP 500 *before* executing; F7 HTTP 409 (same operation still running); F8 HTTP 429; F9 malformed body; F10 unreachable (every request).

| Operation | Fault | User-visible result | Ledger | Provider state after retry or reconciliation | Scenario |
|---|---|---|---|---|---|
| create or confirm | F1, F3, F5 | 409 `PAYMENT_PENDING`; retry → 201 | `PENDING` then accepted | exactly 1 hold | A8b.01, A8b.02 |
| create or confirm | F2, F4, F6 | 409 `PAYMENT_PENDING`; retry → 201 | `PENDING` then accepted | exactly 1 hold | A8b.01, A8b.02 |
| create or confirm | F7, F8 | 409 `PAYMENT_PENDING` | `PENDING` | 0 or 1 hold, never 2 | A8b.01 |
| create or confirm | F9 | 409 `PAYMENT_PENDING` (never a trip on an unvalidated body); no provider data in the response | `PENDING` | unchanged | A8b.09 |
| create or confirm | F10 | 409 `PAYMENT_PENDING` or 503, bounded retries | `PENDING`, at most 1 entry | 0 | A8b.06 |
| void | F1, F3, F5 | none (background) | eventually final | 0 funds, 1 executed cancellation | A8c.04 |
| void | F2, F4, F8 | none | eventually final | 0 funds, 1 executed cancellation | A8c.04 |
| void | idempotency keys forgotten | none | final | 0 funds, no creation | A8c.05 |
| any | request after the booking ended | 409 `BOOKING_*` | unchanged | no creation | A8c.07, A8c.03 |

Expected counts are the invariants INV-1, INV-3, INV-11. The matrix is exhaustive over operation × fault where the pair is physically meaningful; "executed" faults require the stub to execute the operation and then fail the answer, which is the only way to produce a *lost response* and is the source of the duplicate-payment risk the story exists to prevent.

## 5. Sequence matrix behind L.01 (ledger invariant over arbitrary histories)

Generate random sequences from the alphabet `{S start, S retry, T timeout injected, F refusal injected, P restart, K reconcile, R release, C cancel, W tick, N advance clock 1–600 s}` with seed, length 3–25, 500 sequences per run (jqwik-style, see `properties-and-models.md` P-1). After each sequence run the reconciler to quiescence and evaluate INV-1 to INV-11. A counter-example is shrunk and stored with its seed. The same model is the stateful test sketch of `properties-and-models.md` section 3.

## 6. SLO7 protocol and its negative control

**Requirement.** "0 duplicate ledger entries after 100 forced retries and timeouts" (SLO7), setup "a stub of the provider's HTTP API (or test mode) that fails and times out" (P-5).

**Definitions.** A *forced event* is one injected fault from the matrix in section 4 on one provider call, or one client retry of a start request issued while the previous request's outcome was unknown. The run counts events *as observed by the stub* (faults actually delivered and retries actually received), never as scheduled.

**Run.**

1. Real PostgreSQL, real application context, the stub; clock fixed.
2. 60 bookings (so at least 50 trips reach the provider), each driven by a scripted client that retries according to the answer it gets. Seeded schedule (seed `87100`, also run with 2 other fixed seeds) assigns faults F1–F8 to operations so that the total delivered is **at least 100 faults and at least 100 retries** (target 150 of each to leave margin). Include: 20 bookings with 100 parallel identical requests each for the first 10 of them; 10 runs with an application restart between the provider's execution and the next request; 10 runs where the booking ends without a trip while a hold is unresolved.
3. Quiesce: run the reconciler and the clock job until nothing changes.

**Oracle (independent of the implementation).**

- O-1 ledger: `SELECT trip, kind, count(*) … HAVING count(*) > 1` returns no row.
- O-2 provider (stub counters): for every trip exactly 1 PaymentIntent if the provider was ever reached; at most 1 executed confirmation and at most 1 executed cancellation per PaymentIntent.
- O-3 final state consistency: trip active ⇔ one hold recorded accepted and one held at the provider; booking ended without a trip ⇔ 0 funds held.
- O-4 harness validity: delivered faults ≥ 100, retries ≥ 100, trips reaching the provider ≥ 50, each fault type F1..F8 delivered at least 5 times, and for each operation kind at least 5 occurrences, observed in the real run, of "operation executed, answer lost, then resolved without a second execution". For `create` the resolution is a retry with the same key; for `confirm` and `cancel` it is a look-up of the intent followed by at most one further call (QA review 2026-12-18: a 5xx or a lost answer is not resolved by resending the same key, see handoff "Pending outside the implementation"). Otherwise the run is **invalid**, not green.

**Negative control (required by the protocol; without it a green run proves nothing).**

- NC-1 *Oracle self-test* (L.04): a synthetic ledger with a duplicated (trip, kind) and a synthetic stub log with two PaymentIntents for one trip must be flagged by O-1 and O-2.
- NC-2 *Control client* (L.03): a **test-only** client (kept in test sources, never in production code) that sends the same sequence of start requests to the **same** stub but is deliberately wrong: it creates a new PaymentIntent on every retry, uses no idempotency key and writes no ledger intent. Under the **same** seeded fault schedule it must be reported as producing ≥ 1 duplicate. If it reports 0, the schedule does not reach the window in which duplicates arise (a lost answer followed by a retry), and L.02 is blind.
- NC-3 *Weaker ablation, informative only* (not a pass criterion): the same real application with the idempotency header stripped from outgoing requests by a test proxy. The real application may still avoid duplicates through its own ledger, so 0 duplicates here is **not** a failure of the oracle; ≥ 1 would show the provider-side key is what protects against that fault. Record the result, do not gate on it.

This differs from "same harness with the key header removed must be detected" because that control can legitimately show 0 duplicates for a correct application (the application-level ledger may be the protection), which would make the control look broken when it is not.

**Baseline.** The run is only a baseline for SLO7 if O-4 holds and NC-1, NC-2 pass. The stub's fidelity (does the real provider replay the same answer for the same key, does it remember keys for 24 hours) is **provider-dependent: verify in test mode** (section 9). A green stub run is not acceptance evidence for the provider.

## 7. Restart and crash-point design (no seams in production code)

The application is "stopped" by closing the Spring context while the database container and the stub keep running, then starting a new context against the same database and stub. The *point* of the stop is reached black-box:

| Point (observable boundary) | How the test reaches it | Resume checks |
|---|---|---|
| P1 intent committed, provider not yet called | the stub **holds** the create request without executing; wait until the ledger shows the intent `PENDING`; stop the application; then the stub drops the held request | INV-8, INV-1; a retry creates exactly one hold; or the booking ends and the entry is closed with 0 provider holds |
| P2 provider executed the hold, answer not read | stub executes then holds the answer; stop the application; the stub drops the answer | the hold exists at the provider; after restart it is found and recorded, never duplicated; retry → trip active with 1 hold; or release → voided |
| P3 answer read, ledger update not committed | a conflicting lock on the ledger row taken by the test blocks the update; stop; release the lock | same as P2 |
| P4 ledger accepted, trip not activated | a conflicting lock on the **vehicle** row blocks the activation transaction; stop the application | no half-started trip; retry activates without a second hold; release voids |
| P5 void executed, ledger not updated | as P3 on the release entry | no second void executed; ledger final |
| P6 trip activated, response lost | drop the HTTP response (client closes after sending) | retry → 200 same trip |

For each point two continuations are tested: **the user comes back** (retry succeeds, one trip, one hold) and **the user never comes back** (booking released at the deadline, nothing held). Scenarios R.01 to R.05.

## 8. What the stub cannot prove (limits)

- It emulates what the story's design assumes about the provider. If the provider does not save and replay answers per key, or lets a cancelled hold be cancelled again silently, a green stub run says nothing about it.
- It cannot reproduce 24-hour key expiry without a configurable "forget after N seconds" switch (A8c.05 uses it); the real behaviour is **provider-dependent: verify in test mode**.
- Declines, authentication-required cards and amount rounding are provider behaviours; scenarios T.01 to T.07.

## 9. Layer 3 — Stripe test mode (opt-in, never executed now)

Rules: a person supplies a **test** secret key by environment variable; the run aborts if the key is not a test key; only the provider's documented test payment-method tokens; all PaymentIntents created by the run carry a run id and are cancelled at the end; nothing is captured; no real card; the run is **not** part of default CI and **not executed in this iteration**. Scenarios T.01–T.07 each end with the label *provider-dependent: verify in test mode*. Result of the run is attached to the story as acceptance evidence, with the stub run, and is never imported to Xray by this document.

| Test-mode check | Question it answers | Oracle if the answer differs |
|---|---|---|
| T.01 accepted hold is an uncaptured authorization | does "held" mean what BR12 needs? | the story's definition of "held" must be revised (spec finding) |
| T.02 declined, insufficient, authentication required | which fail as refusal vs need action | classification table changes; scenario A8a.02 |
| T.03 repeat/parallel creates 1 authorization | does the idempotency key do what D-08 assumes? | A4.04 and SLO7 rest on it |
| T.04 void then second void | is a repeated void harmless? | A8c.02, A8c.04 |
| T.05 replay with same / different parameters | does a replay return the first result? | stub contract |
| T.06 stub parity | stub = provider for the cases used | any mismatch invalidates stub results for that case |
| T.07 live key refused | fail-closed | none (local) |

## 10. Isolation cases

| Id | Scenario | Setup | Asserted on committed data | Expected |
|---|---|---|---|---|
| ISO-01 | A5.01, I.01 | bookings of Org-A and Org-B, employees of both | cross-tenant start, read of trip, ledger, booking → 404, identical body to an unknown id | 0 rows changed; no Org-A identifier in any Org-B response |
| ISO-02 | I.02 | two organisations with ledger and trips; **non-privileged** DB role | `SELECT` with scope Org-B returns 0 Org-A rows; with no scope 0 rows; `INSERT` of an Org-A row under scope Org-B rejected | RLS enabled **and forced** on every new table (ledger, trip, any attempt table). A privileged role makes this test meaningless; the connection must be the application role |
| ISO-03 | A5.01 | same-organisation colleague | start of another employee's booking | 404 (or 403 if PO decides Q-15), nothing changed |
| ISO-04 | A3.09 | same idempotency key, two employees, two organisations | keys are scoped by subject | independent results; one cannot read the other's result by guessing the key |
| ISO-05 | I.03 | expired booking with pending hold in each org | job bound to Org-A | Org-B untouched; then bound to Org-B releases its own |
| ISO-06 | A6.06 | org rules differ (no-show 15 vs 30) | per-organisation limit | each booking released by its own rule |
| ISO-07 | A7.09 | window tick for Org-A | vehicles of Org-B unaffected | 0 changes |
| ISO-08 | I.04 | provider request log | no employee name, e-mail, department name, vehicle identifier in provider payloads | 0 matches |
| ISO-09 | A8b.07 | key missing / not a test key | secret never in response, log lines or error details | 0 matches of the key string |
| ISO-10 | A5.05, C-06 | intruder and owner start together | intruder's request leaves no trace (no ledger row, no lock-induced delay beyond bound, no timing difference classifiable) | 404 only; timing is not asserted |
| ISO-11 | I.05 | two concurrent starts | no shared trip, entry or hold | distinct |
| ISO-12 | A1.11 | all non-EMPLOYEE roles, including ADMIN | 403 | 0 side effects. A cross-organisation role (ADMIN, technician) is not isolated by RLS; the role check is the only guard and must have its own regression test |

## 11. Flakiness controls (summary)

Fixed clock; barriers instead of sleeps; held answers and row locks as synchronisation points; bounded polling; seeds; unique identifiers per repetition; no shared mutable state between tests (container reused, data per test namespaced); stub reset between tests; the SLO7 harness validity check O-4 prevents green-by-accident; no automatic retry of a failed race test.

## 12. Risks the design cannot remove

- A race that the barrier cannot provoke (the window between two statements inside one transaction) is probabilistically covered. Counts of 100/200 are the agreed floor; the suite may use more locally. A mutation of the isolation or lock logic (see `properties-and-models.md` section 6) is the check that the races can fail.
- C-16's latency assertion and the lease behaviour are engineering decisions, not requirements.
- The meaning of "first start wins" at the deadline (F-11) is not fixed by Jira; only the exclusion is tested.
