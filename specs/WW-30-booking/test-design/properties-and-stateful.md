> Status: QA design approval reported by the PO. Independent test design, 2026-12-13. Designed, not executed. Properties, relations and the model are written from BR1-BR4, BR20, BR22, BR26 and the Product Spec examples only.

> BR20 oracle amendment: PO decision revision 2 on 2026-12-16 replaces the earlier conditional global-priority rule. The earlier QA design approval does not cover this oracle; independent QA review is pending.

# WW-30: property-based (jqwik), metamorphic and stateful tests

QA Manual basis: §5.2 (jqwik for approved invariants: "preserve seeds, keep explicit boundary cases alongside generated inputs"), §5.5 (metamorphic relations: "agents propose, QA validates preconditions"; stateful exploration; "run without an LLM in ordinary verification"). Everything here needs QA approval of the properties **before** implementation (D16).

## 1. Domain-level reference oracle (shared by all sections)

`Ref` is a test-only, pure, brute-force transcription of the rules (no production code): `timeFree(v, [s,e), buf)`, `peak(dept, [s,e))`, `feasible(request)`, `faults(request)`. It works on **integer seconds since the epoch** (the half-open arithmetic is exact on integers), uses `long` throughout, and has a second implementation by **minute-grid enumeration** (check each minute `t` in `[s,e)`) used only to validate `Ref` on small inputs (they must agree). The production domain is a separate unit under test; the properties compare the two. `Ref` is itself reviewed by QA because it is the oracle.

## 2. jqwik properties (precise statements)

Notation: a *state* is a list of accepted bookings; `accept(state, request)` is the production domain decision with the vehicle it chose; buffers are per booking.

| Id | Property | Rule | Oracle |
|---|---|---|---|
| P01 | **No overlap incl. buffer.** For any sequence of requests, folding `accept` over the sequence yields a state in which no two active bookings of one vehicle have intersecting `[start, end + buf)` | BR1, BR22 | `Ref.pairwiseDisjoint` |
| P02 | **Quota peak never exceeded.** After folding any sequence (fixed quota), for every department and instant, the number of active bookings covering the instant <= quota | BR2 | `Ref.peak` by minute grid |
| P03 | **Acceptance is exactly feasibility.** For any state and request, `accept` succeeds iff `Ref.feasible`; when it fails, the reported fault is in `Ref.faults` (set membership) | BR1-BR4, BR26 | `Ref` |
| P04 | **No spurious refusal / no spurious acceptance** (P03 restated on the final state of a fold) for random orders of the same request set | BR1, BR2 | `Ref` |
| P05 | **Buffer boundary.** For any booking ending at `e` on vehicle `v` with buffer `b`, a request on `v` starting at `e + b + d`, `d >= 0` is time-free, and at `e + b - d`, `d > 0` (until `e - duration`'s own overlap) is not | BR22 | arithmetic |
| P06 | **Half-open adjacency for quota.** A request `[e, e + k)` against a department booking `[s, e)` never counts that booking; `[e - 1 s, e + k)` always does | BR2 | arithmetic |
| P07 | **Duration boundary.** For any maximum `M` in the allowed range, `M` minutes accepted, `M + 1` refused `MAX_DURATION`, any smaller positive duration accepted (duration-only fixture) | BR3 | arithmetic |
| P08 | **Horizon boundary.** For any clock `c` and horizon `H` days, start `c + H*24h` accepted, `+1 s` refused, `c` accepted, `c - 1 s` refused | BR26 | arithmetic on instants |
| P09 | **Instant invariance.** For any request and any list of offsets (-18:00..+18:00, minutes in {0,15,30,45}), the decision, the stored instants and the response instants are identical for every written form of the same instant | WW-45 sc.6, ADR 0003 | decision equality |
| P10 | **Order independence of identical demand.** `k` identical requests (same window, same type, same hub, distinct people) against `n` free vehicles and quota `q` accept exactly `min(k, n, q)`, whatever the order | BR1, BR2 | closed form |
| P11 | **Quota monotonicity.** Lowering the quota never turns a refusal into an acceptance for the same state and request; raising it never turns an acceptance into a refusal (quota fault only) | BR2, QA Manual relation | `Ref` |
| P12 | **Choice legality (BR20).** Filter by existing eligibility first. Group eligible candidates into gap >=60 minutes (including no preceding reservation) and gap <60 minutes; the first group always ranks first. Group 1 sorts by fresh battery descending then gap descending; group 2 by gap descending then fresh battery descending. Preserve unknown/stale battery placement and final identifier/id ties. The threshold is fixed and is not an eligibility/configuration rule. | PO decision revision 2, 2026-12-16 | Independent oracle `referenceWinner` in `BookingJqwikPropertiesTest`; focused test RED against revision 1 then GREEN; QA review pending |
| P13 | **Determinism.** Same state and request give the same vehicle, for any permutation of the candidate list; equal ranking keys resolve by ordinal identifier, then vehicle id | PO decision 2026-12-16 preserves existing deterministic ties | equality against `referenceWinner` over permutations; QA review pending |
| P14 | **Cancellation restores.** For any state `S` and accepted `b`, removing `b` yields feasibility of any request that was feasible in `S` (monotone constraints) | BR1, BR2 | `Ref` |

### 2.1 Generation strategy

* **Time**: integer seconds on a 1-minute lattice most of the time, plus a **boundary mixer** (weight 30 %): after drawing an existing booking `[s, e)` with buffer `b`, draw the request start from `{e + b - 61s, e + b - 1s, e + b, e + b + 1s, e + b + 60s, s - duration - b - 1s, s - duration - b, s - duration - b + 1s}` and the request end from the symmetric set around `s`. Plain uniform draws almost never hit the boundaries (probability about 1/10^4 per pair), so without the mixer the properties would pass with off-by-one defects.
* **Horizon of values**: 2-12 vehicles, 1-4 departments with quota 0-6, buffer in {0?,5,10,15,20} (0 only if the PO allows it, XD-21), maximum in {60,90,120,180}, durations 1..M+2, request counts 1..40, per-booking buffers differing (to test frozen buffers, flagged `@pending_po` for P01 with changing buffers).
* **Calendar**: start instants drawn from a window that contains both DST changes of 2027 (Europe/Lisbon at 2027-03-28T01:00Z and 2027-10-31T01:00Z) and the UTC day boundary, expressed with random offsets (P09); the domain receives instants, so a local-time implementation fails these properties.
* **Statuses**: bookings drawn from CONFIRMED, STARTED, CANCELLED, RELEASED; only the first two hold vehicle and quota.
* **Edge**: `Arbitraries.frequencyOf` with always-included explicit examples (`@Example`) for the Product Spec cases: 10:00/10:10/10:09, quota 2 with 09:00-10:00 + 10:00-11:00 + request 09:30-10:30, 120/121, 19/20, now+30 d.
* **Shrinking**: jqwik's default integrated shrinking works on the request list; keep the lattice generator as a mapped integer so the shrink target is a minimal sequence (1-3 bookings, round minute values). Add a custom shrink of "drop one booking" through `Arbitrary.list(...).ofMaxSize`. A failing case is printed as a Gherkin-like table (start/end/buffer/vehicle/dept) so it can be pasted into a regression scenario.
* **Seeds and counts**: `tries >= 1000` per property in CI (`10 000` nightly), `seed` printed, `jqwik.database` retained as an artifact (jqwik replays failures); `afterFailure = PREVIEW`, `generation = RANDOMIZED`, edge cases on.
* **Vacuity guard**: statistics on the generated data (`Statistics.collect`): share of sequences with at least one refusal by each cause, share with an exact boundary hit; the property fails if a cause is never exercised.

### 2.2 What the properties do not claim

They check the pure domain against `Ref`; they say nothing about concurrency (section 3 of concurrency-and-isolation.md) or persistence. They prove nothing if `Ref` repeats the same misreading as the implementation: that is why `Ref` is derived from the Product Spec and reviewed by QA, and why the worked examples are explicit `@Example`s.

## 3. Metamorphic relations

Preconditions are part of each relation; a relation applied outside them is false (marked as trap).

| Id | Relation | Precondition | Follow-up expectation |
|---|---|---|---|
| MR1 | **Time translation** | all instants (existing bookings and request) shifted by the same `delta`; no "now" request; all inside the horizon; same organization rules | same accept/refuse and same refusal code; vehicle choice corresponds under the shift |
| MR2 | **Shift by the buffer** | existing booking ends `e`, buffer `b`; request starts `e + b` accepted | request at `e + b - 1 s` refused and at `e + b + 1 s` accepted; with buffer `b + k`, the accepted start moves to `e + b + k` (**monotone in the buffer**: a larger buffer never admits a request a smaller one refused) |
| MR3 | **Splitting an interval** | whole `[s, e)` quota-feasible | each half `[s, m)`, `[m, e)` is quota-feasible (sub-interval monotonicity); and if a half is refused for quota the whole is refused |
| MR4 | **Splitting for duration** | `d > M` refused `MAX_DURATION` | the halves `d1 + d2 = d`, both `<= M`, are accepted on two vehicles (same-vehicle needs the buffer between) |
| MR5 | **Tenant independence** | add, remove or change any booking, vehicle, quota or rule of organization B | every outcome and every alternative for organization A is unchanged |
| MR6 | **Irrelevant vehicle** | add a vehicle of another type, other hub, inactive, in maintenance, other organization | outcome and alternatives unchanged; adding a usable free vehicle can only turn a refusal into an acceptance |
| MR7 | **Offset equivalence** | the same instant written with another offset | identical decision, stored instants and body (P09 at API level) |
| MR8 | **End = start + duration** | any accepted booking | `end - start = duration` in elapsed minutes, also across DST |
| MR9 | **Order of identical demand** | k identical requests (see P10) | the **count** of acceptances is the same for every arrival order (permuting concurrent arrival). *Trap:* for heterogeneous windows the count is order-dependent (greedy interval packing: windows X [9,12), Y [9,10), Z [10:10,11:10) on one vehicle give 1 acceptance in order X,Y,Z and 2 in order Y,Z,X), so MR9 must not be applied to them |
| MR10 | **Refusal is a no-op** | a refused request | any read (my bookings, quota usage, availability) before and after is identical |
| MR11 | **Search/booking agreement** (needs WW-29) | no contention | "available" in the search for (hub, type, start, duration) iff the booking is accepted; the proposed alternative start/hub, when booked, is accepted |
| MR12 | **Quota monotonicity** (QA Manual) | same state and request | lowering the quota cannot admit a refused request; raising it cannot refuse an accepted one |
| MR13 | **Battery monotonicity at "now" and rank effect in future** | starts now and future | at now, raising battery cannot turn acceptance into refusal and eligibility remains unchanged; for future starts battery is not an eligibility filter but can affect BR20 ranking within each gap group |
| MR17 | **Minimum future lead** | reference instant comes from injected Clock; no replay | explicit start equal to reference is immediate and checks battery; a strictly future start <5 minutes is 422 on `start`; +5 minutes is valid; request remains within the 30-day horizon |
| MR14 | **Cancel/rebook round trip** (WW-31 or fixture) | accepted booking `b` | cancel `b` then repeat the same request: accepted, on a vehicle with the same rank, and the counts equal those before `b` |
| MR15 | **Alternative feasibility** | refusal with an alternative `(hub, start)` | booking at that hub/start with the same type and duration is accepted when nothing else changed; any earlier minute at that hub is refused (minimality, minute grid) |
| MR16 | **Duplicate-key replay** (proposal) | same `Idempotency-Key` | identical body, one committed booking |

Run through REST Assured with equivalent fixtures and a controlled clock (QA Manual §5.5); the follow-up is a second fresh database state, never the same database mutated twice.

## 4. Stateful, model-based test

Goal: find sequences of operations whose combination breaks an invariant that single-step tests cannot see (quota after cancel, buffer after cancel, quota change, clock advance, withdrawal).

**Model state**: `clock`, organization rules, `quota[dept]`, `vehicles[id] = {type, hub, active, state, battery, observedAt}`, `bookings[id] = {owner, dept, vehicle, start, end, buffer, status}`.

**Actions** (generated sequences of 5-40 actions; arguments drawn from the **model's current state** so most are meaningful):

| Action | Source | Model effect |
|---|---|---|
| `Book(user, hub, type, start, duration)` | WW-30 | `Ref.feasible` decides; on success the model adopts the vehicle returned by the system **only after** checking it against `Ref.legalChoices` |
| `Cancel(booking)` | WW-31 or a fixture write | status CANCELLED, frees vehicle and quota |
| `Modify(booking, newStart, newDuration)` | WW-31 (optional, same model) | atomic: validated like a new request excluding itself |
| `AdvanceClock(minutes)` | clock | bookings whose end has passed stop counting; a "now" request uses the new clock |
| `SetQuota(dept, q)` | WW-23 | existing bookings stay |
| `SetBuffer(org, b)` / `SetMaxDuration(org, m)` | WW-23 | new rule applies to new requests; the frozen-buffer reading is `@pending_po` |
| `SetBattery(vehicle, pct)` | telemetry fixture | affects "now" only |
| `OpenBlockingTicket(vehicle)` / `Reactivate(vehicle)` / `Deactivate(vehicle)` | WW-28/32/91 | vehicle unusable; future bookings follow the reassignment rule (pending) |
| `ForeignProbe(kind)` | AC8 | a request or read from the other organization: must be 404/own-only, and must not change the model |

**Checks after every action** (the invariants of CS1-CS6 applied to the API reads): the response equals the model's decision (acceptance, code in `Ref.faults`); `my bookings` equals the model's list for each user; the quota usage read equals the model; no booking overlaps; every `ForeignProbe` leaves the model unchanged.

**Two levels**: (1) in-process on the domain (fast, 10 000 sequences, jqwik `ActionSequence` with shrinking to a minimal sequence); (2) through the API on Testcontainers PostgreSQL (50 sequences of at most 25 actions, database reset between sequences, seed printed). Level 2 uses Schemathesis stateful with OpenAPI Links as the QA Manual describes for the extra "invalid sequence" exploration (reservation -> cancellation -> refused start; cross-tenant); it is exploratory evidence, not an oracle.

**Preconditions of the actions are part of the model**: `Cancel` needs a live booking; `Modify` needs one that has not started; the generator never produces an impossible action except deliberately in the "invalid action" group, whose expected result is a refusal that leaves the model unchanged.

## 5. Open points for QA review

1. Frozen buffer per booking (P01, MR2 with changing buffers) is `@pending_po`; the model accepts a switch `bufferPolicy = FROZEN | CURRENT`.
2. The 2026-12-16 BR20 ranking and tie-break oracle is PO-approved; independent QA review is pending. The previous QA approval does not cover it.
3. The status set that holds quota after an early return is `@pending_po` (XD-22): a model flag `quotaEndsAtActualEnd`.
4. `Ref` must be approved as an oracle before P03 is trusted.
