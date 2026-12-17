> Status: PO-authorized implementation in progress; independent QA approval remains pending. Decisions are recorded in [decisions.md](decisions.md). `[P]` = can run in parallel (different files). RED = failing test first, GREEN = minimal code. Paths use `…/` = `app/backend/src/main/java/pt/ua/workwheels/`, `T/` = `app/backend/src/test/java/pt/ua/workwheels/`.

## Phase 0: preconditions (blocking)

- [x] T001 Confirmed in the shared V23 `trip_and_ledger` migration: `actual_end`, `end_hub_id`, `full_hub_extension_at`, FK and CHECK constraints are present.
- [ ] T002 Agree `parkAtReturn` signature with Francisco (Q88-7); agree hand-off with Nuno (`contracts/ww118-handoff.md`)
- [ ] T003 QA splits WW-95 (traceability); independent test design in `specs/WW-88-end-use/test-design/`

## Phase 1: fleet `parkAtReturn` (US1, US3)

- [~] T010/T011 Partial: `parkAtReturn` reuses `HubCapacity`, enforces tenant/hub and vehicle preconditions, handles repeat/full outcomes, changes lifecycle/history atomically; three focused tests cover lock-bound blocker reads, full hub no-write, and after-commit maintenance withdrawal. Full shared outcome/state/concurrency contract tests remain pending.
- [x] T012 `VehicleWithdrawn(BLOCKED)` with organization id is registered after commit on maintenance return.
- [x] T013 RED/GREEN integration: `VehicleReturnConcurrencyIT` races two returns for the last place and return versus a capacity decrease against real PostgreSQL and `HubCapacity` (50 iterations per scenario); asserts each allowed serial outcome and occupancy ≤ capacity.

## Phase 2: domain rules, pure (US2, US5) `[P]` with Phase 1

- [x] T020 `ReturnTiming` plus boundary and jqwik properties: 5-minute warning, >15-minute rule, grace, one +15-minute extension and strict overtime boundary.
- [x] T021 `NearestHubs` plus unit/property tests: straight-line metres, deterministic name/id order, same organization, free places, excludes refused hub, max 3.
- [x] T022 `BlockedDecision` and unit tests cover blocking ticket/fault, unknown codes and cosmetic faults.
- [~] T023 Trip aggregate end/extension guard foundation exists in shared `Trip`; completed repeat and return service remain pending.
- [~] T024 jqwik properties exist for timing and alternatives. The confirming booking-domain PIT run generated 209 mutants and killed all 209 (100%; 0 surviving, 0 uncovered); 251 tests ran and measured line coverage was 257/279 (92%).

## Phase 3: end transaction (US1, US2, US3, US4)

- [ ] T030 RED Cucumber `features/booking/end-trip.feature` (tags `@REQ_WW-88 @ACn`, `@concurrency`): AC1–AC5 with a fake `Settlement`
- [~] T031 Partial: end transaction, return route, 422/404/409 mappings and security are implemented; `EndTripServiceTest` covers successful completion/release plus one-time full-hub extension and alternatives. `TripRlsIT` passes; `DepositsContractIT` passes release retries with the same provider key; `EndTripConcurrencyIT` covers concurrent completion, foreign/unknown/full hubs, malformed input, persona denials, maintenance return, after-commit reassignment, lost-event recovery, and trip-read ownership (focused class 12/12 on 2026-12-17). Other refusal matrix cases remain pending.
- [~] T032 Partial: end service no longer locks the vehicle separately; `BooleanSupplier` lets Fleet read maintenance/telemetry under its single vehicle lock. Focused Fleet and service tests cover that boundary. The advisory/organization-lock and full hub-order integration tests remain pending.
- [x] T033 Alternatives are queried after the return transaction commits, only on `HUB_FULL`.
- [x] T034 Full-hub retry grants only one extension; completed repeat at the same hub is idempotent and repeat at another hub returns `TRIP_COMPLETED_AT_OTHER_HUB`, with no second fleet or settlement call. `EndTripConcurrencyIT` proves simultaneous same-trip requests complete idempotently and emit one lifecycle transition.
- [x] T035 `EndTripConcurrencyIT` runs with PostgreSQL RLS and verifies a trip owned by another organization is hidden as `TRIP_NOT_FOUND`, while an owner choosing a hub owned by another organization gets `HUB_NOT_FOUND`; service and HTTP requests leave the vehicle unchanged. `TripRlsIT` additionally asserts the application database role has neither `rolsuper` nor `rolbypassrls`; focused Failsafe passed 1/1 on 2026-12-17.
- [x] T036 RED+GREEN AC4 and the 422/404 order: focused `EndTripConcurrencyIT` asserts unknown hub → 404 `HUB_NOT_FOUND`, malformed/missing/empty hub payload → 422 `VALIDATION_FAILED`, and foreign trip/hub → 404; refusal cases preserve active trip/fleet state. Current focused class passed 13/13.
- [x] T037 `EndTripConcurrencyIT.maintenanceReturnPublishesAfterCommitWithdrawalAndReassignsFutureBooking` verifies a maintenance return reassigns a future booking after commit; the same test then inserts a second booking on the withdrawn vehicle and runs `ReassignmentSweep.runOnce()` to verify missed-event recovery. The focused class passed 11/11. The underlying listener invokes the sweep after Fleet's after-commit event, outside the return transaction.

## Phase 4: billing hand-off (US3, US6)

- [x] T040 `Settlement.onTripEnded` queues the WW-87 release intent in the caller transaction, counts `NOTHING_HELD`, and performs no provider call. `DepositsContractIT.tripEndSettlementQueuesOneDatabaseIntentWithoutCallingStripe` calls settlement twice against a succeeded hold and verifies `QUEUED` then `ALREADY_QUEUED`, one `PENDING` release intent and zero Stripe stub requests; focused `DepositsContractIT` passed 7/7.
- [~] T041 Partial: provider-stub release failure (HTTP 500) leaves the release `PENDING`; the real `Reconciler` retries with the same key and settles it. `DepositsContractIT` also verifies expired pending hold closure without provider intent, lost-create/lost-confirm retries with one hold, provider 429 retaining `PENDING`, one-slot bulkhead retryability, 50-booking/100-fault soak and concurrent reconciler workers producing one cancellation. Full F1–F8 failure schedule and process restart remain technical work; external QA approval is tracked separately.
- [~] T042 Lifecycle and overdue/read ports plus recovered/overdue transitions are implemented; race/idempotency and history contract tests remain pending.
- [x] T043 Completed-trip facts are organization-scoped and queried for the period-overlapping rows; `HistoricalDepartmentUsage` clips seconds to `[from,to)` while counting each trip once where its actual end falls in `[from,to)`. `HistoricalDepartmentUsageTest` covers split duration, exact boundary assignment, and fractional-second ends; `EndTripConcurrencyIT` covers the organization argument and completion facts. The previous contradiction is resolved by PO-24-2 and synchronized in `decisions.md`, `spec.md`, and `contracts/completed-trip-facts.md`.

## Phase 5: trip read and UI (US5)

- [~] T050 `TripView` exposes return/end facts and warnings from injected clock; API timing/content contract tests remain pending.
- [~] T051 `[P]` Frontend warning banner, end action, hub selector, full-hub panel, accessible confirmation, 30-second warning refresh and Playwright + axe flows are implemented. All three trip E2E cases passed in the isolated run; the full stack had 131/141 tests pass, with existing unrelated failures.

## Phase 6: conditional and cross-cutting

- [x] T060 XD-22 implemented: completed early returns set `quota_end=min(quota_end, actual_end)` using the shared `[start_at, quota_end)` quota predicate; `blocked_until` is untouched. `EndTripConcurrencyIT.endRouteReturnsCompletedTripFacts` verifies persisted quota end equals `actual_end` while blocking time remains at the planned end.
- [x] T061 End/completion/full/maintenance and billing anomaly metrics are implemented and covered. The capacity-decision ArchUnit guard passed as part of `BookingArchitectureTest` 5/5. `EndTripServiceTest` passed 3/3 with exact `HUB_FULL` and `COMPLETED` counters; the maintenance return integration test verifies `COMPLETED` and `to_maintenance` counters increment once; `SettlementServiceTest` passed 1/1 for `NOTHING_HELD` anomaly counting.
- [~] T062 Partial: OpenAPI lists trip/end refusal codes and exception mapping covers `VEHICLE_BUSY` 409 and `BOOKING_BUSY` 503 with `Retry-After: 1`. Added and executed `test-design/exploratory-charter.md`: Client Manager/Admin end-route attempts were denied (403); Employee missing/empty/malformed `hubId` bodies returned 422 `VALIDATION_FAILED`, and all refusals left the vehicle `IN_USE`. The focused `EndTripConcurrencyIT` now passes 9/9, including unknown-hub and full-hub HTTP refusals. Human usability/axe exploration remains pending.
- [~] T063 This continuation: `make test` passed 938/938; `make lint` and `make docs-build` passed. Grouped focused Failsafe passed 38/38 (`BookingClockIT` 4, `EndTripConcurrencyIT` 13, `StartConcurrencyIT` 2, `VehicleReturnConcurrencyIT` 2, `DepositsContractIT` 16, `TripRlsIT` 1). The global `make verify` was not repeated because its diagnosed synthetic-inventory assertion and Cucumber JDBC-dialect errors remain; the prior standalone frontend result was 251/252 on the unrelated Areas expectation. The full global verification matrix is still incomplete.
- [ ] T064 AI declaration in the PR (`qa/handoff-contract.md` §3, `qa/ai-log-template.md`): tool, model, what it produced
- [ ] T065 Independent AI review of the PR against the approved criteria; each finding gets a human disposition (finding, severity, file/line, evidence, accepted/rejected/false positive, verification) recorded in the PR
- [ ] T066 QA creates the real Xray Tests of the WW-95 split; replace every `@TEST_TBD-new-split-of-WW-95` and `@TEST_WW-95` tag with the real key before the features move under `app/` (`xray-preflight.py` needs real keys); import the execution result of the integrated revision
- [ ] T067 Product Owner and QA acceptance (separate from merge and from CI)

## Verification checkpoint — 2026-12-16

- `make test`: passed, 927 backend unit tests.
- `make lint`: passed (Spotless, frontend Prettier/TypeScript, Ruff).
- Focused reporting regression: `TenantContextFilterTest`, `DepartmentUsageApiIT` (12), and `DepartmentUsageWithoutBookingIT` (1) passed after the request filter began setting the managed-organization attribute from the Client Manager membership.
- Direct Failsafe reports: `DepositsContractIT` 4/4, `TripRlsIT` 1/1, department-usage ITs 13/13, and `FlywayUpgradeIT` 16/16 passed. Full direct Failsafe reached 1044 tests, then Cucumber hit PostgreSQL connection-slot exhaustion (393 errors) and `SyntheticDataLoaderIT` had one unrelated inventory assertion failure; the isolated Cucumber rerun also exposed existing undefined steps, Mockito misuse, and unavailable Authentik.
- `make frontend-build`: 251/252 tests passed; the existing unrelated `Areas.test.ts` expectation still omits “Relocate a vehicle” under Maintenance, so the build stage did not run.
- Isolated `make e2e BASE_PROJECT=ww87-88-final PORT_OFFSET=300`: 131/141 passed. All three `tests/trips.spec.ts` scenarios passed. Ten failures were in pre-existing accessibility/account/allocation/department/quota/maintenance specs. The initial offset 40 collided with the separate `ww29aud` stack on port 11923; no other stack was changed.
- `make verify` final result is recorded in the latest handoff and AI log. No Stripe test credential/run, Xray execution, independent QA approval/review, or acceptance is claimed.

## Advanced return-capacity concurrency — 2026-12-16

- `VehicleReturnConcurrencyIT` passed 2 tests / 100 races: simultaneous returns admit exactly one vehicle to the last place; racing a return against a capacity decrease produces only the valid serialized outcomes and never leaves occupancy above physical capacity.
- Command: `./mvnw -q -Dtest=none -DfailIfNoTests=false -Dit.test=VehicleReturnConcurrencyIT failsafe:integration-test failsafe:verify` from `app/backend`.
- Return idempotency/refusal contracts, provider failure/restart, and remaining independent QA/Xray gates are still outstanding.
- `EndTripServiceTest.completedReturnIsIdempotentAtTheSameHubAndRefusesAnotherHub` passed; `fullHubCommitsOneExtensionAndReturnsAlternativesOnEveryRetry` verifies a repeated `HUB_FULL` response does not grant another extension. Concurrent request coverage remains open.
- `DepositsContractIT.failedReleaseIsRetriedWithTheSameKeyUntilTheLedgerIsSettled` now exercises the real `Reconciler` for failed and successful retry attempts; the integration class passed all four tests.
- `EndTripConcurrencyIT.simultaneousEndRequestsCompleteAndReturnTheTripExactlyOnce` passed on Testcontainers PostgreSQL: two synchronized end calls returned the completed trip, produced exactly one `TRIP_ENDED` lifecycle row, and left the vehicle available at a hub with capacity 1.

## Continuation checkpoint — 2026-12-17

- Resumed from `cd41d6c` with 16 local commits ahead of origin. `DepositsContractIT` passed 11/11; its additional recovery case proves that an expired pending hold without a provider reference closes without an outbound Stripe request.
- The focused billing and booking suites were run only; the already known global integration failures were not rerun. No WW-88 production changes were needed for this continuation.
- Stripe test-mode execution, QA oracle approval, Xray split/import, independent human review and PO/QA acceptance remain external and do not prevent review preparation.
- `EndTripConcurrencyIT` now passes 3/3: the concurrent end oracle plus the two cross-organization service/RLS boundaries in T035. The isolation assertions verify no fleet state change on refusal; HTTP route-level tenant contracts remain pending.
- Route-level follow-up: `EndTripConcurrencyIT` now passes 5/5, including HTTP 404 responses `TRIP_NOT_FOUND`/`HUB_NOT_FOUND` for the two cross-organization cases. The HTTP contract exposed an RLS bug: the initial end-trip reads ran outside a transaction and were hidden from even the owner. `EndTripService` now performs trip/hub validation reads in read-only tenant transactions before the write transaction. Explicit non-BYPASSRLS role verification remains open.
- Completed-return route follow-up: `EndTripConcurrencyIT` passes 6/6. The success route returns persisted `COMPLETED` trip facts (`actualEnd` and `endHubId`) and leaves the vehicle `AVAILABLE`; completed-read time-window/reporting boundary cases remain pending.
- Final validation: `make verify` lint and 930 unit tests passed; Failsafe completed 1055 tests with one pre-existing synthetic inventory assertion and 393 Cucumber Spring context errors because Hibernate could not obtain JDBC metadata to choose its dialect. Focused WW-88 concurrency/end-route tests passed. The failure stopped the remaining verify stages.

## Dependencies

Phase 0 → everything. Phase 1 and 2 in parallel. Phase 3 needs 1 and 2. Phase 4 needs 3 and WW-87's ledger. Phase 5 needs 2 and 3. Phase 6 last.

## Final focused continuation — 2026-12-17

- Resumed from the local checkpoint with branch `WW-87-88-implementation` 20 commits ahead of origin. The original 16 local commits and four subsequent continuation commits remain intact; no remote update was made during the resume.
- Grouped unit suites passed: `TripStartServiceTest` 2/2, `StripeClientTest` 8/8, `SettlementServiceTest` 1/1 and `EndTripServiceTest` 3/3. Grouped PostgreSQL integration suites passed: `StartConcurrencyIT` 1/1, `BookingClockIT` 4/4, `DepositsContractIT` 11/11, `EndTripConcurrencyIT` 12/12 and `VehicleReturnConcurrencyIT` 2/2 (30 integration tests total).
- The run covered same-booking concurrent start, 200 start/no-show deadline races, provider create/release recovery and return-capacity races. `make verify` was intentionally not repeated: its 2026-12-17 result remains one existing `SyntheticDataLoaderIT` inventory assertion and 393 Cucumber JDBC-dialect context errors.
- Stripe test-mode execution, QA approval of independent critical test oracles, Xray creation/import, human review and PO/QA acceptance remain external gates. T043 and T060 are closed by the current PO decisions and implementation. No merge or PR was created at this checkpoint.

## Focused technical continuation — 2026-12-17

- The grouped Failsafe run passed 36/36 across `DepositsContractIT` (13), `StartConcurrencyIT` (2), `StartEffectsConcurrencyIT` (3), `BookingClockIT` (4), `EndTripConcurrencyIT` (12) and `VehicleReturnConcurrencyIT` (2). The grouped unit suite passed 14/14.
- New billing cases verify provider HTTP 429 keeps the hold `PENDING`, records exactly one per-call rate-limit metric and no release, and a configured one-slot bulkhead leaves the contending hold retryable. Start recovery verifies the same provider create/confirm idempotency keys and one hold after a lost create response.
- Historical checkpoint note: at that point recovery fault/restart coverage remained technical, while Q88-1/Q88-3/Q88-4/Q88-11, XD-19/XD-22 and reporting semantics were still listed as open. Published PO decisions have since resolved Q88-1/Q88-3/Q88-11, XD-19/XD-22 and T043; see `decisions.md`. Q88-4 and owner interface/table confirmations remain hand-off items.
- `make verify` was not repeated because the latest recorded global failures are unrelated; no Stripe test-mode execution, Xray import or external QA/human acceptance is claimed.
- A further recovery case verifies a lost HTTP confirm response: retry retrieves the recorded intent, repeats confirm with the same key and settles the sole hold. `DepositsContractIT` passed 14/14 and the grouped Failsafe suite passed 37/37.
- The 50-booking payment soak and two-worker cancellation race passed. `DepositsContractIT` now passes 16/16 and the final grouped Failsafe suite passes 39/39; SLO7 remains partial because full fault variety, restart and negative controls are not covered.
