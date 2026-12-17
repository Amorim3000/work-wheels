> Status: **PO-authorized implementation in progress; independent QA approval remains pending.** `[P]` = can run in parallel with its siblings; RED = failing test written first from the approved oracle; GREEN = minimal code. Paths are under `app/backend/src/{main,test}/java/pt/ua/workwheels/` (`M/`, `T/`) and `app/backend/src/main/resources/`. Gate before T001: spec and plan approved, QA oracles approved, Q-11 and Q-02 answered; WW-30's first PR (booking table, ports, `Availability`, `reassignBooking`, `CreateBooking`) merged or on the integration branch. Scenario ids (A1.01, C-03, R.01 …) are those of `test-design/`.

# Tasks — WW-87

## Phase 0 — contracts and setup
- [x] T001 Agree the fleet signatures (`reserve`, `releaseReservation`, `leaveHubForTrip`, A2/A3a/A4/A8), `AccountGuard` (A5) and the change of WW-105 `vehicle-current-hub.md:41-42` with Francisco; record the answer in `contracts/fleet-vehicle-effects.md`.
- [ ] T002 [P] Confirm CS-1..CS-6 with the WW-30, WW-31, WW-86, WW-88 owners; confirm the hooks with Nuno (Q-14).
- [x] T003 [P] Create the integration branch from Francisco's stack; list the exact SHAs in `handoff.md`.
- [x] T004 Shared `trip_and_ledger` migration is V23 after composition; includes WW-88 completion fields, constraints, indexes and forced tenant RLS. `FlywayUpgradeIT` counts/assertions updated.
- [~] Checkpoint 0: `FlywayUpgradeIT` passes all 16 migration-upgrade scenarios through V25 on Testcontainers; ledger two-organization read/write isolation and trip cross-tenant read/write denial pass in focused integration tests.

## Phase 1 — billing ledger and hold protocol (US: AC4, AC8; SLO7). Starts first, needs only `TenantContext` and `Clock`
- [~] T010 Partial: hold/release ledger rows, leases, frozen amount/currency, release intents and conditional provider settlement are implemented in `DepositsService`; provider-fault and reconciliation breadth remains under T013–T016.
- [x] T011 [P] jqwik ledger invariant: `LedgerEntryPropertiesTest.eventSequencesNeverLoseTheFrozenIdentityOrSucceedWithoutAProviderIntent` passed 250 randomized event sequences, checking the frozen trip/kind/key/amount and `SUCCEEDED => provider_ref`. Combined with `DepositsContractIT` repeated and concurrent preparation tests (one hold row/one lease) and V23 unique `(trip_id, kind)`, duplicate hold and invalid success are covered.
- [x] T012 `DepositsContractIT` covers repeated preparation/idempotent release, `BUSY` leases, PENDING/SUCCEEDED/FAILED/CLOSED/absent hold states, database-only `Settlement.onTripEnded`, one row per trip/kind, and concurrent hold preparation with one row/one lease claimant. The focused class passed 10/10 after the final amount-response contract update.
- [~] T013 Partial: `StripeClientTest` and `DepositsContractIT.lostCreateResponseRetriesWithTheSameKeyAndKeepsOneHoldRow` use WireMock for protocol/error checks; create HTTP 500 retry confirms one ledger hold and the same provider key. Stripe intent status responses are now rejected unless they use the documented enum. Stub replay/mismatch/forget behavior, the full failure matrix, and negative control remain pending.
- [~] T014 Partial: direct `StripeClient` implements test-key guard, pinned API version, manual capture, metadata, idempotency suffixes, timeouts and validation of PaymentIntent IDs/status enums and response amounts. `DepositsService` now checks create/retrieve/confirm/cancel amounts against the frozen ledger amount; a mismatching retrieve does not confirm, and a mismatching confirmation leaves the hold `PENDING`. `StripeClientTest` passed 8/8; `DepositsContractIT` passed 10/10. Full Stripe outcome/fault matrix and redaction test remain pending.
- [~] T015 Partial: `DepositsService.executeHold` has a lease, bulkhead and conditional writes; one service start success path is tested, but `ExecuteHoldIT` outcome/race matrix and SLO7 are pending.
- [~] T016 Partial: `Reconciler` and scheduled system-scope listing/release processing are implemented with pending-age metric. `DepositsContractIT` verifies release retry after HTTP 500 with the same key and now verifies an expired pending hold with no provider intent closes both ledger rows without contacting Stripe. Crash-point, `SKIP LOCKED`, RLS and process-restart integration tests remain pending.
- [ ] T017 RED `T/billing/Slo7IT` (contract §6 protocol, incl. negative control). GREEN no new code expected; if RED, fix the protocol bug.
- [x] T018 `BillingArchitectureTest` passes (domain framework-free, `billing` does not import `booking` or read its tables, application not importing adapter).
- Checkpoint 1: `make integration` green for the billing package; SLO7 oracle shows 0 duplicates and the negative control shows >0.

## Phase 2 — fleet effects (US: AC7, AC1)
- [~] T020 Partial: reservation/release/start fleet effects and lifecycle causes are implemented. `VehicleTest` covers `RESERVED` and `AVAILABLE` trip starts; full state table/history/version and concurrency tests remain pending.
- [ ] T021 [P] RED `T/fleet/StartEffectsConcurrencyIT`: `leaveHubForTrip` vs `markUnderMaintenance`, vs `deactivate`, vs `startRelocation`. GREEN lock handling.
- [ ] T022 [P] In-memory fake for `VehicleHubs`/`FleetApi` additions for booking unit tests (same interface).
- Checkpoint 2: fleet tests green; in-transit vehicle refused.

## Phase 3 — trip aggregate and start (US: AC1, AC2, AC3, AC4, AC5, AC8)
- [~] T030 Partial: aggregate start/end/extension and policies plus deterministic/jqwik tests exist; eligibility was integrated and a mocked service success test added. Full A-01 properties and scenarios remain pending.
- [~] T031 Partial: Tx1/provider/Tx2 service, persistence, routes and error handling are implemented; `TripStartServiceTest`, focused controller mappings and `TripRlsIT` pass. Activation rechecks a concurrent account cancellation. Cucumber, crash recovery, full swap and tenant contract suites remain pending.
- [~] T032 Partial: immediate-use route reuses booking creation/start, required `Idempotency-Key` format is validated as 422, and `TripStartServiceTest` verifies a sequential retry returns the existing active trip without preparing/executing another hold. Cucumber, HTTP retry/refusal and concurrent start cases remain pending.
- [~] T033 Partial: `BookingClockIT.startRequestRacingNoShowAtDeadlineNeverActivatesAReleasedBooking` races the real start endpoint against the real PostgreSQL no-show sweep for 200 iterations at the deadline, asserting committed booking/trip/fleet/ledger state. The remaining C-03, C-05, C-07, C-08, C-09, C-10, C-11, C-14 and C-16 start/swap races remain pending.
- [~] T034 Partial: trip read/query ports, owner-filtered routes, active trip lookup and WW-30 adapter wiring are implemented. `EndTripConcurrencyIT.tripReadsHideAttemptsAndOtherEmployeesActiveTrips` verifies against PostgreSQL/MockMvc that another employee gets 204 rather than seeing the active trip, a `START_FAILED` attempt is hidden as 404 `TRIP_NOT_FOUND`, and the owner gets 204 when no active trip remains; focused Failsafe method passed 1/1. History/query pagination and cross-story status contract tests remain pending.
- [ ] T035 RED `T/booking/StartRecoveryIT` for R.01–R.05 of the design and the crash points of plan §7. GREEN as needed.
- [ ] T036 Pending Q-21 policy: the PO accepted a shared per-subject limiter and a cap of three refused attempts per booking. The cap check is already implemented and `TripStartServiceTest` now verifies the fourth refusal is stopped before another hold is prepared. The request quota/window and whether the shared limiter is process-local or distributed are still undecided, so the 429 limiter on both routes cannot be completed without inventing policy.
- [~] T037 Partial: account cancellation locks confirmed bookings, fails `STARTING` attempts, releases fleet reservations and requests release for their holds; its two unit tests pass. The withdrawal listener now consumes Fleet's after-commit event directly, and the recovery sweep keyset-paginates; `ReassignmentSweepTest` passes. End-to-end reassignment/swap remains pending.
- [ ] T038 If WW-31 merged first: wire `TripReads.productTripStatusOfBooking` into its step 6 (`tripId` in `BOOKING_IN_PROGRESS`).
- Checkpoint 3: all AC1–AC5, AC8 scenarios green on the stub; invariants query green after every concurrent test.

## Phase 4 — clock job (US: AC6, AC7); the clock is this story's, the reassignment sweep WW-30's
- [~] T040 Partial: `BookingClock` uses injected `Clock`, per-organization transactions, paginated due/no-show queries and exposes `workwheels.booking.clock.lag`; feature tests and tenant-bound/no-show race integration remain pending.
- [~] T041 Partial: `BookingClockIT` verifies with a fixed clock and PostgreSQL that an expired `STARTING` trip loses to no-show: booking becomes `RELEASED`, trip becomes `START_FAILED:BOOKING_RELEASED`, reserved vehicle returns to `AVAILABLE`, one deposit release is queued, and hub occupancy is zero. A second test verifies a single clock sweep releases due bookings in two organizations; a third checks the approved Q-04 45-second in-flight grace and eventual release after it expires. Focused Failsafe passed 3/3. Only the 200-iteration start/no-show latch race remains pending.
- Checkpoint 4: no iteration shows both a trip and a release; `workwheels.booking.clock.lag` present.

## Phase 5 — quality, UI, evidence
- [x] T050 `BookingArchitectureTest` passes (domain framework-free, other modules only through `api`, adapters not used by application).
- [~] T051 Partial: Stripe call duration, rate-limit/bulkhead and pending-age metrics are implemented; redaction and meter contract tests remain pending.
- [~] T052 [P] Playwright + axe flows cover confirmed-booking start with pending/refused retry messages, immediate use with an idempotency key, plus WW-88 end/alternative flows. All three trip E2E cases passed in the isolated run; the full stack had 131/141 tests pass, with existing unrelated failures.
- [ ] T053 [P] Opt-in `@Tag("stripe-test-mode")` suite (a person with a test key runs it once; attach the result; confirms S4, S14, S20, S21, S7).
- [ ] T054 Update `docs`: OpenAPI text, ADR 0007 note and baseline wording by their owners (not by this story); `make docs-build` if docs change.
- [~] T055 Run `make test`, `make integration`, `make frontend-build`, `make verify`. Latest `make verify` (2026-12-17): lint passed and 930 backend unit tests passed; Failsafe completed 1055 tests with 1 existing `SyntheticDataLoaderIT` inventory assertion failure and 393 Cucumber context errors (`Unable to determine Dialect without JDBC metadata`). WW-87/88 focused integrations passed, including `DepositsContractIT` 7/7 and `EndTripConcurrencyIT` 6/6. Verify stopped before frontend/simulator/scripts/docs stages. Earlier standalone frontend tests were 251/252 due unrelated Areas expectation; details below.
- [ ] T056 Replace every `@TEST_TBD-new-split-of-WW-94-*` tag by the real Xray key created by QA before the features are copied under `app/`; `.github/scripts/xray-preflight.py` accepts nothing else.
- [ ] T057 AI declaration in the PR (tool and model, what it produced, what was reviewed) per `qa/handoff-contract.md` section 3.
- [ ] T058 Independent AI review of the PR against the approved criteria; record each finding with the human disposition (accepted, rejected, false positive) and its verification.
- [ ] T059 Xray execution import on the integrated revision; PO and QA acceptance recorded (QA Manual Checkpoint 2/3). No mandatory scenario stays `@wip` or `@Disabled` at the final revision.

## Verification checkpoint — 2026-12-16

- `make test`: passed, 927 backend unit tests. `make lint`: passed (Spotless, frontend Prettier/TypeScript, Ruff).
- Billing contract tests passed 4/4, including release retry with the same provider idempotency key after HTTP 500. `FlywayUpgradeIT` passed 16/16 and `TripRlsIT` passed 1/1.
- The direct full Failsafe run reached 1044 tests. The main integration classes for booking, trip RLS, ledger, fleet and migrations passed; the tail failed in Cucumber after PostgreSQL exhausted connection slots and in one unrelated synthetic-inventory assertion. A clean isolated Cucumber rerun reached all 393 scenarios but existing undefined steps, Mockito matcher misuse and unavailable Authentik caused 3 failures/64 errors.
- Isolated `make e2e BASE_PROJECT=ww87-88-final PORT_OFFSET=300`: all three trip scenarios passed (start with pending/refusal retry, immediate-use idempotency, return and alternative hub). Overall suite was 131/141; remaining failures were in existing non-trip specs. `make frontend-build` passed 251/252 tests but stopped at the unrelated `Areas.test.ts` relocation-form expectation.
- The combined `make verify` final outcome is recorded in the latest handoff and AI log. Stripe opt-in execution, start/no-show/reconciliation race matrix, Xray keys/import, independent review/QA approval and PO/QA acceptance remain pending; this log does not claim them complete.
- Checkpoint 5: PR with requirement trace, evidence honestly labelled (stub vs test mode), no secrets, human approval of the merge.
- Follow-up contract check: `DepositsContractIT.releaseDoesNotChangeFailedOrClosedHold` passed in the focused 5/5 run. Both terminal hold states return `NOTHING_HELD`, retain the hold unchanged and create no release row; PENDING, SUCCEEDED and absent-hold paths are covered by the other contract cases.
- Stripe protocol follow-up: `StripeClientTest` passed 6/6 after a RED test demonstrated that an unknown provider status had been accepted. The client now rejects any PaymentIntent status outside Stripe's documented set; the full response amount validation and failure matrix remain pending.
- Concurrency follow-up: `DepositsContractIT.simultaneousHoldPreparationCreatesOneLedgerRowAndOneLease` passed against Testcontainers PostgreSQL. Two barrier-synchronized callers produced exactly one hold row and one lease claim; both outcomes were limited to `NEW`/`BUSY`.
- Stripe amount follow-up: a RED-first WireMock test proved `StripeClient.create` previously accepted a provider amount mismatch. The create response is now rejected unless its amount equals the ledger amount; `StripeClientTest` passed 7/7 and `DepositsContractIT` passed 7/7 with provider fixtures returning the frozen amount.
- Final validation: `make verify` lint and 930 unit tests passed. Failsafe completed 1055 tests, with only the pre-existing synthetic-inventory assertion plus 393 AcceptanceIT context errors from Hibernate being unable to determine the PostgreSQL dialect/metadata; the integration phase stopped before frontend and later targets. Focused WW-87 billing tests pass 7/7.

## Continuation checkpoint — 2026-12-17

- Resumed from `cd41d6c`; the branch began 16 commits ahead of origin. Added tests only; the working tree's pre-existing untracked `codex-session-WW-87-88.md` was preserved.
- `TripStartServiceTest,StripeClientTest` passed (2 TripStartService tests, 8 StripeClient tests). The attempt-cap check was present at the checkpoint; the new test guards it.
- `BookingClockIT` passed 4/4, including 200 synchronized start/no-show races at the stored deadline through MockMvc and PostgreSQL. `DepositsContractIT` passed 11/11, including the no-provider-intent close path. These focused runs do not replace the known failing global integration run.
- Q-21 remains open only for per-subject quota/window and deployment scope of the shared limiter. The accepted three-refusal booking cap is covered.
- Stripe test-mode execution, QA oracle approval, Xray split/import, independent human review and PO/QA acceptance remain external. No credentials were used, and no evidence or approval is claimed.
