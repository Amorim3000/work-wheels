> Status: Implementation/handoff tracker, reconciled 2026-12-15. `[x]` complete with evidence; `[~]` partially complete; `[ ]` pending or externally gated; `[P]` can run in parallel. Approval provenance is in `ai-log.md`. Checkboxes reflect actual work and do not claim independent review, Xray execution, merge, or acceptance.

## Phase 0 — Gates (no code)
- [~] T001 PO approval of `spec.md` and `plan.md` plus decision records: RQ-01/RQ-03/RQ-16 confirmed by PO; RQ-02 remains a documented contract choice (`422 MAX_DURATION`), not a direct PO answer.
- [~] T002 [P] Reconciled A1/A8 and `AssignResult`/alternatives against composed APIs and implemented A1/A8; no separate Francisco approval or shared contract-test artifact is claimed.
- [x] T003 [P] PostgreSQL spike (test only): `btree_gist` privilege, exclusion on a range expression, I1 behaviour with a pending update, `lock_timeout` (RQ-19, C12).
- [x] T004 Independent test design exists; Nuno (QA) approval was reported directly by the PO. No scenario execution or Xray import is implied.

- [!] T005 Record the frozen revision (SHA of approved spec.md, plan.md and Gherkin) in the AI log before T010 (plan.md AI4 evidence chain, rows 1-2).

**Checkpoint 0:** PO spec/plan and RQ-01/RQ-03/RQ-16 decisions plus QA design approval are reported by the PO; PostgreSQL spike executed; implementation is already present. RQ-02 has no direct PO answer. T005 ordering missed and is documented in `ai-log.md`.

## Phase 1 — Domain, test first (BR3, BR22/BR1, BR2) — QA Manual T6
- [x] T010 RED `test/booking/domain/BookingRequestPolicyTest` (BR3 120/121, organization 90; BR26 30 d / +1 s; offset required; past start).
- [x] T011 GREEN `main/booking/domain/BookingRequestPolicy`.
- [~] T012 RED `BookingIntervalTest`; deterministic seeded checks cover overlap symmetry and translation invariance (500 cases each). The full P3/P4/P5 boundary suite remains partial.
- [x] T013 GREEN `BookingInterval`, `RefusalClassifier` (PO-approved RQ-01) and `BookingDeadlines.noShowDeadline = min(start + noShow, end)` (PO-approved RQ-03).
- [~] T014 RED `QuotaPolicyTest`; deterministic seeded checks compare the peak to an independent boundary enumerator and check quota monotonicity (500 cases each). The full P2/P7/P8 suite remains partial.
- [x] T015 GREEN `QuotaPolicy.peak`.
- [~] T016 RED `VehicleSelectorTest`; deterministic seeded permutation invariance checks run for 500 candidate sets. Full P6 generated coverage remains partial.
- [x] T017 GREEN `VehicleSelector`.
- [~] T018 `Booking` aggregate transitions: `swapVehicle` and `cancel(Instant now, CancelReason reason)` are immutable and covered by 4 unit tests; creation remains owned by `CreateBooking`, not a domain factory.
- [x] T019 PIT configured on `booking.domain`; report retained under `test-design/pit/results/`: 84/84 killed, 0 survivors/no-coverage, 93% line coverage. Run used the isolated dependency composition.

**Checkpoint 1:** BR1, BR2, BR22 unit rules and BR3 policy are implemented; RED/GREEN commits exist for the original domain tests and request policy. A bounded deterministic property sample and PIT report exist; designed jqwik properties and full domain coverage remain incomplete.

## Phase 2 — Persistence and create (AC1-AC6, AC8)
- [~] T020 RED `BookingMigrationIT` (constraint-only rejection, RLS with non-superuser role, indexes, two organizations).
- [x] T021 GREEN migration named `booking` (number at rebase), `FlywayUpgradeIT` counts.
- [x] T022 [P] A1 and A8 adapters in fleet (`HubVehicles.candidates`, `candidate`) with `HubVehiclesIT`; they join the caller's transaction and scope.
- [~] T023 [P] A5 is supplied by the WW-86 dependency in the local composition; this branch does not carry its implementation or an updated `AccountConcurrencyIT`.
- [~] T024 `CreateBookingIT` and Cucumber `booking/booking.feature`: focused API integration covers create, request policy, idempotency, alternatives and deny-list decision; Gherkin currently executes AC1/AC2 only, with Xray keys pending QA.
- [x] T025 GREEN `application/CreateBooking`, `Availability` (`assign` → `AssignResult`, `EligibilityMode.LIVE`; contract text WW-29), `JdbcBookingRepository`, controller, Problem mapping (23P01 → `OVERLAP`; 55P03/40P01 → 503 `BOOKING_BUSY`, new).
- [x] T026 `GET /bookings`, `GET /bookings/{id}`.
- [x] T027 Idempotency (RQ-08) with `IdempotencyIT` and the in-transaction lookup test.
- [x] T028 Metrics (plan §8).

**Checkpoint 2:** main implementation and focused integration coverage exist; migration-only constraint coverage, executable Cucumber acceptance suite, and several AC/INV cases remain pending or partial.

## Phase 3 — Concurrency (AC5)
- [ ] T030 RED `BookingConcurrencyIT` C1, C2 against a deliberately non-atomic variant (retain failing output).
- [~] T031 GREEN with locks and constraint; run 20 rounds; INV queries.
- [~] T032 [P] C3-C11, C13, C14 interleavings (each pair of plan.md §3).

**Checkpoint 3:** one 200-attempt vehicle race, one 200-attempt quota race, and the BR19 transfer race passed in the prior composition; 20-round repetitions and the remaining interleavings were not run in this session.

## Phase 4 — Ports and reassignment
- [~] T040 RED/GREEN the single `PersonBookingsAdapter` over `BookingCancellation.cancelAllOf` (+ `PersonBookingsPortContractTest`), `VehicleBookingsAdapter`, `OptionalPortWiringIT`, `BookingArchitectureTest`. **Both ports in the first PR with a booking class: this task, T022 and T025 belong to one PR that merges before WW-29, WW-31, WW-87, WW-88.**
- [~] T041 Quota-usage read and shared-predicate test with the enforcement query.
- [~] T042 `Reassignment` (`REQUIRES_NEW`, no caller locks), listener, `ReassignmentSweep` (system-scope listing transaction, per-row organization scope), scheduler; ITs for ranking, no candidate, lost race, lost event, open window, vehicle of another organization, organization binding with no web scope.
- [x] T043 Alternatives integration with WW-29's service (AC7, WW-114).

**Checkpoint 4:** composed dependencies supply the organization and maintenance APIs; local fixture verification is included in the final composition run.

## Phase 5 — Advanced and non-functional
- [~] T050 [P] Microsoft PICT outputs generated with seed 30 and pairwise/triple coverage verified (404/404 pairs; 120 and 84 full-factorial rows). Parameterised execution against WW-113's API oracle remains pending.
- [~] T051 [P] Five deterministic seeded domain properties (500 cases each) cover overlap symmetry/translation, independent quota peak oracle/monotonicity, and selector permutation. API metamorphic relations and stateful sequences remain pending.
- [x] T052 [P] Booking UI, Playwright journey and axe (SLO8, T8): included in `make e2e`, 120/120 scenarios passed; booking journey and screen axe checks passed.
- [~] T053 Update `app/load/k6-booking-flow.js`; SLO1 run on the WW-84 dataset.
- [ ] T054 [P] Optional TLC pilot if QA agrees (RQ-20).
- [ ] T055 Conventional vs advanced comparison at one SHA with seeded variants.

**Checkpoint 5:** SLO4 and SLO8 automated coverage exists; SLO1 staging measurement, PICT API parameterised execution, full property/stateful tests, integrated PIT execution, and variant comparison remain outstanding.

## Phase 6 — Closure
- [~] T060 Final `make verify` ran in an isolated dependency composition, not at PR head: 840 unit tests passed; the integration phase ran 1005 tests and failed with 18 failures + 1 error in WW-86 `AccountConcurrencyIT` due duplicate `PersonBookingsPort` beans. `AcceptanceIT` separately reported 2 stale WW-22 department scenarios that assert the booking table does not exist. Focused WW-30 API/port/concurrency tests and the `@WW30_booking` scenarios passed. Lint and strict docs passed separately; other post-integration targets are recorded from the earlier run. Direct branch compile lacks dependency APIs; no PR-head CI was run.
- [x] T061 AI declaration with tool/model/output and approval provenance is in local `ai-log.md`/handoff; PR #123 was not edited.
- [ ] T062 Agent PR with the implementation SHA, agent and model log, initial and corrected outputs (plan.md AI4 chain, rows 2-3, 7).
- [ ] T063 Independent AI review against the approved criteria; human disposition of every finding recorded in the PR (row 5-6).
- [ ] T064 Convergence step: corrected commit and final CI run on the final SHA (row 7).
- [ ] T065 Human merge of the PR into `main`, then Xray execution imported with the 8 Tests (WW-45 excluded) on the integrated `main` revision (`xray-preflight.py` requires `push` on `main`); new Tests created by QA for the gaps and every `TBD-new-...` tag replaced by the real key before moving features to `app/`.
- [~] T066 PO and QA acceptance. A merge alone does not close the story.


`[!]` records a missed sequence requirement; it is not a completed task. `[~]` means the listed behavior exists but the full task evidence/acceptance is incomplete. Human review, main CI, merge, Xray execution and final acceptance remain external gates.
