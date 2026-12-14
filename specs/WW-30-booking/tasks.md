> Status: Draft / Pending independent approval; approver: none. No task is done. `[P]` = can run in parallel. Paths are under `app/backend/src/main/java/pt/ua/workwheels/` (main) and `app/backend/src/test/java/pt/ua/workwheels/` (test). Every RED task must be a commit of its own showing the intended failure.

## Phase 0 — Gates (no code)
- [ ] T001 Product Owner approval of spec.md and plan.md (Checkpoint 1; the AI author, the assignee on his own proposals and the co-preparer do not count); PO answers or recorded defaults for RQ-01, RQ-02, RQ-03, RQ-16.
- [ ] T002 [P] Agree A1, A5, A8 signatures with Francisco; port semantics and cause parameter (RQ-10, RQ-11); `AssignResult` and `alternatives` shape with WW-29 (RQ-14).
- [ ] T003 [P] PostgreSQL spike (test only): `btree_gist` privilege, exclusion on a range expression, I1 behaviour with a pending update, `lock_timeout` (RQ-19, C12).
- [ ] T004 Independent test design (`specs/WW-30-booking/test-design/`, other agent) from approved ACs; QA approves oracles and negative cases.

- [ ] T005 Record the frozen revision (SHA of approved spec.md, plan.md and Gherkin) in the AI log before T010 (plan.md AI4 evidence chain, rows 1-2).

**Checkpoint 0:** approvals recorded; test-design exists; nothing implemented yet.

## Phase 1 — Domain, test first (BR3, BR22/BR1, BR2) — QA Manual T6
- [ ] T010 RED `test/booking/domain/BookingRequestPolicyTest` (BR3 120/121, organization 90; BR26 30 d / +1 s; offset required; past start).
- [ ] T011 GREEN `main/booking/domain/BookingRequestPolicy`.
- [ ] T012 RED `BookingIntervalTest` and jqwik P3/P4/P5 (half-open, buffer 10:10/10:09, frozen buffer, instants).
- [ ] T013 GREEN `BookingInterval`, `RefusalClassifier` (RQ-01 default B), `BookingDeadlines.noShowDeadline` with its unit test (BR21 literal).
- [ ] T014 RED `QuotaPolicyTest` and jqwik P2/P7/P8 (N/N+1, adjacency, peak example, lowered quota).
- [ ] T015 GREEN `QuotaPolicy.peak`.
- [ ] T016 RED `VehicleSelectorTest` and P6 (slack, battery, identifier, permutation).
- [ ] T017 GREEN `VehicleSelector`.
- [ ] T018 `Booking` aggregate states (create, swap, `cancel(Instant now, CancelReason reason)`) with unit tests.
- [ ] T019 PIT configured on `booking.domain`; first report; review survivors.

**Checkpoint 1:** RED then GREEN commits exist for BR1, BR2, BR3, BR22; PIT report attached.

## Phase 2 — Persistence and create (AC1-AC6, AC8)
- [ ] T020 RED `BookingMigrationIT` (constraint-only rejection, RLS with non-superuser role, indexes, two organizations).
- [ ] T021 GREEN migration named `booking` (number at rebase), `FlywayUpgradeIT` counts.
- [ ] T022 [P] A1 and A8 adapters in fleet (`HubVehicles.candidates`, `candidate`) with `HubVehiclesIT`; they join the caller's transaction and scope.
- [ ] T023 [P] A5 `AccountGuard` (with Francisco) and `AccountConcurrencyIT` update.
- [ ] T024 RED `CreateBookingIT` and Cucumber `booking/booking.feature` for WW-108, WW-109, WW-110, WW-111, WW-113, WW-115 (tags per traceability.md).
- [ ] T025 GREEN `application/CreateBooking`, `Availability` (`assign` → `AssignResult`, `EligibilityMode.LIVE`; contract text WW-29), `JdbcBookingRepository`, controller, Problem mapping (23P01 → `OVERLAP`; 55P03/40P01 → 503 `BOOKING_BUSY`, new).
- [ ] T026 `GET /bookings`, `GET /bookings/{id}`.
- [ ] T027 Idempotency (RQ-08) with `IdempotencyIT` and the in-transaction lookup test.
- [ ] T028 Metrics (plan §8).

**Checkpoint 2:** AC1-AC4, AC6, AC8 scenarios green; refusal rollback test (INV-5) green.

## Phase 3 — Concurrency (AC5)
- [ ] T030 RED `BookingConcurrencyIT` C1, C2 against a deliberately non-atomic variant (retain failing output).
- [ ] T031 GREEN with locks and constraint; run 20 rounds; INV queries.
- [ ] T032 [P] C3-C11, C13, C14 interleavings (each pair of plan.md §3).

**Checkpoint 3:** WW-112 scenario and SLO4 invariants green; 0 deadlocks in C13.

## Phase 4 — Ports and reassignment
- [ ] T040 RED/GREEN the single `PersonBookingsAdapter` over `BookingCancellation.cancelAllOf` (+ `PersonBookingsPortContractTest`), `VehicleBookingsAdapter`, `OptionalPortWiringIT`, `BookingArchitectureTest`. **Both ports in the first PR with a booking class: this task, T022 and T025 belong to one PR that merges before WW-29, WW-31, WW-87, WW-88.**
- [ ] T041 Quota-usage read and shared-predicate test with the enforcement query.
- [ ] T042 `Reassignment` (`REQUIRES_NEW`, no caller locks), listener, `ReassignmentSweep` (system-scope listing transaction, per-row organization scope), scheduler; ITs for ranking, no candidate, lost race, lost event, open window, vehicle of another organization, organization binding with no web scope.
- [ ] T043 Alternatives integration with WW-29's service (AC7, WW-114).

**Checkpoint 4:** WW-33 and WW-86 fixtures run against the real ports; WW-91 AC3 testable.

## Phase 5 — Advanced and non-functional
- [ ] T050 [P] PICT model and generated parameterised tests for WW-113 (T7); keep model and results.
- [ ] T051 [P] Metamorphic and stateful tests (test-strategy §8).
- [ ] T052 [P] Playwright journey + axe (SLO8, T8) and the UI (RQ-24).
- [ ] T053 Update `app/load/k6-booking-flow.js`; SLO1 run on the WW-84 dataset.
- [ ] T054 [P] Optional TLC pilot if QA agrees (RQ-20).
- [ ] T055 Conventional vs advanced comparison at one SHA with seeded variants.

**Checkpoint 5:** SLO1, SLO4, SLO8 evidence attached; PIT and survivors reviewed.

## Phase 6 — Closure
- [ ] T060 `make test`, `make integration`, `make frontend-build`, `make verify` at the PR head; main CI run.
- [ ] T061 AI declaration (tool, model, what it produced) in the PR; handoff-contract §3 AI assistance filled.
- [ ] T062 Agent PR with the implementation SHA, agent and model log, initial and corrected outputs (plan.md AI4 chain, rows 2-3, 7).
- [ ] T063 Independent AI review against the approved criteria; human disposition of every finding recorded in the PR (row 5-6).
- [ ] T064 Convergence step: corrected commit and final CI run on the final SHA (row 7).
- [ ] T065 Human merge of the PR into `main`, then Xray execution imported with the 8 Tests (WW-45 excluded) on the integrated `main` revision (`xray-preflight.py` requires `push` on `main`); new Tests created by QA for the gaps and every `TBD-new-...` tag replaced by the real key before moving features to `app/`.
- [ ] T066 PO and QA acceptance. A merge alone does not close the story.
