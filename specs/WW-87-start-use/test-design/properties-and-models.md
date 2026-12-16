> Status: **Draft / Pending independent approval.** Independent test design, 2026-12-13. Designed, not executed, not approved.

# WW-87 — Properties, metamorphic relations, stateful model, PICT and mutation targets

Statements only; class and method names of the implementation are deliberately not used (they were not read). "Decision function" below means the pure rule "given the facts at the start instant, what is the outcome", which exists in some form in any correct implementation; the property tests reach it through the application service or through whatever pure function the implementation exposes, decided at implementation time.

## 1. Property statements (jqwik, one seed printed on failure, 1000 tries each unless stated)

Generators: `battery ∈ [0,100]`; `minimum ∈ [1,100]` per organisation (default 20); `age ∈ [0, 3·limit]` seconds with `limit ∈ [1, 3600]`; `noShow ∈ [1, 120]` minutes; `start` an instant (any offset, including both sides of the 2027-03-28 and 2026-10-25 changes); `now = start + offset`, offset ∈ [−1 day, +1 day]; `duration ∈ [−10, 300]` minutes; `maxDuration ∈ [1,240]`.

| Id | Property (for all generated inputs) | AC / rule |
|---|---|---|
| P-1 | After **any** sequence over {start, retry, timeout, refusal, restart, reconcile, release, cancel, tick, advance clock}, INV-1 to INV-11 of `concurrency-and-isolation.md` hold. (Model-based, section 3; 500 sequences of length 3–25.) | all |
| P-2 | **Battery boundary.** For a fresh reading, the vehicle is acceptable at start ⇔ `battery ≥ minimum`. | AC2, BR4 |
| P-3 | **Staleness.** A reading with `age > limit` is never acceptable, whatever the battery; a reading with `age ≤ limit` is acceptable ⇔ `battery ≥ minimum` (the instant `age = limit` is pending PO and generated as its own boundary example, not inside the property); a missing reading is never acceptable. | AC2, BR5, D-02 |
| P-4 | **Window.** A start is accepted ⇔ `start ≤ now < start + noShow` (half-open); `now < start` is refused as "window not open"; `now ≥ start + noShow` as "released". (For a booking with `end < start + noShow` the deadline is pending, XD-09: generate only `end ≥ start + noShow`.) | AC1, AC6, BR21 |
| P-5 | **Time zone invariance.** Shifting all instants by a constant, or re-expressing them in any offset, does not change the outcome of any property above. | AC6, ADR timestamps |
| P-6 | **Substitution soundness.** If the decision swaps the vehicle, the chosen vehicle satisfies every eligibility condition at the same instant (same organisation, hub and type; allowed for the department; active; not in maintenance; at the hub; fresh battery ≥ minimum; free for the booking range including the turnaround buffer). | AC2, BR20, D-17 |
| P-7 | **Substitution completeness.** If the assigned vehicle is not acceptable and at least one eligible equivalent exists, the outcome is a swap, never a refusal. If none exists the outcome is a refusal with no ledger row. | AC2 |
| P-8 | **No ledger row before eligibility.** A refusal for window, authorisation, vehicle or configuration produces 0 ledger rows and 0 provider requests. | AC2, AC5 |
| P-9 | **Duration.** Immediate use accepted ⇔ `1 ≤ duration ≤ maxDuration`; otherwise 0 bookings are created. (`duration = 0` and negative: validation; above max: `MAX_DURATION`.) | AC3, BR8 |
| P-10 | **Amount.** The amount sent to the provider and stored in the ledger equals the organisation deposit at the time the intent was recorded, and does not change over any number of retries and rule edits. | BR12 |
| P-11 | **Outcome mapping totality.** For every provider answer class (accepted, declined, requires authentication, timeout, reset, 5xx, 409, 429, malformed) exactly one of {trip active, `PAYMENT_REFUSED`, `PAYMENT_PENDING`} results, and only "accepted" yields an active trip. | AC8, D-03 |
| P-12 | **Tenant frame.** For any operation performed by a subject of organisation A, the committed state of every other organisation is unchanged. | XD-16 |
| P-13 | **Deposit conservation.** After quiescence, funds held at the provider = 10.00 EUR × (number of active trips) and 0 captured. | BR12, SLO7 |

## 2. Metamorphic relations (follow-up test = transformation of a source test; oracle = relation, no expected value needed)

| Id | Source → follow-up | Relation |
|---|---|---|
| M-1 | A start request → the same request repeated k ≥ 1 more times (sequentially, or concurrently) | final committed state is identical to a single start; responses after the first are 200 or `PAYMENT_PENDING`, never a second 201 (AC4) |
| M-2 | A start with an accepting provider → the same with one injected timeout (answer lost after execution) followed by a retry | same final state (one trip, one hold); the ledger differs only by retry counters (AC8b) |
| M-3 | A start → the same start preceded by a refusal and a successful retry | same final state as M-1's source; total holds ever active = 1 |
| M-4 | A scenario → the same scenario with all instants shifted by Δ, in another offset, or across a DST change | same outcome (P-5) |
| M-5 | A scenario → the same with organisation ids and department names permuted | same outcome; no cross-organisation effect (P-12) |
| M-6 | A start with battery b (acceptable) → the same with battery b' > b | still acceptable (monotonicity); with b' < b and b' < minimum → refusal or swap |
| M-7 | A start of booking X then booking Y by two employees on different vehicles → the reverse order | same final state up to identifiers (independent bookings commute) |
| M-8 | A booking started at t1 → the same booking started at t2 inside the window | same result apart from `actualStart`; the vehicle and deposit effects are identical |
| M-9 | A release job run once → run twice, ten times | identical state (idempotence, AC6/AC7) |
| M-10 | A start with timeout on `create` → a start with timeout on `confirm` | same observable outcome class (PENDING, then success on retry) |
| M-11 | A booking cancelled with a hold pending → the same with the hold already accepted | same end state (0 funds held, final ledger entry); only the number of executed voids differs (1 vs 1, never 2) |

## 3. Stateful model-based test (sketch)

**Model state** (an abstract machine, written from the requirements, with no knowledge of storage): for each booking `b`: `status ∈ {CONFIRMED, STARTED, CANCELLED, RELEASED}`, `trip ∈ {none, active, completed}`, `hold ∈ {none, pending(unknown|executed|notExecuted), accepted, refused, voided}`, `vehicle ∈ {assigned, swapped}`; for each vehicle `state`, `hub`, `battery`, `freshAt`; clock; provider funds-held set.

**Actions** (with preconditions): `start(b)`, `retry(b)`, `timeoutNext(op)`, `refuseNext`, `restart`, `reconcile`, `tick`, `release(b)` (clock ≥ deadline), `cancel(b)`, `block(v)`, `unblock(v)`, `deactivate(v)`, `reduceBattery(v, x)`, `advance(Δ)`.

**Model transitions** (the oracle):

- `start(b)` with owner, status CONFIRMED, window open: eligibility per P-2..P-7; refusal → no change; else hold per the provider answer: accepted → trip active, status STARTED, vehicle IN_USE; refused → hold refused, status unchanged; timeout → hold pending, status unchanged.
- `retry(b)` with trip active → no change.
- `reconcile` → for every booking with status ≠ CONFIRMED-and-live and no active trip: pending(executed)/accepted → voided; pending(notExecuted) → closed; never creates.
- `release(b)` at deadline with no active trip → status RELEASED, vehicle freed, quota freed, hold per reconcile.
- `cancel(b)` with no active trip → CANCELLED, same as release for holds; with active trip → refused.
- `restart` → no change of the model (all state is durable); in-flight operations are forgotten.

**Check after each action:** the committed state (database and provider) equals the model on every field the requirements define, and INV-1..INV-11 hold. Disagreements are minimised by shrinking and stored with the seed.

**Where the model is deliberately silent** (so any correct implementation passes): which equivalent vehicle is chosen among several (P-6 only), whether a start in flight at the deadline wins (F-11), the exact status set of the ledger (F-07), the code for refusal after the trip ended (F-14).

## 4. Combinatorial model (PICT)

File `start-eligibility.pict`. Factors: caller, time, reading, vehicle state, active flag, location, alternative, hold outcome. Pairwise plus 3-way on (caller, time, reading) and (reading, vehicle state, alternative). Constraints remove every combination whose precedence the sources do not fix (finding F-17) and keep physical consistency. The expected outcome is a total rule written in the file header; it is the oracle for every generated row. Size estimate: about 60 rows pairwise, about 150 with the 3-way sub-models. **Not generated and not run** by this design (no tool installed, nothing executed); a person runs it with the command in the file header and keeps the model, the generated rows and the results (QA Manual §5.5).

## 5. Boundary value table (designed examples, also used inside the feature)

| Rule | Below | At | Above |
|---|---|---|---|
| Minimum battery (20) | 19 refused | 20 accepted | 21 accepted |
| Staleness limit (300 s in the fixture) | 299 s accepted | 300 s **pending PO** | 301 s refused |
| Start window start | 13:59:59 refused | 14:00:00 accepted | 14:00:01 accepted |
| No-show deadline (15 min) | 14:14:59 accepted | 14:15:00 released (pending PO on the exact instant) | 14:15:01 released |
| No-show per organisation (10 / 30) | 1 s before limit not released | at limit released | after limit released |
| Maximum duration (120) | 119 accepted | 120 accepted | 121 `MAX_DURATION` |
| Duration lower bound | 0 and −5 `VALIDATION_FAILED` | 1 accepted | — |
| Turnaround buffer (10) | next booking 9 min after end: refused | 10 min: accepted | 11 min: accepted |
| Quota (N=3) | 2 bookings + immediate use accepted | 3 bookings: `QUOTA_EXCEEDED` | — |
| Hub capacity (10 of 10) | after start 9 | after a second start request still 9 | — |

## 6. Mutation-testing targets (PIT, described by rule; surviving mutants must be reviewed, not counted)

Kill requirements, each stated as a rule a mutant would break. A mutant that survives means a scenario above is missing or too weak.

| Id | Rule whose implementation is mutated | Mutant to expect to be killed by |
|---|---|---|
| MT-1 | Minimum battery comparison: `≥` → `>`, `≥` → `≤`, constant 20 → 19 or 21, unknown treated as 0 or as 100 | A2.01 (19/20 boundary), A2.02, P-2 |
| MT-2 | Staleness comparison: `>` → `≥`, `≤`, limit ± 1, stale treated as fresh | A2.02, P-3 |
| MT-3 | Start window lower bound `≥ start` → `> start` | A1.06 at 14:00:00 |
| MT-4 | No-show deadline: `<` → `≤`, `+ 15` → `+ 14`, minutes → seconds | A1.06, A6.01, A6.03, P-4 |
| MT-5 | Hold-before-activation guard removed, inverted, or checked against "pending" | A1.03, A1.04, A8a.01, A8b.01, P-1 |
| MT-6 | Ledger intent written after the provider call, or not written | A1.02 |
| MT-7 | Uniqueness of (trip, kind) removed or widened | A4.01, A4.03, L.01, L.02 |
| MT-8 | Idempotent replay branch removed (second start creates a second hold) | A4.01, A4.03, A4.05, A8b.02 |
| MT-9 | Retry after timeout uses a new key or a new operation | A8b.02, A4.05, L.02 |
| MT-10 | Ownership check removed or replaced by an organisation-only check | A5.01, A5.05 |
| MT-11 | Organisation filter or row-level-security binding removed | A5.01, I.01, I.02, I.03 |
| MT-12 | Release/void for a pending hold removed, or run only once without checking existence | A6.10, A8c.01, A8c.02 |
| MT-13 | Reconciler allowed to create or confirm | A8c.03 |
| MT-14 | Release job missing the "has a trip" check, or the trip check without exclusion against start | A6.05, A6.08, C-01 |
| MT-15 | Vehicle state recheck at activation removed | A2.12, X.01, X.04, X.05 |
| MT-16 | Relocation/in-transit check removed (state-only check) | A2.08, X.02, X.03 |
| MT-17 | Hub release applied twice or not applied | X.08, X.09, A1.01 |
| MT-18 | Refusal mapped to the wrong code or to a start | A8a.01, A8a.02 |
| MT-19 | Timeout mapped to refusal (closes the entry) or to success | A8b.01 |
| MT-20 | Amount read at retry time instead of frozen | A1.10, A8b.03, P-10 |
| MT-21 | Clock read from the system instead of the injected one | every scenario that fixes the clock (detected as nondeterminism) |
| MT-22 | A condition in the window tick (vehicle `AVAILABLE` required) loosened to reserve `MAINTENANCE` or `IN_USE` | A7.04, A7.08 |
| MT-23 | Non-test key accepted | A8b.07, T.07 |
| MT-24 | Deactivated account still allowed or deactivation not re-checked at activation | A5.04, A8c.08 |

PIT runs on the pure decision rules (battery, staleness, window, ownership, outcome mapping, substitution choice), where mutants are meaningful and fast; the race and recovery rules (MT-5..MT-9, MT-14, MT-15) are checked **manually** by introducing the mutation and confirming a named scenario fails, because PIT's default mutators do not reorder statements or remove locks. Recorded as "mutation review" evidence, not a score.
