# Tasks: WW-104 — Continuous Integration & Quality Engineering

**Input:** [spec](spec.md), [plan](plan.md), [integration](../../ENGINEERING-INTEGRATION.md). `[P]` = parallelisable after prerequisites. All unchecked; record actual evidence. Nuno reviews independent oracles and all final heads.

## Phase 1 — Setup
- [x] T001 Revalidate B, #67 Sonar/#68 E2E resolution, current C1 and PR #50 diff; capture actual baseline suite counts, reports, CI minutes/duration and ruleset/Sonar state (FR-001/003/004). **Done:** B=97c5001; #67/#68 merged; baseline 171 unit+110 IT+13 Cucumber, local verify 1m24s, CI run 46058983463. Ruleset readback: no required checks (blocker). Sonar state not read.
- [ ] T002 Freeze C2/C3, report names/paths and Passport example fixture; send to WW-77; coordinate POM/package sections and local target changes with WW-103. No cross-owner edits.

## Phase 2 — US1 validation graph
- [x] T003 [US1] Consolidate backend lifecycle in `ci.yml` and `sonar-scan.sh`; separate Surefire/Failsafe/Cucumber/JaCoCo evidence, preserve Docker-free unit guard; scanner consumes same workspace; verify execution counts (SC-001). **Done:** one `clean verify` + scanner goal; PR run 46062313814 Sonar PASS, counts unchanged.
- [ ] T004 [P] [US1] (partial: simulator job and committed-lock scan done; frontend LCOV and simulator coverage NOT done, need package/requirements ownership) Add simulator suite/coverage and frontend LCOV, use locked npm/Python inputs; retain docs, lint, security resolved SBOM/lock scans; reconcile exception policy and scanner pins, no unfixed bypass (FR-001/002).
- [x] T005 [US1] Strengthen `quality-gate.sh`, `test-quality-gate.sh`, `test-summary.py` and aggregate job with exact required jobs and report validation; fixtures for missing job, skipped/cancelled/failed, zero/unknown, empty Cucumber, missing JaCoCo, wrong SHA; positive/negative tests (SC-002). **Done:** `quality-passport.py` + 19 negative/positive controls; gate job unchanged name.
- [ ] T006 [US1] (partial: risk selection, `workflow_call`, always-JUnit done; remote-candidate E2E interface and k6 untouched) Rework E2E into reusable risk-selected validation plus manual/scheduled as needed; app PR required, docs-only N/A, real JUnit always, safe cleanup; provide remote candidate E2E interface for WW-77; preserve k6 preflight and thresholds (SC-003).
- [ ] T007 [US1] Validate real SonarCloud settings and gate against policy, small-change behaviour, analysis SHA; use paired controlled negative/positive runs; update `quality-gate.md` and CI runbook (FR-003).
- [ ] T008 [US1] Align `.github/rulesets/main.json` and apply script; authorised admin enables required stable check, strict/last-push/stale approval/threads/no bypass; read live rules, demonstrate blocked failing PR then corrected head (no broken merge). If unavailable mark blocker (FR-004).

## Phase 3 — US2 deterministic evidence
- [x] T009 [US2] Produce and validate C3 Passport using native artifacts/summary; raw report links/counts, SHA/attempt, explicit status/applicability/eligibility; test artifact omission/mismatch and retain failure evidence; publish sample to WW-77 (FR-006). **Done:** Passport produced in real runs (46061811830, 46062313814); example fixture for WW-77 at `.github/scripts/fixtures/`.
- [ ] T010 [US2] (partial: offline preflight with fixtures done; Test/plan existence readback and retry lookup need Xray access) Build Xray preflight in `xray-import.yml`/small scripts for run/repo/attempt/SHA and @REQ/@TEST mapping, Test/requirement/plan existence, outcome parsing; negative fixtures for missing/unknown/ambiguous/empty, retry timeout; no new Test creation (FR-007).
- [ ] T011 [US2] With QA-approved access, verify historical WW-102 per-Test status and WW-100 association; import eligible final-main WW-25 report to identified execution and plan, verify readback including actual failures and no duplicate Tests; keep historical execution; automate only after verified authorised pilot (SC-004).
- [ ] T012 [US2] Update Jira/Xray and traceability runbooks, map US01–22 to known keys by Jira readback (no guessed IDs), WW-25 AC1–8 evidence and WW-65 fixture limitations; send exact-main results to Nuno/PO without changing story status.

## Phase 4 — US3 bounded experiments
- [ ] T013 [P] [US3] Select approved existing invariant with Nuno; independent oracle and negative control first, add jqwik property and PIT profile/test, run seed/mutants and record survivors/limitations. No new behaviour (SC-005).
- [ ] T014 [P] [US3] Add focused axe pilot to existing journey, collect actual report/manual gaps; preserve applicable security/DAST guard and defer unavailable risk techniques explicitly (FR-008).
- [ ] T015 [US3] Implement smallest approved advisory AI Review and Failure Triage trigger(s), sanitize input and enforce least privilege/budget, test malicious instructions; run real pilots if authorised, otherwise NOT_RUN with blocker. Record human dispositions separately (FR-009).
- [ ] T016 [US3] Conduct bounded matched harness evaluation with WW-103 native tooling if available, record input/model/budget/metrics and independent score; gather actual per-member AI declarations, existing review findings dispositions and 34-practice matrix gaps, no guessed attribution (FR-009/010).

## Phase 5 — Integration and review
- [ ] T017 Prepare initial review-ready WW-104 diff and provisional C1 integration evidence alongside the other two PRs, clearly flagging pending dependencies; after Nuno initial review and WW-103 merge, rebase; regenerate shared manifests/locks, validate combined C1 commands, exact-head CI, E2E as selected, Sonar, gate fixtures, dependency scan, actionlint/zizmor; compare same workload cost and counts with T001; verify author failure notification/badge (SC-001/002/003).
- [ ] T018 Review Passport and C4 consumer contract in disposable integration worktree; ensure no delivery call to absent workflow, no duplicate job name, no stale report. Record external blockers and QA handoff (SC-004/006).
- [ ] T019 Prepare PR with final diff, actual SHA links, independent AI findings and human dispositions pending Nuno; Nuno reviews when all PRs ready, human merge and integrated-main revalidation/readback only; no automatic Jira close.

**Dependencies:** T001→T002→T003/T004→T005/T006→T009; T007/T008 need stable gate; T010→T011→T012; T013/T014/T015 parallel with graph after approved scope; T016 after pilot inputs; T017–T019 after applicable results and WW-103. WW-77 can implement consumer against fixture before final producer; final eligibility requires real artifact. External setup blockers prevent claiming full completion.
