> Status: **PO implementation authorization recorded; local implementation in progress.** Evidence from the implementation checkpoint is in `handoff.md`; scenario-level Cucumber/Xray execution, independent QA/oracle approval and acceptance are not claimed. Keys: QA split the umbrella WW-94 on 2026-12-18 into WW-249 (AC1), WW-250 (AC2), WW-251 (AC3), WW-252 (AC4), WW-253 (AC5), WW-254 (AC6), WW-255 (AC7), WW-256 (AC8a), WW-257 (AC8b), WW-258 (AC8c) and WW-259 (-X); the placeholders in section 2 map to these keys in that order. WW-94 stays as the historical umbrella (as WW-92 for WW-85).

# Traceability — WW-87

## 1. The umbrella problem

WW-94 "AT-US18 — Start a use: battery, ownership, idempotent deposit hold" is the **only** Test linked to WW-87 (labels `split-per-ac`, `coverage-proposal`, `domain-booking`). Its approved coverage after WW-107 has **6 items for 8 acceptance criteria**:

| WW-94 item (verbatim topic) | Covers |
|---|---|
| 1 accepted hold before activation | AC1 |
| 2 battery below minimum, unknown or stale; equivalent vehicle tried, otherwise refused | AC2 |
| 3 refused hold: `PAYMENT_REFUSED`, no trip; booking (immediate use too) remains until the no-show limit for retry (D-03; supersedes Q-06) | AC8a |
| 4 timeout: no trip, entry `PENDING`, retry with the same key | AC8b |
| 5 pending hold reconciliation when the booking ends without a trip | AC8c |
| 6 idempotency: duplicate starts or retries create one trip and one hold | AC4 |

**Not covered by WW-94:** AC3 (immediate use), AC5 (another person's booking), AC6 (no-show release and the start/release race), AC7 (Reserved when the window opens). **AC8 needs three Tests.** Item 2 bundles a swap and a refusal. Item 5 words a mechanism ("query Stripe with the same idempotency key") that cannot work (keys are not lookup ids); the oracle checks the outcome. Umbrella treatment (keep WW-94 as AC1, legacy umbrella, or remove from WW-87) is QA's decision for all stories (Q-17). Overlaps with other stories: WW-29/WW-30 own the alternatives oracle; AC3 immediate use overlaps WW-30's start-now booking; each Test is owned by the story named here.

## 2. Proposed split (11 Tests, as in the test design)

| Placeholder | Title (proposed) | AC | From | Scenarios (feature ids) | Level |
|---|---|---|---|---|---|
| `TBD-new (split of WW-94)` -AC1 (or WW-94 repurposed) | Accepted hold before activation; trip active only afterwards | AC1 | item 1 | A1.01–A1.13, T.01 | API, integration |
| `TBD-new (split of WW-94)` -AC2 | Battery, stale or unknown, swap, no alternative: no deposit held | AC2 | item 2 | A2.01–A2.13 | API outline (PICT), unit |
| `TBD-new (split of WW-94)` -AC3 | Immediate use creates booking and trip together | AC3 | none | A3.01–A3.12 | API |
| `TBD-new (split of WW-94)` -AC4 | Double tap and retries create one trip and one deposit hold | AC4 | item 6 | A4.01–A4.09, T.03 | API, integration (2, 20, 100 parallel) |
| `TBD-new (split of WW-94)` -AC5 | Another employee's booking cannot be started | AC5 | none | A5.01–A5.05 | API (security) |
| `TBD-new (split of WW-94)` -AC6 | No-show release; start versus release at the deadline | AC6 | none | A6.01–A6.11 | API with injected clock; integration (200 repetitions) |
| `TBD-new (split of WW-94)` -AC7 | Vehicle becomes Reserved when the window opens, and again after maintenance | AC7 | none | A7.01–A7.10 | API, job |
| `TBD-new (split of WW-94)` -AC8a | Refused deposit: `PAYMENT_REFUSED`, no trip, booking kept | AC8 | item 3 | A2.14, A8a.01–A8a.07, T.02 | API, stub |
| `TBD-new (split of WW-94)` -AC8b | Timeout: `PAYMENT_PENDING`, no trip, retry makes one hold | AC8 | item 4 | A8b.01–A8b.07, A8b.09, T.05 | stub, integration |
| `TBD-new (split of WW-94)` -AC8c | Booking ends with a pending or accepted hold: released once or closed | AC8 | item 5 | A8c.01–A8c.08, T.04 | integration, stub |
| `TBD-new (split of WW-94)` -X | Races, restart, SLO7, tenant isolation, test mode, E2E (QA may split further) | AC1–AC8, SLO7 | none | X.01–X.10, R.01–R.05, L.01–L.04, I.01–I.05, T.06, T.07, E.01, E.02 | integration, protocol, opt-in test mode, E2E |

Result: WW-94 (6 items) becomes 10 AC-keyed atomic Tests plus `-X`. The 132 scenarios of the feature file are all assigned above (count per Test: 14, 13, 12, 11, 5, 12, 10, 9, 9, 9, 28).

## 3. Requirement → AC → scenarios → Test

| Requirement | AC | Scenarios | Test |
|---|---|---|---|
| FR-U3, BR12, D-16, ADR 0020, BR14, BR15, BR19 | AC1 | A1.01–A1.13 | -AC1 |
| BR4, BR5, BR20, D-02, P-3, D-17 | AC2 | A2.01–A2.13 | -AC2 |
| BR8, FR-U3, BR3 `MAX_DURATION`, BR1 `OVERLAP` | AC3 | A3.01–A3.12 | -AC3 |
| BR14, D-08, SLO7 | AC4 | A4.01–A4.09; C-03, C-04 (design) | -AC4, -X |
| BR19, ADR 0016 | AC5 | A5.01–A5.05 | -AC5 |
| BR21, Spec §3.2.2, Table 3.8 | AC6 | A6.01–A6.11; C-01, C-02 | -AC6, -X |
| ADR 0013, FR-O3, Appendix B decision 8 | AC7 | A7.01–A7.10 | -AC7 |
| D-03, ADR 0020 | AC8a, AC8b | A2.14, A8a.*, A8b.* | -AC8a, -AC8b |
| P-4 | AC8c | A8c.01–A8c.08 | -AC8c |
| FR-87-05, -08, -12, -13, -14, -16, -17 (engineering) | — | X.*, R.*, L.*, I.*; contract and integration tests; no Xray Test of its own beyond `-X` | -X |
| SLO7 (Table 4.2), P-5 | AC4, AC8 | L.01–L.04 | -X |

## 4. Tags
`@REQ_WW-87` on every scenario; `@AC<n>`; `@RULE_BR12` etc.; `@concurrency`; `@TEST_TBD-new-split-of-WW-94-<n>` until QA creates the Xray Test, then the real key (the placeholders are test-design only; `xray-preflight.py` needs real keys before the features move under `app/`; task T056); `@pending_po` only on scenarios whose decision remains open after the PO answers in `decisions.md`.

## 5. Oracle corrections owed by QA or PO
- A3.08 expects 422 `IDEMPOTENCY_KEY_REUSED`; the contract now says 409; A5.04 expects 403 `ACCOUNT_DEACTIVATED` for a deactivated account; the contract says 403 `ACCESS_DENIED` (409 only in the race): listed in `test-design/README.md`, "oracle needs re-approval". WW-111/112/114 (WW-30's Tests) are the same kind of correction (BR1 `OVERLAP`), owned by QA, not by this story.

## 6. Evidence rule
Stub-based green runs are logged as such. Acceptance evidence for the payment behaviour needs one recorded Stripe test-mode run (research S4, S14, S20, S21). No result is claimed in this folder.

## 7. Implementation evidence checkpoint — 2026-12-16

- Code in this worktree covers the hold/release application protocol, Stripe test-mode client, trip start/read routes and repository, start-window clock, fleet start effects, and the WW-30 active-trip adapter. Evidence includes `StripeClientTest` (5 WireMock cases), `TripStartServiceTest` (accepted hold, activation and hard-safety recheck), `TripControllerTest` (required/malformed idempotency key), `ReleaseSettlementTest` (4 provider-state mappings), `TripStartPolicyTest` and jqwik policy properties.
- Focused run `mvn -q -f app/backend/pom.xml -Dtest=VehicleTest,TripTest,LedgerEntryTest,ReleaseSettlementTest,StripeClientTest,TripControllerTest,ReturnTimingTest,ReturnTimingPropertiesTest,NearestHubsTest,NearestHubsPropertiesTest,BlockedDecisionTest,TripStartPolicyTest,TripStartPolicyPropertiesTest,TripStartBatteryPolicyTest test` passed before the additional start-service test was added; a subsequent focused run including `TripStartServiceTest` and `EndTripServiceTest` passed (reports in `app/backend/target/surefire-reports`). `ArchitectureTest` passed (14 tests). The Spring `ApplicationContextIT` passed and applied migrations V1–V24.
- These are unit, WireMock and context/migration results only. The contract test-design scenarios, billing recovery/SLO7/concurrency/RLS suites, Stripe live test-mode run and Xray remain unexecuted; no acceptance is inferred from these checks.

## Final implementation evidence checkpoint — 2026-12-16

- Start/trip implementation and focused scenario coverage: [WW-87 tasks](tasks.md) and [handoff](handoff.md). Unit suite passed 927 tests; billing contract 4/4; trip row-level tenant isolation 1/1; Flyway upgrade scenarios 16/16; all three trip Playwright flows passed.
- `make lint` passed. `make frontend-build` ran 252 tests: 251 passed and the unrelated `Areas.test.ts` relocation-form assertion failed. Isolated Playwright ran 141: 131 passed, including trip start, immediate-use idempotency, return and alternative selection; ten existing non-trip tests failed.
- `make integration` stopped at the known unrelated Prometheus unit-test flake before Failsafe. Direct Failsafe reached 1044 tests, then Cucumber exhausted PostgreSQL connections and the synthetic data loader had one inventory assertion failure. Clean isolated Cucumber rerun exposed pre-existing undefined steps, Mockito matcher misuse and Authentik not running. These are reported as validation gaps, not WW-87 green evidence.
- The full advanced start/no-show/provider/restart race matrix, Stripe test-mode run, Xray execution, independent test-oracle approval, review and acceptance remain pending. No result or approval is inferred.

## T041 focused no-show evidence — 2026-12-17

`BookingClockIT` passed 3/3 against PostgreSQL with an injected fixed clock. An expired `STARTING` trip was failed as `BOOKING_RELEASED`; its booking became `RELEASED`, its reserved vehicle became `AVAILABLE`, exactly one deposit release was queued, and hub occupancy returned to zero. A second organization with an expired confirmed booking was also processed by the same clock sweep, leaving booking `RELEASED` and vehicle `AVAILABLE`. A third case verifies Q-04's 45-second grace for a start requested before the deadline and release once the grace has expired. C-01/C-02's 200-iteration start/no-show latch race remains pending, so T041 is partial.

## T011 ledger event-sequence property — 2026-12-17

`LedgerEntryPropertiesTest.eventSequencesNeverLoseTheFrozenIdentityOrSucceedWithoutAProviderIntent` passed 250 randomized event sequences. After each accepted or rejected event, the ledger id, trip, kind, idempotency key and frozen amount remained unchanged; every `SUCCEEDED` state had a provider reference. One-row behavior is independently verified by the real-PostgreSQL repeated/concurrent hold-preparation contracts in `DepositsContractIT` (7/7) and the V23 `(trip_id, kind)` unique constraint.

## T014 confirm/retrieve amount verification — 2026-12-17

`StripeClient` now requires a positive amount in provider PaymentIntent responses, and `DepositsService` compares it with the frozen ledger amount after create, retrieve, confirm and cancel. `StripeClientTest` passed 8/8, including missing/mismatching provider amount. `DepositsContractIT` passed 10/10; mismatching confirm stays pending, and mismatching retrieve prevents confirmation. The remaining T014 provider-state/fault/redaction matrix remains open.

## T012 ledger contract matrix — 2026-12-17

The latest focused `DepositsContractIT` passed 10/10. Across its contracts it verifies repeat preparation, lease `BUSY`, idempotent release, `NOTHING_HELD` for absent/FAILED/CLOSED holds, release from PENDING/SUCCEEDED, database-only `Settlement.onTripEnded`, one row per trip/kind and concurrent preparation with one hold/lease. T012 is complete; broader provider and restart faults stay in T013–T016.

## T034 trip-read ownership evidence — 2026-12-17

`EndTripConcurrencyIT.tripReadsHideAttemptsAndOtherEmployeesActiveTrips` passed 1/1 against Testcontainers PostgreSQL and MockMvc. A different employee in the same organization receives 204 from `GET /api/v1/trips/active`; after the attempt is changed to a valid `START_FAILED:BOOKING_RELEASED` row, the owner receives 404 `TRIP_NOT_FOUND` for `GET /api/v1/trips/{tripId}` and 204 from the active-trip endpoint. History pagination and WW-30 cross-story status contracts remain open.
- Final `make verify` passed lint and the 927-test unit suite but Failsafe ended when Cucumber's Spring context exhausted PostgreSQL connections (393 scenario errors). Simulator (6 tests), scripts (setup and 10 Python tests), monitoring rules/overlay and strict docs build passed independently.

## T016 reconciliation retry evidence — 2026-12-16

`DepositsContractIT.failedReleaseIsRetriedWithTheSameKeyUntilTheLedgerIsSettled` injects provider HTTP 500 for a pending release and invokes the real system-scope `Reconciler`; it verifies the later successful attempt uses the same provider idempotency key and settles the ledger. The focused billing contract class passed 4/4. Process restart, `SKIP LOCKED`, and multi-organization worker isolation remain open.

## T032 sequential start retry evidence — 2026-12-16

`TripStartServiceTest.activatesOnlyAfterConfirmedHoldAndRechecksHardSafety` now calls the service twice after the first activation. The retry returns the existing product trip (`created=false`) and does not prepare/execute a second deposit hold. Focused `TripStartServiceTest` passed; HTTP, simultaneous request, and provider-held response tests remain pending.

## T013/T014 lost create response evidence — 2026-12-16

`DepositsContractIT.lostCreateResponseRetriesWithTheSameKeyAndKeepsOneHoldRow` injects provider HTTP 500 on the first create, retries successfully, and asserts one `DEPOSIT_HOLD` ledger row plus two create calls carrying the same trip-scoped idempotency key. The focused billing contract integration class passed 5/5. Replay/mismatch/forgotten-key simulation, full fault matrix, and negative control remain pending.

## T012 terminal hold release follow-up — 2026-12-16

`DepositsContractIT.releaseDoesNotChangeFailedOrClosedHold` updates a real PostgreSQL hold to each terminal state and asserts `requestRelease` returns `NOTHING_HELD`, leaves the hold terminal and creates no release intent. Focused Failsafe report: `DepositsContractIT`, 5 tests, 0 failures/errors. This complements existing PENDING, SUCCEEDED and absent-hold cases; ledger concurrency and the full event transition matrix remain open.

## T014 PaymentIntent status validation — 2026-12-16

`StripeClientTest.rejectsUnknownProviderIntentStatus` failed first because `StripeClient` accepted an arbitrary non-empty status. The adapter now accepts only the known PaymentIntent states (`requires_payment_method`, `requires_confirmation`, `requires_action`, `processing`, `requires_capture`, `canceled`, `succeeded`). Focused `StripeClientTest` passed 6/6. Amount validation and the rest of the Stripe fault/redaction matrix remain open.

## T011/T012 concurrent hold preparation — 2026-12-17

`DepositsContractIT.simultaneousHoldPreparationCreatesOneLedgerRowAndOneLease` synchronized two callers at a barrier and ran them against real Testcontainers PostgreSQL. The class passed 7/7; the new oracle observed one hold ledger row, exactly one lease claim, and only `NEW`/`BUSY` preparation outcomes. This does not cover provider-call races, stale lease takeover or the full event transition matrix.

## T014 create amount consistency — 2026-12-17

`StripeClientTest.rejectsCreateResponseWhoseAmountDoesNotMatchTheFrozenLedgerAmount` failed first because `StripeClient.create` accepted a mismatching provider response. The client now rejects create responses whose `amount` is absent or differs from the frozen request amount. `StripeClientTest` passed 7/7 and `DepositsContractIT` passed 7/7 after updating synthetic provider responses. Confirm/retrieve amount comparisons and the broader failure/redaction matrix remain open.

## T055 final global validation — 2026-12-17

`make verify` passed lint and 930 backend unit tests. Failsafe completed 1055 tests and reported one existing `SyntheticDataLoaderIT` assertion (`expected 0L but was 1L`) plus 393 `AcceptanceIT` context errors; Hibernate failed to determine its PostgreSQL dialect because JDBC metadata was unavailable during Spring context startup. No WW-87 focused billing failures appeared: `DepositsContractIT` passed 7/7 and `StripeClientTest` passed 7/7. The integration failure stopped frontend and later verify targets. Prior separate `make frontend-build` was 251/252 on the unrelated Areas relocation expectation.

## T034 trip-read ownership evidence — 2026-12-17

`EndTripConcurrencyIT.tripReadsHideAttemptsAndOtherEmployeesActiveTrips` passed 1/1 against Testcontainers PostgreSQL and MockMvc. A different employee in the same organization receives 204 from `GET /api/v1/trips/active`; after the attempt is changed to a valid `START_FAILED:BOOKING_RELEASED` row, the owner receives 404 `TRIP_NOT_FOUND` for `GET /api/v1/trips/{tripId}` and 204 from the active-trip endpoint. History pagination and WW-30 cross-story status contracts remain open.

## 7. Executable evidence (2026-12-17)

Every criterion has at least one scenario in `features/booking/trip-start.feature`, run by `AcceptanceIT` against PostgreSQL and the provider stub. This is not an Xray result.

| AC | Other tests |
|---|---|
| AC1 | `TripStartIT`, browser journey in `app/e2e/tests/trips.spec.ts` |
| AC2 | `TripStartIT.theTripNamesTheReplacementVehicleAndReturnsIt`, `withoutAnEquivalentVehicleNothingIsRecordedOrCharged` |
| AC3 | `TripStartIT.immediateUseBooksAndStartsInOneRequest`, browser journey |
| AC4, SLO7 | `PaymentDuplicationIT`, `StartConcurrencyIT`, `Trips.test.ts` |
| AC5 | The scenario only for the start; trip reads of other employees in `EndTripConcurrencyIT`, tenant rows in `TripRlsIT` |
| AC6 | `TripDeadlineRaceIT`, `BookingClockIT` |
| AC7 | `TripDeadlineRaceIT.theOpeningWindow…` |
| AC8 | `TripStartIT`, `DepositsContractIT`, `PaymentDuplicationIT` |
