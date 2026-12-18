> Status: **PO implementation authorization recorded; independent QA/oracle approval remains pending.** The V23 shared schema and partial trip aggregate foundation exist; no WW-88 acceptance scenario has been implemented or executed. QA split the umbrella WW-95 on 2026-12-18 into one Test per criterion: WW-260 (AC1), WW-261 (AC2), WW-262 (AC3), WW-263 (AC4, including isolation), WW-264 (AC5) and WW-265 (AC6). WW-95 item 3 (BR23 rationale) has no Test of its own. WW-95 stays as the historical umbrella. No Xray execution or acceptance is claimed.

# Traceability: WW-88

## Umbrella Test and its split

Existing Test: **WW-95** "AT-US19 — End a use: hub capacity, overtime charge, no duplicate ledger entry" (To Do, labels `split-per-ac`, `domain-billing`, not executed). Its title still says "overtime charge"; the body moves overtime to WW-122 (WW-118). It must be split per acceptance criterion before implementation. Its five approved-coverage items map as:

| WW-95 item | Maps to | Note |
| --- | --- | --- |
| 1 Return to a full hub, extension once, also after the grace | AC2 | covered |
| 2 Vehicle location (no current hub in use; return assigns it; capacity counts by current hub) | AC1 (placement) via D-05 | covered |
| 3 "No hub with space is prevented by BR23" | none | a **rationale (D-07 discarded), not a testable scenario**. Proposal: do not make it a Test. Replace by a data invariant check inside the AC3 and AC2 tests (after any sequence of returns an organization never has all hubs full while a vehicle is in use), plus WW-105's BR23 tests. QA decides |
| 4 Concurrent return to the last place | AC3 | covered |
| 5 Deposit release once; repeated requests do not duplicate (D-03, D-08) | AC1 (release), AC5 | covered; split into two Tests |

**Not covered by WW-95 today:** AC4 (unknown or other-organization hub), AC6 (5-minute and end warnings), the maintenance branch of AC1 (blocking issue). This spec proposes new Tests for them.

## Requirement → AC → scenarios → Xray → level

Source of truth for designed scenarios: [test-design/oracle-matrix.md](test-design/oracle-matrix.md) (78 scenarios in [features/WW-88-end-use.feature](test-design/features/WW-88-end-use.feature), 59 outline example rows). Focused HTTP, PostgreSQL, unit/property and browser evidence is recorded in `tasks.md` and `handoff.md`; the feature-file scenarios have not been imported or executed as Xray tests. `TBD-new (split of WW-95)` = a Test QA must create; no key is invented.

| Requirement | AC | Scenarios (oracle-matrix rows) | Count | Xray Test | Level |
| --- | --- | --- | ---: | --- | --- |
| FR-001, FR-004, FR-005, BR10, BR12, BR18, D-04, D-05, XD-03, FR-013, FR-014 | AC1 | valid return; no hub in use, end hub on return; BR18 condition outline; blocking ticket opened during trip; maintenance reassigns future booking; already in maintenance stays; active flag untouched; effective capacity outline; capacity changed since booking; settlement facts once and hook failure rollback; late return; completed trips to reports | 16 | WW-95 item 5 (release), item 2 (location); TBD-new (split of WW-95): AC1 maintenance/BR18; TBD-new (split of WW-95): AC1 effective capacity and hand-off | A, I, U, P, C |
| FR-016, Q88-5, XD-19 | AC1 | early-return quota (XD-22); blocking telemetry code (Q88-5); exclude recovered trips (XD-19) | (3 of the 16; PO decisions incorporated, QA oracle approval remains pending) | TBD-new (as above) | I, A |
| FR-007, FR-008, BR24, D-06, P-2b | AC2 | full hub refuses and extends; extension once; after grace elapsed; other trips unaffected; alternatives nearest first; deterministic tie order; all other hubs full; retry succeeds; alternative filled before retry; capacity lowered to occupancy; no exceptional capacity (XD-05); overdue trip meets full hub | 14 | WW-95 item 1; (item 3 is a rationale, covered only as the "all other hubs full" guard) | A, U, P |
| FR-003, FR-009, BR11 | AC3 | two races for the last place; N races with k places; return vs capacity decrease and increase; return vs relocation; relocation of an in-use vehicle refused; different hubs independent; stub admits / refuses; architecture rule | 11 | WW-95 item 4 (the other AC3 scenarios have no Test yet; QA decides) | I, C, A |
| FR-002, FR-001, FR-015, BR10, ADR 0016, XD-14, XD-16 | AC4 | unknown / other-organization hub, non-leak; not my trip, other organization, `STARTING`; roles; cross-organization parallel and RLS | 9 | TBD-new (split of WW-95): AC4 | A, I |
| FR-010, FR-011, BR14, D-08, UC4, SLO7 | AC5 | end twice; concurrent duplicates; provider failure outline; down, slow, restart, crash; other hub, overdue, no hold (Q88-2, Q88-3, Q88-6); return vs overdue job | 17 | WW-95 item 5 (idempotency); TBD-new (split of WW-95): AC5 provider failure and restart | A, I |
| FR-012, BR13, ADR 0012 | AC6 | 5-minute boundaries; 15, 16, 30-minute bookings; "return by HH:MM" (Q88-1); overtime flag boundary; 15-minute reminders (Q88-9); restart, completed, other users; e2e with axe | 11 | TBD-new (split of WW-95): AC6 | U, A, E |

Independent oracle approval and QA's WW-95 split remain pending. PO decisions for XD-22, XD-19, XD-05, Q88-1, Q88-3, Q88-5, Q88-11, PR #80 Q2/Q3 and T043 are recorded in `decisions.md`; do not treat old checkpoint labels as current. AC4's additional 404 cases and the extended return-by response are contract coverage pending independent oracle approval.

**Umbrella to split:** WW-95. Items 1, 2, 4, 5 map as above; item 3 is not a Test. New Tests to create (all `TBD-new (split of WW-95)`): AC1 maintenance/BR18; AC1 effective capacity and hand-off; AC4; AC5 provider failure and restart; AC6. The title "overtime charge" belongs to WW-122.

**Oracles that need approval** (listed in `test-design/README.md`): error codes for AC2/AC4/AC5, the `returnBy` formula and the "nearest = straight-line distance, at most 3" rule, warning offsets, the 5 s reassignment and 2 s provider bounds, round counts. The XD-22 scenario verifies that only `quota_end` shrinks and `blocked_until` is preserved; independent QA approval remains pending.

Overtime amounts, the overdue transition and the recovery ticket are covered by **WW-122** (WW-118), not duplicated here.

## Non-AC rules traced

| Rule | Where |
| --- | --- |
| No second capacity rule (R1) | ArchUnit + contract test, `test-strategy.md` |
| Lock order (booking → trip → vehicle → hub → ledger_entry; differs from the XD-17 text) | integration lock-order helper |
| Tenant isolation on new columns (XD-16) | two-organization test |
| Restart and provider failure | integration |

## Origin check

Every FR in `spec.md` has an origin row there. Jira keys used exist in the Jira read of 2026-12-13: WW-24, WW-29..31, WW-33, WW-35, WW-82, WW-84, WW-87, WW-88, WW-89, WW-90, WW-91, WW-95, WW-105, WW-107, WW-116, WW-118, WW-122.

## Implementation evidence checkpoint — 2026-12-16

- Code in this worktree covers atomic fleet return/capacity admission, return timing and alternatives, blocking decisions, end-trip completion/release, lifecycle/completed-trip read ports, REST mappings and the employee trip page. `EndTripServiceTest` verifies the successful path and booking→trip→vehicle/read order. `ReturnTimingTest`/jqwik properties, `NearestHubsTest`/jqwik properties, `BlockedDecisionTest`, and `ReleaseSettlementTest` cover selected pure rules and ledger settlement classification.
- The focused backend run including `EndTripServiceTest` passed (1 test); focused domain/service run evidence and migration/context result are in [WW-87's handoff](../WW-87-start-use/handoff.md). `ApplicationContextIT` passed with migrations V1–V24. These results do not cover the designed Cucumber, multi-tenant, concurrency, restart/provider, PIT or Playwright/axe scenarios.
- PO decision provenance remains in `decisions.md`; XD-22 is implemented. QA oracle approval, Xray split/keys/import and acceptance remain pending and are not represented as green evidence.

## Final implementation evidence checkpoint — 2026-12-16

- Return/capacity/alternative/service/API/UI implementation evidence is tracked in [WW-88 tasks](tasks.md) and [handoff](handoff.md). `EndTripServiceTest`, atomic fleet return tests 3/3, billing release contract 4/4, trip RLS 1/1, department-usage reporting ITs 13/13, and Flyway upgrade 16/16 passed. PIT killed 209/209 mutants (100%, 0 survived/uncovered; 92% line coverage).
- `make test` passed 927 tests and `make lint` passed. All three trip E2E cases passed within the isolated 141-test run (overall 131/141); ten existing non-trip failures remain. `make frontend-build` had 251/252 tests, stopped on the unrelated `Areas.test.ts` expectation.
- Direct full Failsafe reached 1044 cases but ended with accumulated PostgreSQL connection exhaustion in Cucumber plus one unrelated synthetic inventory assertion. A clean Cucumber rerun surfaced existing undefined steps, matcher misuse and missing Authentik. `make integration` also encountered the separately documented Prometheus failure before Failsafe.
- Return-vs-capacity concurrent race, full provider failure/restart/retry matrix, exploratory execution, Xray/QA artifacts, independent review and acceptance remain pending. No result or approval is inferred.
- Final `make verify` passed lint and 927 unit tests but Failsafe ended when the Cucumber Spring context exhausted PostgreSQL connections (393 scenario errors). Simulator (6), scripts (setup and 10 Python tests), monitoring rules/overlay and strict docs build passed independently.

## T013 advanced concurrency evidence — 2026-12-16

| Oracle | Evidence | Result |
| --- | --- | --- |
| Two returns contesting the last place | `VehicleReturnConcurrencyIT.twoReturnsToTheLastPlaceAdmitExactlyOneVehicleAcrossFiftyRaces` | 50 real-PostgreSQL races; exactly one `PARKED`, one `HUB_FULL`; occupancy remains 1. |
| Return races physical-capacity decrease | `VehicleReturnConcurrencyIT.returningToTheLastPlaceRacingACapacityDecreaseNeverOverfillsTheHub` | 50 real-PostgreSQL races; only serially valid return/capacity outcomes; occupancy never exceeds physical capacity. |

The focused Failsafe command and pass result are recorded in [tasks.md](tasks.md). This closes the T013 concurrency oracle only; T031/T034 idempotency/refusal cases and provider restart/failure tests remain open.

## T034 sequential idempotency evidence — 2026-12-16

| Oracle | Evidence | Result |
| --- | --- | --- |
| Repeat completed trip at its original return hub | `EndTripServiceTest.completedReturnIsIdempotentAtTheSameHubAndRefusesAnotherHub` | Returns the existing completed trip; no Fleet, Settlement, maintenance, or telemetry effects. |
| Repeat completed trip at another hub | Same test | Refused with `TRIP_COMPLETED_AT_OTHER_HUB`, without Fleet or Settlement effects. |
| Repeat after `HUB_FULL` | `EndTripServiceTest.fullHubCommitsOneExtensionAndReturnsAlternativesOnEveryRetry` | Existing test verifies extension granted only once. |
| Two simultaneous requests to end one trip | `EndTripConcurrencyIT.simultaneousEndRequestsCompleteAndReturnTheTripExactlyOnce` | Real PostgreSQL barrier race: both observe the completed trip; one lifecycle `TRIP_ENDED` row and one parked vehicle. |

`EndTripServiceTest` and `EndTripConcurrencyIT` passed. Full refusal HTTP and end-route cross-organization contracts remain pending.

## T035 tenant-boundary follow-up — 2026-12-16

| Oracle | Evidence | Result |
| --- | --- | --- |
| Organization B cannot end organization A's trip | `EndTripConcurrencyIT.tripOwnedByAnotherOrganizationIsHiddenFromEndRequests` | PostgreSQL/RLS-backed service call returns `TRIP_NOT_FOUND`; the vehicle remains `IN_USE`. |
| Organization A cannot return to organization B's hub | `EndTripConcurrencyIT.returnHubOwnedByAnotherOrganizationIsHiddenFromTripOwner` | PostgreSQL/RLS-backed service call returns `HUB_NOT_FOUND`; fleet state is unchanged. |

Focused Failsafe `EndTripConcurrencyIT` passed 3/3 including the existing simultaneous-end race. These cover service-level tenant isolation; HTTP route-level cross-organization contracts and the explicit non-BYPASSRLS role assertion remain open.

HTTP follow-up: expanded `EndTripConcurrencyIT` through MockMvc for both organization boundaries. Initial execution failed for the owner/foreign-hub case (`TRIP_NOT_FOUND`); diagnosis showed service preflight reads ran outside a tenant transaction. After moving those reads into read-only tenant transactions, focused Failsafe passed 5/5. HTTP now returns `TRIP_NOT_FOUND` for another organization's trip and `HUB_NOT_FOUND` for a foreign return hub; fleet state remains `IN_USE`. The test role's explicit non-BYPASSRLS property and broader refusal matrix remain unverified.

## T043 completed-return HTTP contract — 2026-12-17

`EndTripConcurrencyIT.endRouteReturnsCompletedTripFacts` exercises successful POST `/api/v1/trips/{tripId}/end` against PostgreSQL and the real fleet adapter. The focused class passed 6/6; the response is `COMPLETED` and carries `actualEnd` and `endHubId`, while fleet state is `AVAILABLE`. Read-window boundaries and reporting adapter contracts remain open.

## T063 final global validation — 2026-12-17

`make verify` passed lint and 930 backend unit tests. Failsafe completed 1055 tests and reported one existing synthetic-inventory assertion plus 393 `AcceptanceIT` Spring-context errors; Hibernate could not determine the PostgreSQL dialect because JDBC metadata was unavailable during context startup. `EndTripConcurrencyIT` passed 6/6 within the run; `VehicleReturnConcurrencyIT` also passed. The integration failure stopped frontend and later verify targets. Prior separate `make frontend-build` was 251/252 on the unrelated Areas relocation expectation.

## T041 release reconciliation evidence — 2026-12-16

`DepositsContractIT.failedReleaseIsRetriedWithTheSameKeyUntilTheLedgerIsSettled` injects provider HTTP 500 for the release call, observes `PENDING`, then invokes the real `Reconciler` and verifies the next attempt succeeds with the same idempotency key and ledger state `SUCCEEDED`. The focused class passed 4/4. The test does not restart the application process and does not cover slow/refused provider timing.

## T040 settlement handoff contract — 2026-12-17

`DepositsContractIT.tripEndSettlementQueuesOneDatabaseIntentWithoutCallingStripe` calls the real `Settlement.onTripEnded` twice within tenant transactions against a succeeded hold. Focused `DepositsContractIT` passed 7/7. The calls return `QUEUED` then `ALREADY_QUEUED`, leave one release row `PENDING`, and produce zero Stripe stub requests. This verifies database-only/idempotent handoff; provider reconciliation is separately covered by T041.

## T043 organization-scope evidence and period semantics — 2026-12-17

`EndTripConcurrencyIT.completedTripFactsStayScopedToTheRequestedOrganizationInSystemScope` passed in the focused class. Under all-organizations RLS scope, `CompletedTrips.between` returns the completed trip only for its owning organization id and returns no facts for another organization. PO-24-2 now defines `[from,to)` periods: the source fetches trips overlapping the interval, usage seconds are clipped to each period, and each trip is counted in the period containing `actual_end`. Boundary behavior is covered in `HistoricalDepartmentUsageTest`; see the updated `completed-trip-facts.md` contract.

## T062 exploratory API session — 2026-12-17

`EndTripConcurrencyIT.returnRouteExplorationRejectsOtherPersonasAndMalformedHubPayloads` passed as part of the focused 8/8 class. The Client Manager and Platform Admin personas received 403; the Employee persona received 422 `VALIDATION_FAILED` for missing, empty and malformed `hubId`; vehicle state stayed `IN_USE` for all refused attempts. The initial 400 expectation was corrected to the specified 422. Charter and limitations are recorded in `test-design/exploratory-charter.md`; screen-reader and human usability exploration remain external QA work.

## T036 refusal mapping follow-up — 2026-12-17

`EndTripConcurrencyIT.returnRouteMapsUnknownAndFullHubsWithoutCompletingTheTrip` adds HTTP assertions for unknown hub (404 `HUB_NOT_FOUND`) and full hub (409 `HUB_FULL` with extension facts); trip and vehicle remain active. Together with the foreign trip/hub and malformed-payload cases above, the focused `EndTripConcurrencyIT` passed 9/9. This closes T036's AC4 and 422/404 ordering cases; broader refusal matrix cases remain T031 partial.

## T061 capacity-decision architecture guard — 2026-12-17

`BookingArchitectureTest.bookingDelegatesReturnCapacityAdmissionThroughFleet` forbids booking code from depending directly on `organization.api.HubCapacity`; end-trip acceptance must travel through Fleet's locked vehicle placement path and the shared capacity decision. `BookingArchitectureTest` passed 5/5. This supplements the existing module boundary rule; meter contract tests remain pending.

## T037 maintenance return behavior — 2026-12-17

`EndTripConcurrencyIT.returnWithBlockingMaintenanceTicketCompletesTripAndParksVehicleInMaintenance` passed within the focused 10/10 class. With a real unresolved blocking ticket row, the end route returns a completed trip and the vehicle is placed at the chosen hub in `MAINTENANCE`, preserving occupancy. This covers the maintenance return state branch; post-commit reassignment of future bookings and the lost-event recovery sweep are still pending.

## T037 after-commit reassignment and sweep recovery — 2026-12-17

`EndTripConcurrencyIT.maintenanceReturnPublishesAfterCommitWithdrawalAndReassignsFutureBooking` passed as part of the 11/11 focused class. A maintenance return emits Fleet's withdrawal event after commit; the booking listener's sweep reassigns the future booking off the withdrawn vehicle. The same test inserts another future booking after the event and explicitly runs `ReassignmentSweep.runOnce()`, which also reassigns it, covering the missed-event recovery path.

`EndTripServiceTest` passed 3/3 with exact `HUB_FULL` and `COMPLETED` counter checks. The blocking-maintenance `EndTripConcurrencyIT` case verifies `COMPLETED` and `to_maintenance` counters each increment once. `SettlementServiceTest.nothingHeldIsCountedAsASettlementAnomaly` passed 1/1 and verifies the `workwheels.billing.release.nothing_held` counter. Together with the 5/5 ArchUnit run, T061 is complete.

## Latest global validation — 2026-12-16

- `make verify` lint passed and 928 unit tests passed. Failsafe ran 1046 tests and reported 2 failures plus 393 Cucumber context errors. One failure was `VehicleReturnConcurrencyIT`'s assertion omitting the valid `ACCEPTED_WITH_MARGIN_WARNING`; that assertion was corrected, then both return concurrency tests passed focused (2/2). The other failure was the synthetic inventory expectation recorded in the existing validation log. The Cucumber root cause was PostgreSQL `FATAL: remaining connection slots are reserved for roles with the SUPERUSER attribute`.
- After that run, focused Testcontainers PostgreSQL `EndTripConcurrencyIT` passed 1/1; `EndTripServiceTest` passed, `DepositsContractIT` passed 4/4, and current `make lint` passed. These focused results do not turn the global run green.

## Shared trip-read contract regression — 2026-12-17

After adding `tripReadsHideAttemptsAndOtherEmployeesActiveTrips` to the shared `EndTripConcurrencyIT`, the focused Failsafe class passed 12/12 (zero failures/errors). This rerun retained all previous WW-88 API, refusal, tenant, return-capacity, maintenance, settlement and after-commit reassignment cases while adding WW-87 active-trip privacy/failed-attempt coverage. The global validation was not repeated.

## T035 application-role RLS evidence — 2026-12-17

`TripRlsIT.tripRowsAreTenantIsolatedAndCrossOrganizationWritesAreRejected` passed 1/1 with an explicit query of `pg_roles` confirming `current_user` has `rolsuper=false` and `rolbypassrls=false`. This supplements the HTTP/service cross-tenant read/write refusal checks in `EndTripConcurrencyIT` and closes T035.

## Executable evidence (2026-12-17)

Every criterion has at least one scenario in `features/booking/trip-end.feature`, run by `AcceptanceIT` against PostgreSQL and the provider stub. This is not an Xray result.

| AC | Other tests |
|---|---|
| AC1 | `EndTripConcurrencyIT`, browser journey in `app/e2e/tests/trips.spec.ts` |
| AC2 | `EndTripServiceTest`, `EndTripConcurrencyIT.returnRouteMapsUnknownAndFullHubsWithoutCompletingTheTrip` |
| AC3 | `VehicleReturnConcurrencyIT` |
| AC4 | `EndTripConcurrencyIT`, `TripRlsIT` |
| AC5 | `TripStartIT.simultaneousReturnsReleaseTheDepositOnce`, `DepositsContractIT`, `PaymentDuplicationIT` |
| AC6 | `TripStartIT.warningsFollowTheBookedDurationWhenTheEmployeeStartsLate`, browser test with the planned end |
