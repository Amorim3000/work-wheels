> Status: **PO-authorized implementation in progress; independent QA approval remains pending.** `[P]` = can run in parallel with its siblings; RED = failing test written first from the approved oracle; GREEN = minimal code. Paths are under `app/backend/src/{main,test}/java/pt/ua/workwheels/` (`M/`, `T/`) and `app/backend/src/main/resources/`. Gate before T001: spec and plan approved, QA oracles approved, Q-11 and Q-02 answered; WW-30's first PR (booking table, ports, `Availability`, `reassignBooking`, `CreateBooking`) merged or on the integration branch. Scenario ids (A1.01, C-03, R.01 …) are those of `test-design/`.

# Tasks — WW-87

## Phase 0 — contracts and setup
- [x] T001 Agree the fleet signatures (`reserve`, `releaseReservation`, `leaveHubForTrip`, A2/A3a/A4/A8), `AccountGuard` (A5) and the change of WW-105 `vehicle-current-hub.md:41-42` with Francisco; record the answer in `contracts/fleet-vehicle-effects.md`.
- [ ] T002 [P] Confirm CS-1..CS-6 with the WW-30, WW-31, WW-86, WW-88 owners; confirm the hooks with Nuno (Q-14).
- [x] T003 [P] Create the integration branch from Francisco's stack; list the exact SHAs in `handoff.md`.
- [~] T004 Migration `trip_and_ledger` (name by purpose; number at rebase, after WW-30's `booking`): `trip`, `ledger_entry` (with `lease_owner`), constraints, the FK and CHECKs WW-88 needs, indexes, RLS ENABLE+FORCE + `_tenant` policies; update `FlywayUpgradeIT` counts. File: `src/main/resources/db/migration/`. Shared trip/ledger schema and WW-88 fields are written as V23; migration execution is blocked by dependency-stack compile failures documented in handoff.
- Checkpoint 0: migration applies on Testcontainers; two-organization RLS test for both tables is RED then GREEN (`T/TenantIsolationIT`).

## Phase 1 — billing ledger and hold protocol (US: AC4, AC8; SLO7). Starts first, needs only `TenantContext` and `Clock`
- [~] T010 RED `T/billing/domain/HoldProtocolTest`: core immutable ledger transitions, provider-intent and terminal-state guards; full transition matrix and compilation remain pending, `confirm_requested_at` requires `provider_ref`, key derivation (`trip:{id}:KIND`, `/create`, `/confirm`). GREEN `M/billing/domain/{LedgerEntry,EntryStatus,Kind,HoldProtocol}`.
- [ ] T011 [P] RED jqwik: any sequence of events leaves at most one hold per trip and never `SUCCEEDED` without `provider_ref`. GREEN same.
- [ ] T012 RED `T/billing/application/DepositsContractIT`: `prepareHold` twice → one row; `BUSY` while leased; `requestRelease` in each hold state and twice (never touches the hold row), `Settlement.onTripEnded`; unique `(trip_id, kind)`. GREEN `M/billing/application/Deposits`, `M/billing/adapter/persistence/JdbcLedgerRepository`.
- [ ] T013 RED `T/billing/StripeStubTest` (the stub itself: replay, mismatch, 409, forget-after-N, failure injection, counters; spec contract §5). GREEN `T/support/StripeHttpStub` (WireMock + transformer). Negative control included.
- [ ] T014 RED `T/billing/application/StripeClientTest` for every row of the outcome table; startup refusal for a non-test key; redaction. GREEN `M/billing/application/StripeClient` (`RestClient`, explicit keys, no auto-retry, pinned API version).
- [ ] T015 RED `T/billing/application/ExecuteHoldIT` (accepted, declined, insufficient funds, requires_action, timeout after execute, reset, 500 before/after, 409, 429, replay, lease; stale owner writes nothing; no `confirm` once a release row exists; bulkhead full). GREEN `executeHold` with conditional writes, `StripeBulkhead`.
- [ ] T016 RED `T/billing/application/ReconcilerIT` at each crash point of plan §7 (second Spring context for restart), every row of the release table of the billing contract, 24 h rule via stub forget switch, `SKIP LOCKED` with two instances, two-organization listing under forced RLS. GREEN `M/billing/application/Reconciler`, scheduling config.
- [ ] T017 RED `T/billing/Slo7IT` (contract §6 protocol, incl. negative control). GREEN no new code expected; if RED, fix the protocol bug.
- [ ] T018 `BillingArchitectureTest` (domain framework-free, `billing` does not import `booking` or read its tables, application not importing adapter).
- Checkpoint 1: `make integration` green for the billing package; SLO7 oracle shows 0 duplicates and the negative control shows >0.

## Phase 2 — fleet effects (US: AC7, AC1)
- [ ] T020 RED `T/fleet/VehicleStartEffectsTest` state table (state × active × relocating × hub), idempotency, outcomes (`RELEASED`/`NOT_RESERVED`/`NOT_APPLICABLE`, `LEFT`/…), history cause and version. GREEN `M/fleet/domain/Vehicle` methods, `M/fleet/api/{FleetApi,VehicleHubs}`, `M/fleet/application/…`, all four new `LifecycleCause` values (`BOOKING_WINDOW_OPENED`, `BOOKING_RELEASED`, `TRIP_STARTED`, `TRIP_ENDED`).
- [ ] T021 [P] RED `T/fleet/StartEffectsConcurrencyIT`: `leaveHubForTrip` vs `markUnderMaintenance`, vs `deactivate`, vs `startRelocation`. GREEN lock handling.
- [ ] T022 [P] In-memory fake for `VehicleHubs`/`FleetApi` additions for booking unit tests (same interface).
- Checkpoint 2: fleet tests green; in-transit vehicle refused.

## Phase 3 — trip aggregate and start (US: AC1, AC2, AC3, AC4, AC5, AC8)
- [~] T030 RED `T/booking/domain/TripTest` (activation requires confirmed deposit, planned end retained, end facts and overdue flag) added; usability policy and jqwik A-01 remain pending. GREEN `M/booking/domain/{Trip,TripStartPolicy}`.
- [ ] T031 RED `T/booking/application/TripStartServiceIT` Cucumber `features/booking/start-trip.feature` for AC1, AC2a/b, AC4, AC5, AC8a/b with the stub. GREEN `M/booking/application/TripStartService` (Tx1, two-pass vehicle step, Tx2), `M/booking/adapter/persistence/JdbcTripRepository`, `M/booking/adapter/web/TripController` + `OpenApiConfiguration` codes.
- [ ] T032 RED `features/booking/immediate-use.feature` (AC3, header rule). GREEN `ImmediateUseService`.
- [ ] T033 RED `T/booking/StartConcurrencyIT` for the cases C-03, C-05, C-07, C-08, C-09, C-10, C-11, C-14, C-16 of `test-design/concurrency-and-isolation.md`, with latches. GREEN lock order, lease use, swap restarts (full rollback, `reassignBooking`, at most 2).
- [ ] T034 RED `T/booking/TripReadsContractTest` (`STARTING`/`START_FAILED` hidden; shared with WW-24/WW-89). GREEN `M/booking/api/TripReads` (incl. `activeTripOf`, `productTripStatusOfBooking`, `overdueCandidates`), `GET /trips/{id}`; replace `hasActiveTrip` in WW-30's `PersonBookingsAdapter` by `TripReads.activeTripOf(subject).isPresent()` (shared `PersonBookingsPortContractTest`). `TripLifecycle` is implemented by WW-88.
- [ ] T035 RED `T/booking/StartRecoveryIT` for R.01–R.05 of the design and the crash points of plan §7. GREEN as needed.
- [ ] T036 RED per-subject rate limit (429) on both start routes and `START_ATTEMPTS_EXHAUSTED` (Proposed cap); GREEN limiter in `api` (shared with WW-85; the first story to merge builds it), attempt counter.
- [ ] T037 RED/GREEN extend WW-30's `BookingReassignment.reassignBooking` with `releaseReservation(old)`/`reserve(new)` for an open window and the `STARTING` attempt's `trip.vehicle_id`; extend WW-30's `BookingCancellation` shared step (`STARTING` attempt → `START_FAILED` + `requestRelease`; guarded `releaseReservation`).
- [ ] T038 If WW-31 merged first: wire `TripReads.productTripStatusOfBooking` into its step 6 (`tripId` in `BOOKING_IN_PROGRESS`).
- Checkpoint 3: all AC1–AC5, AC8 scenarios green on the stub; invariants query green after every concurrent test.

## Phase 4 — clock job (US: AC6, AC7); the clock is this story's, the reassignment sweep WW-30's
- [ ] T040 RED `features/booking/no-show.feature` (AC6a) and `window-opens.feature` (AC7) with an injected `Clock`. GREEN `M/booking/application/BookingClock`, scheduling wiring, per-booking tenant-bound transactions.
- [ ] T041 RED `T/booking/NoShowRaceIT` C-01, C-02, C-17 of the design (200 iterations, latches). GREEN the grace rule on `trip.start_requested_at` (if the PO accepts it), release through the shared step; two-organization listing test for the clock.
- Checkpoint 4: no iteration shows both a trip and a release; `workwheels.booking.clock.lag` present.

## Phase 5 — quality, UI, evidence
- [ ] T050 `BookingArchitectureTest` (domain framework-free, other modules only through `api`, adapters not used by application).
- [ ] T051 Meters and log redaction test (plan §9).
- [ ] T052 [P] Playwright + axe start flow: confirmed booking, immediate use, pending and refused messages. Frontend files under `app/frontend/` (paths to be fixed by the frontend owner).
- [ ] T053 [P] Opt-in `@Tag("stripe-test-mode")` suite (a person with a test key runs it once; attach the result; confirms S4, S14, S20, S21, S7).
- [ ] T054 Update `docs`: OpenAPI text, ADR 0007 note and baseline wording by their owners (not by this story); `make docs-build` if docs change.
- [ ] T055 Run `make test`, `make integration`, `make frontend-build`, `make verify`.
- [ ] T056 Replace every `@TEST_TBD-new-split-of-WW-94-*` tag by the real Xray key created by QA before the features are copied under `app/`; `.github/scripts/xray-preflight.py` accepts nothing else.
- [ ] T057 AI declaration in the PR (tool and model, what it produced, what was reviewed) per `qa/handoff-contract.md` section 3.
- [ ] T058 Independent AI review of the PR against the approved criteria; record each finding with the human disposition (accepted, rejected, false positive) and its verification.
- [ ] T059 Xray execution import on the integrated revision; PO and QA acceptance recorded (QA Manual Checkpoint 2/3). No mandatory scenario stays `@wip` or `@Disabled` at the final revision.
- Checkpoint 5: PR with requirement trace, evidence honestly labelled (stub vs test mode), no secrets, human approval of the merge.
