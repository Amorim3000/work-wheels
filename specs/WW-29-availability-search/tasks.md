> Status: Draft / Pending independent approval. **Formal approval of the spec and plan is still pending** (QA Manual §2.3): the checkboxes below remain the design baseline and are not a claim of approval. An implementation was requested for this handoff on 2026-12-14 and exists on the branch; executed evidence and the deviations from this task list are recorded in [traceability.md](traceability.md#implementation-evidence-2026-12-14). Paths are proposals under `app/backend/src/main/java/pt/ua/workwheels/` (`…/`), tests under `app/backend/src/test/`.

# Tasks: WW-29 — Search available vehicles

Format: `[ID] [P?] [Story] Description`. `[P]` = can run in parallel. RED/GREEN pairs mark critical rules: write the failing test first, then the code. Story = Jira AC.

## Phase 1: Approval and agreements (blocking)
- [ ] T001 Independent approval of spec and plan; QA splits WW-44 (traceability.md)
- [ ] T002 Decisions RQ-01 to RQ-05 from the Product Owner; RQ-08 order with Francisco and the WW-30 developer
- [ ] T003 [P] Fleet read A1 (WW-30 `required-api-additions.md`) approved by Francisco (RQ-09); route gate rule agreed (RQ-10)
- [ ] T004 Confirm the `booking` table columns and indexes of WW-30's `data-model.md` and the `AssignResult` contract (RQ-18); ask the team to change the Jira link (RQ-08)
- [ ] T005 Rebase on the merged result of WW-30's first pull request; no migration in this story

> **Build order.** Phases 2, 3 and 5 are the acceptance tasks that WW-29 requires of the `Availability` code, which is written once in WW-30's first pull request (see [plan.md](plan.md)); they are listed here so that the oracles are WW-29's and are not repeated in WW-30's tasks. Phases 4, 6, 7 are WW-29's own pull request, after WW-30's first pull request has merged. Migration: none.

## Phase 2: Pure rules (AC1, AC2, AC3) — checkpoint: unit tests green, no Spring
- [ ] T010 [P] [AC2] RED `…/booking/domain/AvailabilityRulesTest`: 11:09 blocked, 11:10 free; end+buffer = next start free, +1 minute blocked; rule 10→15
- [ ] T011 [AC2] GREEN `…/booking/domain/Interval`, `BlockedInterval`, `AvailabilityRules` (half-open overlap, turnaround)
- [ ] T012 [P] [AC1] RED `BatteryRuleTest`: 19 refused, 20 listed for now; any value listed for a future start; fresh 50 s, stale 51 s; never reported
- [ ] T013 [AC1,AC3] GREEN `BatteryRule` using the freshness policy result
- [ ] T014 [P] [AC1] RED `VehicleFilterTest` over state, active, type, hub, relocating, eligibility (jqwik: never lists an overlapping vehicle)
- [ ] T015 [AC1] GREEN vehicle filter inside `AvailabilityRules`
- [ ] T016 [AC1] RED/GREEN ranking test reusing WW-30's `VehicleSelector` (slack, battery, lowest identifier, then id)
- [ ] T017 [P] RED/GREEN `ExclusionReason` per excluded vehicle: first failing reason in the contract order; `TIME_CONFLICT` only when every other rule passed; `EligibilityMode` LIVE versus SNAPSHOT

## Phase 3: Reads and search service (AC1, AC2, AC6)
- [ ] T020 [AC6] RED `…/booking/AvailabilityTenantIT`: two organizations, non-BYPASSRLS user, no scope reads nothing, other hub 404 body equal
- [ ] T021 [P] [AC1,AC2] RED `AvailabilityReadsIT` (Testcontainers): overlap, previous booking, quota maximum simultaneity (quota 2 with [9,10), [10,11), request [9:30,10:30) accepted)
- [ ] T022 GREEN `…/booking/adapter/jdbc/AvailabilityReads`; share the quota fragment with WW-30 and WW-24 (one test)
- [ ] T023 GREEN `…/booking/application/Availability.search` wiring `Hubs`, `UseRulesApi`, `DepartmentQuotaQuery`, fleet read, `LatestTelemetryQuery`, freshness policy; never calls `lockQuota`
- [ ] T024 [AC1] RED/GREEN quota reason precedence (`QUOTA_EXCEEDED` before `NO_VEHICLE_AVAILABLE`)
- [ ] T025 Agreement test with WW-30 (`AvailabilityAgreementIT`), shared generator, PICT model

## Phase 4: HTTP contract (AC5, AC6)
- [ ] T030 [P] [AC5] RED contract/Cucumber `features/booking/availability.feature` @AC5: duration 120/121/0, start +30 d/+1 s, past, no offset, several fields, order 401/403/422/404
- [ ] T031 [AC5] GREEN `…/booking/adapter/web/AvailabilityController`, validation and Problem Details (`MAX_DURATION` only when all other checks pass); `Cache-Control: no-store`
- [ ] T032 [AC6] GREEN `SecurityConfiguration` rule for EMPLOYEE (owner Francisco); 403 without department
- [ ] T033 [P] Regression test: `GET /api/v1/vehicles` unchanged, parameters still ignored (FR-018)
- [ ] T034 [P] OpenAPI examples; options read if RQ-11 accepted

## Phase 5: Alternatives (AC4)
- [ ] T040 [AC4] RED `AlternativesTest`: 14:00 request, booked until 15:00 → next free 15:10; other hub same interval; quota case has no other hubs; none anywhere; 20-probe limit; horizon limit
- [ ] T041 [AC4] GREEN `…/booking/application/Alternatives` with the limits in one constants class

## Phase 6: Page (AC1 to AC5)
- [ ] T050 [P] unit tests `availabilityFormat.test.ts` (messages, battery text, alternative refill)
- [ ] T051 `app/frontend/src/pages/Availability.tsx`, navigation entry for EMPLOYEE, "not a reservation" text
- [ ] T052 Playwright `app/e2e/tests/availability.spec.ts` with axe; count screens with the booking page (SLO8, needs WW-30 UI, RQ-17)

## Phase 7: Observability and performance
- [ ] T060 [P] counters and the alternatives timer (FR-023)
- [ ] T061 `EXPLAIN (ANALYZE, BUFFERS)` on the WW-84 dataset; ask WW-30's migration for any index beyond its list (RQ-15)
- [ ] T062 QA updates `k6-booking-flow.js` (the `search` step; booking steps are WW-30's) and `slo-and-load.md` (RQ-13); WW-84 runs SLO2 and archives the evidence

## Phase 8: Closing
- [ ] T070 run `make test`, `make integration`, `make frontend-build`, `make verify`; fill the handoff; no test is marked executed before it runs
- [ ] T071 AI declaration in the PR (`qa/handoff-contract.md` §3, `qa/ai-log-template.md`): tool, model, what it produced
- [ ] T072 Independent AI review of the PR; each finding gets a human disposition (finding, severity, file/line, evidence, accepted/rejected/false positive, verification) recorded in the PR
- [ ] T073 QA creates the real Xray Tests of the WW-44 split and replaces every `@TEST_TBD-new-split-of-WW-44-<part>` tag (`xray-preflight.py` needs real keys); import the execution result of the integrated revision
- [ ] T074 Product Owner and QA acceptance (separate from merge and from CI)

## Dependencies
Phase 1 blocks everything. Phase 2 has no external dependency (WW-30's first pull request). Phase 3 needs the `booking` table and the fleet read. Phase 4 needs Phase 3. Phase 5 needs Phase 3. Phase 6 needs Phase 4. Phase 7 needs Phases 3 to 5 and the WW-84 dataset.
