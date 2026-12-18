> Status: QA test-design approval reported by the PO for the earlier design; implementation is partial and execution is tracked in `tasks.md`/`handoff.md`. The independent scenario and oracle matrix (`test-design/`, 137 scenarios) remains a design artifact and is not an execution record; the new BR20 oracle awaits independent QA review; nothing is imported to Xray.

# Test strategy: WW-30

## 1. Levels and tools

| Level | Tool | Scope for this story |
|---|---|---|
| Unit (Surefire, no Docker, injected `Clock`) | JUnit, AssertJ, parameterised | `booking.domain`: policy, interval, quota peak, selector, classifier, aggregate states |
| Property | jqwik | invariants of §6 |
| Mutation | PIT on `pt.ua.workwheels.booking.domain` | critical module (QA Manual §3.3): goals mutation ≥ 80 %, line ≥ 90 %, branch ≥ 85 % (team objectives, not Sonar gates) |
| Integration (Failsafe, Testcontainers `postgres:18-alpine`, non-superuser role so RLS applies) | Spring Boot Test, REST Assured | migration, constraint, locks, tenant isolation, ports, concurrency |
| Acceptance API | Cucumber 8, tags `@REQ_WW-30 @AC<n> @TEST_<real Xray key> @RULE_BR<n>` (placeholders `TBD-new-...` exist only in test-design/, see traceability.md) | one feature under `app/backend/src/test/resources/features/booking/` |
| Combinatorial | PICT (T7) | WW-113 refusal matrix, §7 |
| Metamorphic / stateful | REST Assured, Schemathesis with OpenAPI Links | §8 |
| Web | Playwright + axe-core (T8) | SLO8 journey, §10 |
| Load | k6 (`app/load/k6-booking-flow.js`) | SLO1 against the WW-84 dataset, §9 |
| Formal | TLA+/TLC, bounded | §11, optional |

Use WireMock only where payments appear (not in this story; it is test-scoped and exists only on the composed tree). Mock only external collaborators, never the rule under test.

## 2. Oracle ownership and process (QA Manual §2.3, §5.1, §5.2, D16)
1. PO approval of `spec.md` and `plan.md`, plus RQ-01/RQ-03/RQ-16 and Nuno QA test-design approval, were reported directly by the PO for this implementation session. Provenance and limitations are recorded in `ai-log.md`; no approval is inferred from old checkboxes.
2. An independent test design exists under `test-design/`. QA approval was reported by the PO. The Gherkin remains design material until Xray keys and executable step definitions are resolved.
3. Approved oracles are protected: changing one needs a recorded requirement-based reason and QA disposition. Known Xray changes for RQ-01 are listed in `traceability.md`.
4. Implementation starts with verified RED commits (§5).
5. The remaining oracle blockers apply only to their cases: RQ-01 Xray text correction (WW-111/112/114); RQ-26 peak-reading/refusal order; RQ-16 horizon code and stale battery; RQ-21 boundary beyond technical validation. RQ-02 is decided: WW-109 requires exactly HTTP 422 `MAX_DURATION`.

## 3. Invariants asserted on **committed rows**, after every concurrent or random run
- **INV-1** For each vehicle, no two rows with `status IN ('CONFIRMED','STARTED')` have overlapping `[start_at, blocked_until)`.
- **INV-2** For each department and each `t` in the set `{start_at of rows}`, the count of rows with `start_at <= t < quota_end` is at most the effective quota in force when each row was accepted; in tests with a constant quota, at most that quota.
- **INV-3** Stored `end_at = start_at + whole minutes`; `blocked_until >= end_at`.
- **INV-4** Every row references a vehicle, hub and department of its own organization.
- **INV-5** Refused requests left zero rows and unchanged vehicle versions.
- **INV-6** Persisted instants equal the requested instants whatever the JVM and session time zones.
These queries are written independently of the implementation and reused by SLO4.

## 4. Concurrency and isolation matrix (Testcontainers, real threads, barrier-synchronised)

| ID | Scenario | Expected |
|---|---|---|
| C1 | **200 concurrent creates, one free vehicle** (SLO4, WW-112) | exactly 1×201; others 409 (`VEHICLE_UNAVAILABLE`/`OVERLAP`/`QUOTA_EXCEEDED`); 0×5xx; INV-1..INV-5; repeat 20 rounds with different seeds |
| C2 | **200 concurrent creates, one free quota slot, several free vehicles** | exactly 1×201; others `QUOTA_EXCEEDED`; INV-2 |
| C3 | mixed: 200 requests across 3 departments and 4 vehicles | counts per department and vehicle match capacity; INV-1, INV-2 |
| C4 | create vs quota lowered (WW-23 save) | serialised; existing bookings kept; INV-2 against the committed value |
| C5 | create vs vehicle deactivation / retirement | refused, or booking present and later reassigned; none left on an inactive vehicle unprocessed after one sweep |
| C6 | create vs blocking ticket opening on the chosen vehicle | same |
| C7 | create vs relocation start | relocation refused with `VEHICLE_HAS_BOOKINGS`, or booking skips the vehicle in transit |
| C8 | create vs account deactivation (same subject) | booking commits wholly before, or `ACCOUNT_DEACTIVATED` |
| C9 | create vs `cancelBookingsWithoutTrip` | no booking survives deactivation |
| C10 | two creates with the same `Idempotency-Key` | one row, one 201, one 200 replay |
| C11 | create vs WW-31 modify/cancel on the same vehicle (when WW-31 exists) | no deadlock, INV-1 |
| C12 | lock-only booking read then vehicle lock vs insert with pending update (I1) | spike test: documents the PostgreSQL behaviour; if it fails, plan.md risk fallback |
| C13 | deadlock search: every pair of operations in plan.md §3 table run 1 000 times with random delays | 0 deadlock errors (SQLSTATE 40P01); deadlock freedom is shown by tests, not by the table |
| C14 | lock timeout (new mapping, 55P03 and 40P01) | 503 `BOOKING_BUSY`, nothing stored |
| C15 | background jobs under forced RLS: reassignment sweep and `VehicleWithdrawn` listener, two organizations, no web scope | both organizations' rows found, each processed with only its own scope |
| C16 | create vs `reassignBooking` of the same booking or vehicle (`REQUIRES_NEW`, caller holds no lock) | no deadlock, INV-1 |

Harness rules: independent transactions, a `CyclicBarrier`, a connection pool sized for the number of threads (document the pool and `max_connections`; otherwise pool queueing hides concurrency), seeds and timings retained, assertions on committed rows and codes, not only HTTP counts.

## 5. TDD, RED and GREEN (QA Manual §1 row **T6**, "Test-driven development": selected for critical booking/quota rules, no qualifying sequence verified yet)

Rules BR1, BR2, BR3, BR22. For each, the history must show: (a) a commit that adds only the independently designed, QA-approved tests, **failing for the intended reason** (RED, evidence of the failing output retained); (b) a later commit with the minimal implementation that turns exactly those tests green (GREEN); (c) refactor commits separate. The branch keeps these commits (no squash before review). Planned pairs:

| Pair | RED (examples) | GREEN |
|---|---|---|
| BR3 | 120 accepted, 121 `MAX_DURATION`; organization maximum 90 | `BookingRequestPolicy` |
| BR22/BR1 | end 10:00 buffer 10: 10:10 accepted, 10:09 refused; buffer frozen per booking; constraint-only insert rejected | `BookingInterval`, `RefusalClassifier`, migration constraint |
| BR2 | N accepted, N+1 refused; adjacent not simultaneous; [9,10) [10,11) request [9:30,10:30) accepted at quota 2; lowered quota keeps rows | `QuotaPolicy.peak` |
| BR1/BR2 under concurrency | C1 and C2 fail against a deliberately non-atomic first version | locks + constraint |

Do not claim TDD from Gherkin or a final green run (QA Manual §5.2).

## 6. jqwik and PIT
Properties (seed retained, explicit boundary cases kept beside generated ones):
- P1 Accepting a random sequence of requests through the domain policy never produces overlapping blocked ranges on one vehicle (BR1/BR22).
- P2 No accepted sequence ever exceeds the quota at any instant (BR2), and peak simultaneity ≤ overlap count always.
- P3 Adjacency: `[a,b)` and `[b,c)` are never simultaneous; end + buffer = next start is accepted, minus one minute refused, for any buffer ≥ 0.
- P4 Translation invariance: shifting every interval by the same Δ keeps every decision.
- P5 Offset invariance: the same instant written with any offset gives the same decision and stored instant.
- P6 Determinism: any permutation of the candidate list selects the same vehicle. Filter by eligibility, then put all gaps >=60 minutes (including unlimited gaps) before shorter gaps. Sort group 1 by battery then gap descending; group 2 by gap then battery descending; preserve unknown/stale handling and identifier/id ties. The threshold is fixed and does not affect eligibility. PO revision 2 on 2026-12-16 supersedes the earlier global-priority oracle; independent QA review is pending.
- P7 Lowering the quota never removes a stored booking and never admits a request refused before.
- P8 Quota monotonicity: raising quota cannot refuse a request accepted at the lower value.
PIT: run on `booking.domain` at relevant changes and at the checkpoint; report generated/killed/surviving mutants, review every survivor (equivalent, weak assertion, or real gap); do not change thresholds; keep before/after counts. Targeted mutants to expect killed: `<` ↔ `<=` on each boundary, `+buffer` removed, `max` ↔ `count`, `>=` battery, and for BR20 `>=60` changed to `>60`, ranking mode chosen pairwise, ineligible candidates allowed to activate battery mode, `blocked_until` used instead of the prior `end_at`, battery mode applied only to the threshold candidate, and ties dependent on input order. The new BR20 target oracles are not yet independently reviewed.

## 7. PICT for WW-113 (QA Manual T7)
Factors: role {EMPLOYEE, CLIENT_MANAGER, other organization}, department state {below quota, at quota, quota 0}, hub/type {matching catalogue type, mismatched catalogue type, other organization's vehicle}, vehicle state {available, inactive, maintenance, relocating, not at hub}, start {now, future, +30 d, +30 d +1 s}, battery {19, 20, stale, absent} (only meaningful for now), time conflict {none, adjacent, buffer-1 min, overlap}. Constraints remove impossible setups (for example battery for a future start) and never legitimate invalid requests. Cover all feasible pairs and the high-risk triples role–tenant–operation, quota–time–state, battery–state–assignment. Retain model, generated cases, a measure of feasible tuple coverage (covered/total) and the execution results; generated rows run as parameterised tests; boundary cases stay explicit.

## 8. Metamorphic and stateful tests (QA Manual §5.5)
Relations: R-quota (lowering quota cannot admit a refused request); R-type (a stricter type restriction cannot add results); R-tenant (another organization's activity cannot change my result); R-shift (translation); R-order (permuting independent requests across different vehicles and departments leaves accepted counts unchanged); R-replay (same `Idempotency-Key` twice equals once). Stateful: Schemathesis with OpenAPI Links over create → read → create-conflicting → cancel (when WW-31 exists) with assertions on persisted state, not only schema. Retain seeds and minimised sequences.

## 9. Load: SLO1 (k6)
`app/load/k6-booking-flow.js` needs updates before use (type from the seed, not a literal: RQ-27; search route of WW-29; accepted statuses 201/409/422). Workload: 50 VUs, 5 min, mixed organizations, WW-84 dataset (3 organizations, 6 departments, 4 hubs, 60 vehicles, 10 000 past bookings). Starts are spread across hubs, types, times and departments so that a meaningful share is accepted (a workload of 100 % refusals is not representative); report the accepted/refused split. **Error rate counts only technical failures** (5xx, timeouts, 503); expected 409/422 are separate metrics (Spec measurement note). Record SHA, environment, seed counts, warm-up, request counts, raw output, thresholds. p95 < 500 ms, error < 1 %. Also record lock-wait time and hold time; target hold < 20 ms. k6 thresholds are objectives; a run is evidence only once executed and attached.

## 10. UI: SLO8 and accessibility
Playwright scripted journey: open app → home → booking form with availability → confirmation, counting distinct screens (≤ 3); refusal path shows reason and applies an alternative in one action. axe-core scan on each screen (WCAG 2.2 AA, T8; gate: no critical or serious violation, moderate and minor reported, zero is a target), plus keyboard-only run and role/name locators. Isolated seeded stack at the exact SHA; traces and screenshots retained.

## 11. TLA+ / TLC: risk analysis and recommendation
**Risks that justify a model:** (1) the deadlock-freedom argument spans about ten operations and three lock classes (department, vehicle, booking), and random timing tests can miss an interleaving that needs a specific order; (2) the quota write-skew is the textbook check-then-act race; (3) the QA Manual lists a bounded TLC pilot as part of case B's evidence.
**Why it is not decisive:** the safety of BR1 and BR2 rests on PostgreSQL mechanisms (row locks, exclusion constraint, READ COMMITTED statement snapshots) that a TLA+ model assumes rather than proves; the real evidence is the 200-attempt test against real PostgreSQL (§4), which the manual itself keeps separate ("TLA+ verifies only the bounded model"). Model errors are likely when agent-written; independent review is required.
**Recommendation: yes, as a small bounded pilot, non-blocking.** Model only the lock protocol: 2 users, 2 vehicles, 1 department of quota 1, operations create, cancel, reassign, maintenance block; safety (no overlap, no overrun) and deadlock freedom; first a deliberately non-atomic check-then-commit to confirm TLC finds the counterexample, then the corrected model, record explored states and bounds, translate the counterexample into C1/C2. Time-box to 2 days of the test designer; stop if the model needs more than the protocol. It must not gate implementation or acceptance. **QA decides** (RQ-20); if QA declines, §4 C13 carries the deadlock evidence and the gap is stated.

## 12. Conventional versus advanced suites at the same SHA (QA Manual §5.5 scientific comparison, planned)
- **Conventional:** Cucumber ACs (WW-108..WW-115), example-based unit boundaries, the two concurrency tests.
- **Advanced:** PICT matrix, jqwik, metamorphic, stateful, PIT-guided additions, deadlock search, optional TLC regression.
- **Method:** both suites run against the **same implementation SHA** and against isolated, never-merged variant snapshots with seeded faults: off-by-one quota; closed instead of half-open interval; buffer ignored; buffer counted for quota; overlap count instead of peak; missing department lock (non-atomic); missing vehicle lock; missing tenant filter; nondeterministic tie-break; offset dropped on storage; idempotency lookup before the lock; `end` computed in local calendar time.
- **Measure:** distinct seeded faults detected by each suite, incremental defects found only by the advanced suite, feasible tuple coverage, valid properties, mutation score, execution time and authoring/review cost, limitations. No improvement is claimed before it is measured; seeded faults never reach main.

## 13. What is planned for later sessions
QA approval of the oracles of `test-design/` (items needing re-approval are listed in its README); the Xray splits of traceability.md; the dependency stack (WW-105, WW-23, WW-22, WW-86, WW-91 on main; WW-28/32/116 and WW-33 for the interference scenarios, finding F-18); RED commits; implementation; executions; Xray import (8 Tests, WW-45 excluded) from a verified CI run; PO acceptance. A merge, a green build or a stub run is not acceptance (QA Manual §2.3 D07).
