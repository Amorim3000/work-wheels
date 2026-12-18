> Status: **PO-authorized implementation in progress; independent QA approval remains pending.** `[P]` = can run in parallel with its siblings; RED = failing test written first from the approved oracle; GREEN = minimal code. Paths are under `app/backend/src/{main,test}/java/pt/ua/workwheels/` (`M/`, `T/`) and `app/backend/src/main/resources/`. Gate before T001: spec and plan approved, QA oracles approved, Q-11 and Q-02 answered; WW-30's first PR (booking table, ports, `Availability`, `reassignBooking`, `CreateBooking`) merged or on the integration branch. Scenario ids (A1.01, C-03, R.01 …) are those of `test-design/`.

# Tasks — WW-87

## Phase 0 — contracts and setup
- [x] T001 Agree the fleet signatures (`reserve`, `releaseReservation`, `leaveHubForTrip`, A2/A3a/A4/A8), `AccountGuard` (A5) and the change of WW-105 `vehicle-current-hub.md:41-42` with Francisco; record the answer in `contracts/fleet-vehicle-effects.md`.
- [ ] T002 [P] Confirm CS-1..CS-6 with the WW-30, WW-31, WW-86, WW-88 owners; confirm the hooks with Nuno (Q-14).
- [x] T003 [P] Create the integration branch from Francisco's stack; list the exact SHAs in `handoff.md`.
- [x] T004 Shared `trip_and_ledger` migration is V23 after composition; includes WW-88 completion fields, constraints, indexes and forced tenant RLS. `FlywayUpgradeIT` counts/assertions updated.
- [~] Checkpoint 0: `FlywayUpgradeIT` passes all 16 migration-upgrade scenarios through V25 on Testcontainers; ledger two-organization read/write isolation and trip cross-tenant read/write denial pass in focused integration tests.

## Phase 1 — billing ledger and hold protocol (US: AC4, AC8; SLO7). Starts first, needs only `TenantContext` and `Clock`
- [x] T010 Hold and release ledger rows, leases (45 s), frozen amount and currency, release intents and conditional settlement in `DepositsService`. An attempt whose outcome is `UNRESOLVED` keeps its lease until the attempt is ended.
- [x] T011 [P] jqwik ledger invariant: `LedgerEntryPropertiesTest.eventSequencesNeverLoseTheFrozenIdentityOrSucceedWithoutAProviderIntent` passed 250 randomized event sequences, checking the frozen trip/kind/key/amount and `SUCCEEDED => provider_ref`. Combined with `DepositsContractIT` repeated and concurrent preparation tests (one hold row/one lease) and V23 unique `(trip_id, kind)`, duplicate hold and invalid success are covered.
- [x] T012 `DepositsContractIT` covers repeated preparation/idempotent release, `BUSY` leases, PENDING/SUCCEEDED/FAILED/CLOSED/absent hold states, database-only `Settlement.onTripEnded`, one row per trip/kind, and concurrent hold preparation with one row/one lease claimant. The focused class passed 10/10 after the final amount-response contract update.
- [x] T013 `support/StripeStub.java` is one stateful provider that follows contract section 5 (idempotency store with replay, parameter mismatch, execution counters, injected faults). `StripeClientTest` and `DepositsContractIT` cover 429, 5xx, lost answers and amount mismatch.
- [~] T014 Partial: key guard, pinned version, manual capture, metadata, keys, configurable timeouts, `held/refused/unconfirmed` classification and amount checks are implemented and tested. The redaction matrix beyond `RATE_LIMITED` is not tested.
- [x] T015 `executeHold` looks the intent up before it creates or confirms again; only `SUCCEEDED` recorded in the ledger activates a trip. Covered by `DepositsContractIT`, `TripStartIT` and `PaymentDuplicationIT`.
- [~] T016 Partial: the reconciler also records lost confirmations (it only reads the provider for holds) and never touches the hold of a running trip (`TripStartIT`). Ten process-restart cases pass in `PaymentDuplicationIT`. There is no dedicated test of `SKIP LOCKED` with more than two workers.
- [x] T017 SLO7 harness `PaymentDuplicationIT`: three seeds (87100, 87101, 87102), 146 delivered faults each, every type F1–F8 at least 17 times, 147/146/144 retries, 0 duplicates, checked against the provider's own record. Negative controls NC-1 and NC-2 are detected by the same oracles.
- [x] T018 `BillingArchitectureTest` passes (domain framework-free, `billing` does not import `booking` or read its tables, application not importing adapter).
- Checkpoint 1: `make integration` green for the billing package; SLO7 oracle shows 0 duplicates and the negative control shows >0.

## Phase 2 — fleet effects (US: AC7, AC1)
- [~] T020 Partial: reservation/release/start fleet effects and lifecycle causes are implemented. `VehicleTest` covers `RESERVED` and `AVAILABLE` trip starts; full state table/history/version and concurrency tests remain pending.
- [x] T021 [P] `StartEffectsConcurrencyIT` races start vs maintenance, reservation vs relocation, and start vs deactivation 50 times each against PostgreSQL; no in-transit reservation or inactive in-use state is produced. Class passed 3/3 (150 races).
- [x] T022 [P] Added stateful `InMemoryVehicleHubs` implementing the public port; `TripStartServiceTest` now verifies the Fleet state transition rather than mocking it. Focused unit suite passed.
- Checkpoint 2: fleet tests green; in-transit vehicle refused.

## Phase 3 — trip aggregate and start (US: AC1, AC2, AC3, AC4, AC5, AC8)
- [x] T030 Aggregate, policies and properties, plus executable scenarios for AC1–AC8.
- [x] T031 Start in two transactions with the provider call outside both. Swap during payment, interrupted attempts, cancellation during payment and the end of the grace are covered by `TripStartIT` and `TripDeadlineRaceIT`.
- [x] T032 Immediate use: repeated key returns the same trip even after it ended; a refusal leaves no booking, reserved vehicle or funds; booking refusals keep their documented codes (`TripStartIT`).
- [x] T033 `TripDeadlineRaceIT` (200 rounds at the no-show deadline, 100 at the end of the grace, both outcomes required), `StartConcurrencyIT`, `StartEffectsConcurrencyIT` and the parallel phases of `PaymentDuplicationIT`.
- [~] T034 Partial: trip read/query ports, owner-filtered routes, active trip lookup and WW-30 adapter wiring are implemented. `EndTripConcurrencyIT.tripReadsHideAttemptsAndOtherEmployeesActiveTrips` verifies against PostgreSQL/MockMvc that another employee gets 204 rather than seeing the active trip, a `START_FAILED` attempt is hidden as 404 `TRIP_NOT_FOUND`, and the owner gets 204 when no active trip remains; focused Failsafe method passed 1/1. History/query pagination and cross-story status contract tests remain pending.
- [x] T035 Ten restart cases in `PaymentDuplicationIT`. A response lost after activation is covered by a repeated start that returns 200, not by a restart.
- [x] T036 Q-21 implemented: configurable rolling-window quota defaults to 10 requests/60 seconds per subject, shared across the booking-start and immediate-start routes in the single-instance MVP. `TripStartRateLimiterTest` covers the tenth/eleventh request, subject isolation and exact expiry; `EndTripConcurrencyIT.startRoutesSharePerSubjectRequestQuota` covers the cross-route HTTP 429 contract. The separate cap of three refused payment attempts per booking remains covered by `TripStartServiceTest`.
- [~] T037 Partial: cancellation by account, swap and reassignment of an open attempt are covered (`TripStartIT.anOpenAttemptFollowsItsBookingToTheReassignedVehicle`). The withdrawal listener has no end-to-end test with a trip attempt open.
- [ ] T038 If WW-31 merged first: wire `TripReads.productTripStatusOfBooking` into its step 6 (`tripId` in `BOOKING_IN_PROGRESS`).
- Checkpoint 3: all AC1–AC5, AC8 scenarios green on the stub; invariants query green after every concurrent test.

## Phase 4 — clock job (US: AC6, AC7); the clock is this story's, the reassignment sweep WW-30's
- [x] T040 `BookingClock` takes the booking lock first, so the opening window, no-show and cancellation cannot interleave (`TripDeadlineRaceIT`, `BookingClockIT`).
- [x] T041 `BookingClockIT` verifies with a fixed clock and PostgreSQL that an expired `STARTING` trip loses to no-show: booking becomes `RELEASED`, trip becomes `START_FAILED:BOOKING_RELEASED`, reserved vehicle returns to `AVAILABLE`, one deposit release is queued, and hub occupancy is zero. A second test verifies one sweep releases due bookings in two organizations; a third checks the approved Q-04 45-second in-flight grace; the fourth races the real start endpoint and no-show sweep for 200 deadline iterations and asserts no released booking activates. `BookingClockIT` passed 4/4 in the grouped integration run.
- Checkpoint 4: no iteration shows both a trip and a release; `workwheels.booking.clock.lag` present.

## Phase 5 — quality, UI, evidence
- [x] T050 `BookingArchitectureTest` passes (domain framework-free, other modules only through `api`, adapters not used by application).
- [~] T051 Partial: Stripe call duration, provider-rate-limit/bulkhead and pending-age metrics are implemented. Contract tests verify provider 429 and one-slot bulkhead metric behavior; redaction and broader meter contract tests remain pending.
- [x] T052 Playwright and axe flows with mocked answers, plus one journey with nothing mocked: an employee starts an immediate use and returns the vehicle, against the stateful provider stub (`app/compose.e2e.yml`).
- [ ] T053 [P] Opt-in `@Tag("stripe-test-mode")` suite (a person with a test key runs it once; attach the result; confirms S4, S14, S20, S21, S7).
- [ ] T054 Update `docs`: OpenAPI text, ADR 0007 note and baseline wording by their owners (not by this story); `make docs-build` if docs change.
- [x] T055 Grouped focused runs and the global verification. See "Review corrections" in `handoff.md` for the global verification of this revision.
- [ ] T056 QA creates the Xray Tests of the WW-94 split; then replace the umbrella tag `@TEST_WW-94` in `features/booking/trip-start.feature` by the key of each criterion.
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
- `TripStartServiceTest` and `StripeClientTest` passed (2 and 8 tests). `BookingClockIT` passed 4/4, including 200 synchronized start/no-show races at the stored deadline through MockMvc and PostgreSQL. `StartConcurrencyIT` passed 1/1, proving two concurrent starts yield one trip and one provider hold. `DepositsContractIT` passed 11/11, including the no-provider-intent close path. These focused runs do not replace the known failing global integration run.
- Q-21's request quota, window and MVP deployment scope are recorded as decided in `decisions.md`; implementation and focused tests are complete. The separate three-refusal booking cap remains covered.
- Stripe test-mode execution, QA oracle approval, Xray split/import, independent human review and PO/QA acceptance remain external. No credentials were used, and no evidence or approval is claimed.

## Focused technical continuation — 2026-12-17

- Grouped unit suite passed 14/14: `TripStartServiceTest`, `StripeClientTest`, `SettlementServiceTest`, `EndTripServiceTest`.
- Grouped Failsafe suite passed 36/36: `StartConcurrencyIT` 2, `StartEffectsConcurrencyIT` 3, `BookingClockIT` 4, `DepositsContractIT` 13, `EndTripConcurrencyIT` 12, `VehicleReturnConcurrencyIT` 2. Includes 150 fleet lifecycle races, 200 no-show/start deadline races, concurrent start idempotency, provider 429/bulkhead and lost-create recovery.
- Fixed a real concurrent-start response race: after both requests confirm the same hold, the second activation now returns the already-active trip (`200`) instead of `BOOKING_CANCELLED`.
- SLO7's full injected-fault/restart harness, broad recovery crash points, remaining start/swap matrix and route-level per-subject 429 limiter remain technical work. The route limiter alone awaits Q-21 quota/window and local-vs-distributed scope decisions.
- One initial grouped run exposed a test-only shared-meter assumption (expected absolute counter 1); fixed to assert the per-test delta. Final grouped reports are all green. `make verify` was not repeated due recorded unrelated global failures.
- Added `DepositsContractIT.lostConfirmResponseRetrievesAndRetriesTheSamePaymentIntent`: an HTTP 500 on confirm leaves the hold pending; retry retrieves the stored intent, reuses the confirm key and settles one hold. Billing suite passed 14/14; the grouped Failsafe suite then passed 37/37. SLO7's full fault/restart harness and remaining recovery crash points remain technical follow-up.
- Extended recovery evidence with 50 holds: create and confirm failures produced 100 observed HTTP 500 responses and 100 retries, ending with 50 unique `SUCCEEDED` holds; concurrent reconciler workers executed one cancellation. `DepositsContractIT` passed 16/16; final grouped Failsafe passed 39/39. This is partial SLO7 evidence, not the full protocol.
