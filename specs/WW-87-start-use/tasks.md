> Status: **PO-authorized implementation in progress; independent QA approval remains pending.** `[P]` = can run in parallel with its siblings; RED = failing test written first from the approved oracle; GREEN = minimal code. Paths are under `app/backend/src/{main,test}/java/pt/ua/workwheels/` (`M/`, `T/`) and `app/backend/src/main/resources/`. Gate before T001: spec and plan approved, QA oracles approved, Q-11 and Q-02 answered; WW-30's first PR (booking table, ports, `Availability`, `reassignBooking`, `CreateBooking`) merged or on the integration branch. Scenario ids (A1.01, C-03, R.01 …) are those of `test-design/`.

# Tasks — WW-87

## Phase 0 — contracts and setup
- [x] T001 Agree the fleet signatures (`reserve`, `releaseReservation`, `leaveHubForTrip`, A2/A3a/A4/A8), `AccountGuard` (A5) and the change of WW-105 `vehicle-current-hub.md:41-42` with Francisco; record the answer in `contracts/fleet-vehicle-effects.md`.
- [ ] T002 [P] Confirm CS-1..CS-6 with the WW-30, WW-31, WW-86, WW-88 owners; confirm the hooks with Nuno (Q-14).
- [x] T003 [P] Create the integration branch from Francisco's stack; list the exact SHAs in `handoff.md`.
- [x] T004 Shared `trip_and_ledger` migration is V23 after composition; includes WW-88 completion fields, constraints, indexes and forced tenant RLS. `FlywayUpgradeIT` counts/assertions updated.
- [ ] Checkpoint 0: migration applies on Testcontainers; dedicated two-organization RLS test for both tables remains pending.

## Phase 1 — billing ledger and hold protocol (US: AC4, AC8; SLO7). Starts first, needs only `TenantContext` and `Clock`
- [~] T010/T012 Partial implementation: hold/release ledger rows, leases, frozen amount/currency, release intents and conditional provider settlement are implemented in `DepositsService`; pure release settlement cases are covered by `ReleaseSettlementTest`. `DepositsContractIT`, full approved transition matrix, and ledger concurrency checks remain pending.
- [ ] T011 [P] RED jqwik: any sequence of events leaves at most one hold per trip and never `SUCCEEDED` without `provider_ref`. GREEN same.
- [ ] T012 RED `T/billing/application/DepositsContractIT`: `prepareHold` twice → one row; `BUSY` while leased; `requestRelease` in each hold state and twice (never touches the hold row), `Settlement.onTripEnded`; unique `(trip_id, kind)`. GREEN `M/billing/application/Deposits`, `M/billing/adapter/persistence/JdbcLedgerRepository`.
- [~] T013 Partial: `StripeClientTest` uses WireMock for wire assertions and error propagation; the contract Stripe stub with replay/mismatch/forget/failure injection and negative control remains pending.
- [~] T014 Partial: direct `StripeClient` implements test-key guard, pinned API version, manual capture, metadata, idempotency suffixes and timeouts; five WireMock tests pass. Full outcome matrix and redaction test remain pending.
- [~] T015 Partial: `DepositsService.executeHold` has a lease, bulkhead and conditional writes; one service start success path is tested, but `ExecuteHoldIT` outcome/race matrix and SLO7 are pending.
- [~] T016 Partial: `Reconciler` and scheduled system-scope listing/release processing are implemented with pending-age metric; crash-point, `SKIP LOCKED`, RLS and restart integration tests remain pending.
- [ ] T017 RED `T/billing/Slo7IT` (contract §6 protocol, incl. negative control). GREEN no new code expected; if RED, fix the protocol bug.
- [ ] T018 `BillingArchitectureTest` (domain framework-free, `billing` does not import `booking` or read its tables, application not importing adapter).
- Checkpoint 1: `make integration` green for the billing package; SLO7 oracle shows 0 duplicates and the negative control shows >0.

## Phase 2 — fleet effects (US: AC7, AC1)
- [~] T020 Partial: reservation/release/start fleet effects and lifecycle causes are implemented. `VehicleTest` covers `RESERVED` and `AVAILABLE` trip starts; full state table/history/version and concurrency tests remain pending.
- [ ] T021 [P] RED `T/fleet/StartEffectsConcurrencyIT`: `leaveHubForTrip` vs `markUnderMaintenance`, vs `deactivate`, vs `startRelocation`. GREEN lock handling.
- [ ] T022 [P] In-memory fake for `VehicleHubs`/`FleetApi` additions for booking unit tests (same interface).
- Checkpoint 2: fleet tests green; in-transit vehicle refused.

## Phase 3 — trip aggregate and start (US: AC1, AC2, AC3, AC4, AC5, AC8)
- [~] T030 Partial: aggregate start/end/extension and policies plus deterministic/jqwik tests exist; eligibility was integrated and a mocked service success test added. Full A-01 properties and scenarios remain pending.
- [~] T031 Partial: Tx1/provider/Tx2 service, persistence, routes and error handling are implemented; `TripStartServiceTest` covers accepted hold/activation and hard-safety recheck. Cucumber, recovery, swap and tenant contract suites remain pending.
- [~] T032 Partial: immediate-use route reuses booking creation/start, and required `Idempotency-Key` format is validated as 422; Cucumber and retry/refusal scenarios remain pending.
- [ ] T033 RED `T/booking/StartConcurrencyIT` for the cases C-03, C-05, C-07, C-08, C-09, C-10, C-11, C-14, C-16 of `test-design/concurrency-and-isolation.md`, with latches. GREEN lock order, lease use, swap restarts (full rollback, `reassignBooking`, at most 2).
- [~] T034 Partial: trip read/query ports, owner-filtered routes, active trip lookup and WW-30 adapter wiring are implemented. Contract tests for hidden attempts, history and cross-story status remain pending.
- [ ] T035 RED `T/booking/StartRecoveryIT` for R.01–R.05 of the design and the crash points of plan §7. GREEN as needed.
- [ ] T036 RED per-subject rate limit (429) on both start routes and `START_ATTEMPTS_EXHAUSTED` (Proposed cap); GREEN limiter in `api` (shared with WW-85; the first story to merge builds it), attempt counter.
- [ ] T037 RED/GREEN extend WW-30's `BookingReassignment.reassignBooking` with `releaseReservation(old)`/`reserve(new)` for an open window and the `STARTING` attempt's `trip.vehicle_id`; extend WW-30's `BookingCancellation` shared step (`STARTING` attempt → `START_FAILED` + `requestRelease`; guarded `releaseReservation`).
- [ ] T038 If WW-31 merged first: wire `TripReads.productTripStatusOfBooking` into its step 6 (`tripId` in `BOOKING_IN_PROGRESS`).
- Checkpoint 3: all AC1–AC5, AC8 scenarios green on the stub; invariants query green after every concurrent test.

## Phase 4 — clock job (US: AC6, AC7); the clock is this story's, the reassignment sweep WW-30's
- [~] T040 Partial: `BookingClock` uses injected `Clock`, per-organization transactions and exposes `workwheels.booking.clock.lag`; feature tests and tenant-bound clock integration remain pending.
- [ ] T041 RED `T/booking/NoShowRaceIT` C-01, C-02, C-17 of the design (200 iterations, latches). GREEN the grace rule on `trip.start_requested_at` (if the PO accepts it), release through the shared step; two-organization listing test for the clock.
- Checkpoint 4: no iteration shows both a trip and a release; `workwheels.booking.clock.lag` present.

## Phase 5 — quality, UI, evidence
- [ ] T050 `BookingArchitectureTest` (domain framework-free, other modules only through `api`, adapters not used by application).
- [~] T051 Partial: Stripe call duration, rate-limit/bulkhead and pending-age metrics are implemented; redaction and meter contract tests remain pending.
- [ ] T052 [P] Playwright + axe start flow: confirmed booking, immediate use, pending and refused messages. Frontend files under `app/frontend/` (paths to be fixed by the frontend owner).
- [ ] T053 [P] Opt-in `@Tag("stripe-test-mode")` suite (a person with a test key runs it once; attach the result; confirms S4, S14, S20, S21, S7).
- [ ] T054 Update `docs`: OpenAPI text, ADR 0007 note and baseline wording by their owners (not by this story); `make docs-build` if docs change.
- [ ] T055 Run `make test`, `make integration`, `make frontend-build`, `make verify`.
- [ ] T056 Replace every `@TEST_TBD-new-split-of-WW-94-*` tag by the real Xray key created by QA before the features are copied under `app/`; `.github/scripts/xray-preflight.py` accepts nothing else.
- [ ] T057 AI declaration in the PR (tool and model, what it produced, what was reviewed) per `qa/handoff-contract.md` section 3.
- [ ] T058 Independent AI review of the PR against the approved criteria; record each finding with the human disposition (accepted, rejected, false positive) and its verification.
- [ ] T059 Xray execution import on the integrated revision; PO and QA acceptance recorded (QA Manual Checkpoint 2/3). No mandatory scenario stays `@wip` or `@Disabled` at the final revision.
- Checkpoint 5: PR with requirement trace, evidence honestly labelled (stub vs test mode), no secrets, human approval of the merge.
