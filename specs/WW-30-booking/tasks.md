> Status: Implementation/handoff tracker, reconciled 2026-12-16. `[x]` complete with evidence; `[~]` partially complete; `[ ]` pending or externally gated; `[P]` can run in parallel. Approval provenance is in `ai-log.md`. Checkboxes reflect actual work and do not claim independent review, Xray execution, merge, or acceptance.

## Phase 0 — Gates (no code)
- [x] T001 PO approval of `spec.md` and `plan.md` plus decisions: RQ-01/RQ-02 (`422 MAX_DURATION`)/RQ-03/RQ-16 and no department vehicle-type eligibility confirmed by PO; provenance links in `ai-log.md`.
- [~] T002 [P] A1/A8 remain implemented; `BookingRelocationReassignment` contract now exposes the atomic mode. WW-33 caller order validated in a temporary composition; dependency branch is unchanged and its adoption remains an integration gate.
- [x] T003 [P] PostgreSQL spike (test only): `btree_gist` privilege, exclusion on a range expression, I1 behaviour with a pending update, `lock_timeout` (RQ-19, C12).
- [x] T004 Independent test design exists; Nuno (QA) approval was reported directly by the PO. No scenario execution or Xray import is implied.

- [!] T005 Record the frozen revision (SHA of approved spec.md, plan.md and Gherkin) in the AI log before T010 (plan.md AI4 evidence chain, rows 1-2).

**Checkpoint 0:** PO spec/plan and RQ-01/RQ-02/RQ-03/RQ-16 decisions plus QA design approval are reported by the PO; PostgreSQL spike executed; implementation is in progress. T005 ordering missed and is documented in `ai-log.md`.

## Phase 1 — Domain, test first (BR3, BR22/BR1, BR2) — QA Manual T6
- [x] T010 RED `test/booking/domain/BookingRequestPolicyTest` (BR3 120/121, organization 90; BR26 30 d / +1 s; offset required; past start).
- [x] T011 GREEN `main/booking/domain/BookingRequestPolicy`.
- [~] T012 RED `BookingIntervalTest`; deterministic seeded overlap symmetry/time-translation checks (500 each) plus jqwik P05 two-sided buffer boundaries (1,000 tries) now cover both booking directions. Full fold/reference P03/P04 remains open.
- [x] T013 GREEN `BookingInterval`, `RefusalClassifier` (PO-approved RQ-01) and `BookingDeadlines.noShowDeadline = min(start + noShow, end)` (PO-approved RQ-03).
- [~] T014 RED `QuotaPolicyTest`; seeded checks compare peak to an independent boundary enumerator and check quota monotonicity; jqwik adds 1,000-try P02/P06 and request-window shrink properties. Full generated state-fold/reference suite remains partial.
- [x] T015 GREEN `QuotaPolicy.peak`.
- [x] T016 RED `VehicleSelectorTest`; 500 deterministic candidate permutations and 1,000 jqwik candidate sets checked BR20 revision 1's global ranking oracle (2026-12-16). **Historical and superseded:** revision 2 replaces that oracle with two priority groups; current tests and reruns are tracked below.
- [x] T017 GREEN `VehicleSelector`; `Availability` now carries paired preceding `end_at`/`blocked_until` facts so the selector uses the unbuffered gap while eligibility retains the buffered interval.
- [x] T018 `Booking` aggregate transitions: immutable `swapVehicle` and `cancel(Instant now, CancelReason reason)` are covered by 4 unit tests; creation remains owned by `CreateBooking`, not a domain factory.
- [x] T019 PIT configured on `booking.domain`; historical report retained under `test-design/pit/results/`: 84/84 killed, 0 survivors/no-coverage, 93% line coverage. **Not evidence for BR20 revision 2 or the changed code; rerun is tracked below.**

**Checkpoint 1:** BR1, BR2, BR22 unit rules and BR3 policy are implemented; RED/GREEN commits exist for the original domain tests and request policy. A bounded deterministic property sample and PIT report exist; designed jqwik properties and full domain coverage remain incomplete.

## Phase 2 — Persistence and create (AC1-AC6, AC8)
- [x] T020 `BookingMigrationIT` runs against PostgreSQL: forced RLS metadata, named exclusion constraint and indexes; a duplicate overlapping row is rejected; another tenant sees zero rows. The test role is created `NOSUPERUSER NOBYPASSRLS` by `PostgresTestConfiguration`.
- [x] T021 GREEN migration named `booking` (number at rebase), `FlywayUpgradeIT` counts.
- [x] T022 [P] A1 and A8 adapters in fleet (`HubVehicles.candidates`, `candidate`) with `HubVehiclesIT`; they join the caller's transaction and scope.
- [~] T023 [P] A5 is supplied by the WW-86 dependency in the local composition; this branch does not carry its implementation or an updated `AccountConcurrencyIT`.
- [x] T024 Executable AC1–AC8 coverage across Cucumber/API/Testcontainers: AC1–2 have WW-108/109 tagged Gherkin; AC3 quota/no-persistence, AC4 turnaround, AC5 last-vehicle/quota races, AC6 battery/horizon, AC7 alternative feasibility, and AC8 foreign-tenant isolation have integration or matrix tests. The full 137-row design is not represented as eight standalone Cucumber scenarios.
- [x] T025 GREEN `application/CreateBooking`, `Availability` (`assign` → `AssignResult`, `EligibilityMode.LIVE`; contract text WW-29), `JdbcBookingRepository`, controller, Problem mapping (23P01 → `OVERLAP`; 55P03/40P01 → 503 `BOOKING_BUSY`, new).
- [x] T026 `GET /bookings`, `GET /bookings/{id}`.
- [x] T027 Idempotency (RQ-08) with `IdempotencyIT` and the in-transaction lookup test.
- [x] T028 Metrics (plan §8).

**Checkpoint 2:** main implementation, PostgreSQL migration/invariant coverage, focused API tests and two executable WW-30 Cucumber scenarios exist. AC3-AC8 have partial coverage in integration/E2E suites; the complete 137-scenario design is not executed and several AC/INV oracles remain partial.

## Phase 3 — Concurrency (AC5)
- [x] T030 Deterministic two-transaction `BEFORE INSERT` advisory barrier proves the lock control: safe implementation gives 1 acceptance + 1 `QUOTA_EXCEEDED`; in an isolated no-lock mutation both are accepted and the independent oracle fails (`expected 1, but was 2`). Re-run M14: conventional quota selection 30/30 passed; advanced `BookingQuotaNegativeControlIT` detected double admission. Logs: `/tmp/ww30-t055-M14-conventional.log` and `.ww30-t055-M14-advanced.log`; mutant restored, safe-source hash matches. Details: `test-design/pit/results/negative-control-and-comparison.md`.
- [x] T031 The gate starts 200 dedicated workers, waits for all at one latch, and uses an independent PostgreSQL observer to require a real row-lock waiter in every measured round. Both 200-request races passed 50 rounds (last vehicle and last quota slot), with no timeout/`BOOKING_BUSY` counted as a business refusal and committed overlap/quota invariants checked after every round. A repeatable-read quota fast path safely rejects an already-full snapshot outside the writer-lock queue; requests that might fit still enter the authoritative locked transaction and re-check. The prior global verification reports `BookingConcurrencyIT` 3/3 and `BookingQuotaNegativeControlIT` 1/1; current focused verification reports `CreateBookingIT` 8/8. Final global verification on this committed source is recorded under T060.
- [~] T032 Forced PostgreSQL interleavings cover booking vs relocation and booking vs membership transfer; idempotency/ports also have sequential API contract checks. The remaining C3–C15 operation pairs (maintenance/deactivation/quota changes/trip transitions and repetitions) are not all executable in the current dependency composition; see handoff.

**Checkpoint 3:** deterministic positive/negative quota control proves lock sensitivity; 200-attempt vehicle and quota races each pass 50 rounds with observable lock contention and zero timeout/busy refusals. Relocation and membership forced interleavings pass; other cross-domain pairs remain partial.

## Phase 4 — Ports and reassignment
- [x] T040 `PersonBookingsAdapter` and `VehicleBookingsAdapter` are exercised through their ports in `CreateBookingIT`; `OptionalPortWiringIT` verifies every implemented optional port is an active Spring bean. **Both ports in the first PR with a booking class: this task, T022 and T025 belong to one PR that merges before WW-29, WW-31, WW-87, WW-88.**
- [x] T041 `CreateBookingIT` reads quota usage at the exact request instant before and after the enforcement refusal; the persisted active booking remains the single counted usage.
- [~] T042 `Reassignment` (`REQUIRES_NEW`, no caller locks), listener, `ReassignmentSweep` (system-scope listing transaction, per-row organization scope), scheduler; this change adds and passes an atomic future-booking ranking/telemetry IT. No-candidate, lost-race, lost-event, open-window, other-organization and no-web-scope coverage remain as documented before this change.
- [x] T043 Alternatives integration with WW-29's service (AC7, WW-114).

**Checkpoint 4:** composed dependencies supply the organization and maintenance APIs; local fixture verification is included in the final composition run.

## Phase 5 — Advanced and non-functional
- [~] T050 [P] PICT refusal matrix: all 732 generated vectors execute against `POST /api/v1/bookings` with a fixed test clock, synthetic fixtures, independent allowed-fault sets, no-persistence checks, and foreign-tenant non-disclosure; generation checks report 404/404 pairs and 120/84 full-factorial rows. The new quota/status/time matrix has an independent oracle and all 96 rows passed via `BookingPictApiIT`. Other cases remain limited to the oracle decisions recorded in `pict/results/README.md`.
- [~] T051 [P] 13 jqwik properties run 1,000 tries each; five deterministic seeded JUnit checks run 500 cases each. Coverage includes independent quota peak, half-open quota, two-sided buffer boundaries, duration/horizon/offset parsing, quota/window monotonicity, BR20 revision 2's two-group selection against a separate reference winner and reversed/id-sorted candidate lists, and a stateful quota/cancellation invariant. API metamorphics cover offset equivalence, refusal no-op (PICT), quota-usage stability, and alternative feasibility; full P01/P03/P04/reference-fold and generated API stateful sequences remain open. The BR20 oracle addition still needs independent QA review.
- [x] T052 [P] Booking UI, Playwright journey and axe (SLO8, T8): the earlier isolated `make e2e BASE_PROJECT=ww30-recovered PORT_OFFSET=40` passed 120/120 on the earlier revision; that result is historical for this correction. Current relevant real-stack `tests/bookings.spec.ts` passed 4/4; see correction follow-up evidence below.
- [~] T053 Update `app/load/k6-booking-flow.js`; SLO1 run on the WW-84 dataset.
- [ ] T054 [P] Optional TLC pilot if QA agrees (RQ-20).
- [~] T055 Retained isolated probes now cover M01–M15 with mixed outcomes: M01–M11 and M13 were detected by at least one selected suite; M12 was not detected; M14 was missed by conventional 30/30 and detected by the advanced PostgreSQL control; M15 produced an API test error on the seeded constraint-mapping path; M16 was not run. See `test-design/mutation-and-comparison.md` §4.3 and `test-design/pit/results/negative-control-and-comparison.md`. These logs do not establish the designed same-SHA/same-seed C vs C+A comparison, per-run reproducibility, timing/review cost, or an aggregate advantage.

**Checkpoint 5 (historical plan status):** SLO4/SLO8 automation, 732 PICT refusal vectors, and 13 jqwik properties exist. Correction follow-up additionally executed the 96-row quota matrix and revised-domain PIT. SLO1, other cases with unresolved external oracle precedence, full property/stateful coverage, and the controlled T055 comparison remain open. M12 and M16 are not claimed as killed.

## Phase 6 — Closure
- [x] T060 Historical final `make verify` on commit `bb5ff70` passed; its counts/log are retained as historical evidence only. Later code changed; the correction follow-up verification is recorded below. Temporary WW-86/WW-22 compatibility fixes remain only in the recovered composition. PR-head CI and final-main integration remain external.
- [x] T061 AI declaration with tool/model/output and approval provenance is in local `ai-log.md`/handoff; PR #123 was not edited.
- [ ] T062 Agent PR with the implementation SHA, agent and model log, initial and corrected outputs (plan.md AI4 chain, rows 2-3, 7).
- [ ] T063 Independent AI review against the approved criteria; human disposition of every finding recorded in the PR (row 5-6).
- [ ] T064 Convergence step: corrected commit and final CI run on the final SHA (row 7).
- [ ] T065 Human merge of the PR into `main`, then Xray execution imported with the 8 Tests (WW-45 excluded) on the integrated `main` revision (`xray-preflight.py` requires `push` on `main`); new Tests created by QA for the gaps and every `TBD-new-...` tag replaced by the real key before moving features to `app/`.
- [~] T066 PO and QA acceptance. A merge alone does not close the story.
- [x] T067 PO decision revision 1 (2026-12-16): conditional global priority, raw `end_at` gap semantics, unchanged eligibility, and unchanged final tie-breaks were recorded. **Revision 1 is explicitly revoked by the PO's revision 2 later on 2026-12-16**; see the decision record and current correction tracker below.
- [x] T068 Final `make verify` for the BR20 follow-up passed on code/test commit `7c72dd5a08d7689da7a75c47db1a8936d9edce4a`: 861 backend unit and 1,023 integration/Cucumber tests, 0 failures/errors; frontend 249 and production build, simulator 6, setup-env 10, Prometheus and strict docs passed. Log: `/tmp/ww30-br20-make-verify.log`; detailed handoff records scope and E2E applicability. New oracles remain subject to independent review.


`[!]` records a missed sequence requirement; it is not a completed task. `[~]` means the listed behavior exists but the full task evidence/acceptance is incomplete. Human review, main CI, merge, Xray execution and final acceptance remain external gates.

## Independent-review corrections and PO decisions — 2026-12-16

- [x] Record BR20 revision 2: two priority groups, with all >=60 minute/unlimited gaps above <60 minute gaps; group-specific keys and preserved tie-breaks. This explicitly supersedes the earlier same-day global-priority decision.
- [x] Record the fixed five-minute minimum for future starts; exact clock-reference instants remain immediate; no configuration or automatic conversion to immediate.
- [x] RED/GREEN on the new BR20 examples and five-minute domain boundary using the isolated recovered composition. Independent reference oracle and jqwik P12 updated.
- [x] Fix after-commit event dispatch, open sweep listing in REQUIRES_NEW, and paginate the sweep using (start_at,id) keysets.
- [x] Merge vehicle-release and quota-release candidate instants when computing next-free alternatives; expose and apply returned alternatives in the booking form.
- [x] Apply local organization fixture rules 90/30/20/5 and add tagged AC3–AC8 Cucumber scenarios.
- [x] Execute fresh focused integration probes: lock timeout, alternatives/actual acceptance, event reassign/no substitute, and Cucumber AC1–AC8. Concurrent event/create stress remains open.
- [x] Execute 200 contenders across multiple departments for 50 rounds with real lock contention; run isolated control with both vehicle locks and exclusion constraint removed, then restore and verify protections.
- [x] Execute the defined 96-row quota PICT matrix. Other rows with undecided refusal precedence remain pending external oracle decisions.
- [x] Run PIT after BR20 revision 2 and document generated-mutant results, M12 status, and RLS redundancy; do not reuse historical 84/84 as current evidence.
- [x] Add/execute deterministic BR19 transfer interleavings, snapshot/isolation/idempotency assertions, >200-row starvation regression, and pertinent real API booking E2E. Concurrent deactivation/creation stress race remains open.
- [x] Review local references, build strict docs, run final make verify and pertinent E2E, and update handoff/disposition. External docs/Jira/Xray synchronization and independent review remain open.

**Correction follow-up evidence (2026-12-16):** items above left open by the earlier checkpoint were exercised where authorized and feasible. Final isolated-composition `make verify` passed (1,043 backend, 250 frontend, 6 simulator tests plus setup-env, Prometheus and strict docs). Booking Playwright E2E passed 4/4; full suite remains unrun. Revised-domain PIT killed 99/99 (94% mutated-class line coverage); the 200×50 vehicle race and lock/constraint negative control passed; BR19 interleavings passed 2/2; all eight tagged Cucumber tests passed; the 96-row quota PICT matrix passed. See [handoff](handoff.md) and [review disposition](review-disposition.md). The uniform seeded-defect campaign, same-SHA C-vs-C+A study, all-nine seeded defect detection evidence, and concurrent deactivation/creation stress race remain incomplete; changed oracles have no independent QA approval.

Previous T067/T068 describe revision 1 and its verification on an earlier SHA; they are historical only and do not close this review follow-up.
