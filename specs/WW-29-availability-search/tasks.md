# Tasks: WW-29 — Search available vehicles

The tasks and ids of 2026-12-13 (commit `6b2f264`), which an edit on 2026-12-15 had replaced by a shorter list. `[x]` means done and shown by the named evidence. `[~]` means the part this branch can do is done; the rest names its owner. The phase order was not followed: implementation started before the approval of T001, which is still missing.

Evidence: [handoff.md](handoff.md) section 2, [test results](test-design/results/README.md).

## Phase 1: Approval and agreements
- [ ] T001 Independent approval of spec and plan; QA splits WW-44 (traceability.md). **PO and QA**
- [x] T002 RQ-01 to RQ-05 answered by the PO on PR #122; order with WW-30 agreed (WW-30 first)
- [~] T003 Fleet read A1 and route gate implemented as proposed; PO accepted both policies; technical approval of RQ-09 and RQ-10 pending. **Francisco**
- [~] T004 `booking` columns and `assign` contract used as WW-30 wrote them; the Jira link direction is unchanged. **Team**
- [~] T005 WW-30 (`12ddb51`) is merged into this branch locally; a rebase on its merged pull request is only possible after that merge. "No migration in this story" no longer holds: V23, see AD-29-05

## Phase 2: Pure rules (AC1, AC2, AC3) — code in WW-30, oracles here
- [x] T010, T011 [AC2] turnaround before and after: `AvailabilityPictTest`, `AvailabilityPropertiesTest`, acceptance scenarios @AC2
- [x] T012, T013 [AC1, AC3] battery 19/20 and reading 50/51 s on both clocks: same tests, `AvailabilityApiIT`
- [x] T014, T015 [AC1] vehicle filter: single-fault model (one broken rule per row) and P1 against the oracle
- [x] T016 [AC1] ranking: rank follows `VehicleSelector`, including BR20 revision 2 of 2026-12-16
- [x] T017 reasons: `AvailabilityTest` (WW-30) and `theSharedRuleAloneDecidesTheHalfOpenOverlap`

## Phase 3: Reads and search service (AC1, AC2, AC6)
- [x] T020 [AC6] two organizations, non-BYPASSRLS role, no scope: `AvailabilityApiIT` (written after the code, not as RED)
- [x] T021, T022 reads and quota as maximum simultaneity on PostgreSQL: `AvailabilityAgreementIT`, `AvailabilityPostgresIT`
- [x] T023 search service without locks: `SearchConcurrencyIT` C-1, C-2
- [x] T024 [AC1] quota reason first: `SearchDecisionTest`, `AvailabilityAgreementIT`
- [x] T025 Agreement with booking: `AvailabilityAgreementIT` sends every PICT row and 150 generated states through the real search and the real booking; `AvailabilityPropertiesTest` P2 does it in memory for 3,000 states

## Phase 4: HTTP contract (AC5, AC6)
- [x] T030 [AC5] executable Cucumber `features/booking/availability.feature` for AC1 to AC6 and the agreement; limits and order of checks in `AvailabilityApiIT`. Not written before the code
- [x] T031, T032 [AC5, AC6] controller, Problem Details, role gate; also browser sessions and 500 `INTERNAL_ERROR`
- [x] T033 inventory unchanged: `InventoryGoldenMasterIT`, recorded on `20e7711`
- [x] T034 OpenAPI documents the route; the options read was intentionally omitted for MVP, accepted by the PO (AD-29-01, RQ-11, 2026-12-16).

## Phase 5: Alternatives (AC4)
- [x] T040 [AC4] `NextFreeStartTest`, `NearestHubsTest`, `AlternativesCompletionTest`, P10: next free start with both limits, 20 probes, 10 hubs, 3 suggestions, 30 days, quota without other hubs, nothing anywhere
- [x] T041 [AC4] limits in one place in `AvailabilityService`; RED and GREEN commits for the corrections (F1, F2, F14)

## Phase 6: Page (AC1 to AC5)
- [x] T050 `Availability.test.ts`
- [x] T051 page, navigation, "not a reservation" text
- [x] T052 Playwright: `availability.spec.ts` (page states, stubbed API) and `availability-journey.spec.ts` (real search and booking, SLO8 screens, axe in the result, empty and error states)

## Phase 7: Observability and performance
- [x] T060 counters, outcome `error` included, and the alternatives timer
- [~] T061 plans on a synthetic dataset of the official size: [performance](test-design/performance/README.md). On the WW-84 dataset: **WW-84**
- [~] T062 k6 step corrected and SLO text updated here; approval and the SLO2 measurement: **QA, WW-84**

## Phase 8: Closing
- [x] T070 checks on the composed tree, with their limits, in the handoff
- [~] T071 AI log up to date; the AI declaration is posted in PR #122
- [~] T072 independent AI review and audit recorded ([independent-ai-review.md](independent-ai-review.md)); the disposition by a person is pending. **Reviewer**
- [ ] T073 QA creates the Xray Tests of the WW-44 split and replaces the `@TEST_TBD-...` tags. The executable feature carries no test key until then. **QA** Done for AC1–AC6 in WW-294 (21 Dec): WW-296 to WW-301, 33 scenarios tagged; import and readback pending a main run.
- [ ] T074 Product Owner and QA acceptance
