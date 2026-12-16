# WW-29 author handoff

## 1. Input and scope

- **Jira / branch / PR / tested feature commit:** WW-29 / `WW-29-availability-search` / draft PR #122 / `91d548e2c828a3703b5c42983faf8ca0005a879d` (feature code and tests; documentation closeout follows in a separate local commit).
- **Approved input:** feature package `specs/WW-29-availability-search/`; product baseline and Jira read on 2026-12-16. The PO's PR #122 comment from 2026-12-14 approves RQ-01/02/03/04/05/12/19/20/22/23, including no per-department vehicle-type eligibility in the MVP. Jira still contains the superseded sentence; it was not mutated.
- **Dependency:** WW-30 local dependency commit `14ca32b6986d1dd5384eeb7d38910f9a7179ff0a`; no duplicate availability or quota algorithm was introduced. The WW-30 branch HEAD was still `04274e1cfa560247d6ce0803a4ad0527c6a5e635` at final check. This session did not write to that checkout or branch; its separate worktree currently shows uncommitted changes from concurrent WW-30 work, which were left untouched. Exact branch compilation still awaits integration of WW-22/23/24/105/117 and maintenance contracts.
- **Author / agent and tools:** Afonso Amorim authorized Codex GPT-6 to implement; tests run with project Java/Maven, Node/Vitest/Playwright, Docker Compose, Microsoft PICT revision `ab76c2548f551fcb46314e58653a1bd1172f3a72`, jqwik and PIT. A separate Codex subagent reviewed the code; see [independent AI review](independent-ai-review.md).
- **Changed scope:** backend availability HTTP adapter/service and tests; employee search UI/tests; Playwright scenarios; spec, contracts, plan/tasks, decision log, AI log, checkpoint, QA oracle/test design and evidence. WW-44 split/Xray import, Jira edits, push, merge and deployment are deliberately left to their owners.

## 2. Verification

Commands and evidence below distinguish the exact WW-29 branch from the isolated composed tree. Host backend commands used Java 25.0.5.1 targeting release 21; Docker E2E builds use Java 21.

| Command / revision | Result | Evidence |
|---|---|---|
| `make format` on exact WW-29 | PASS | Latest output recorded in `checkpoint.md`; no formatter changes pending. |
| `make lint` on exact WW-29 | PASS | Spotless, Prettier/TypeScript and Ruff; final run completed 2026-12-16. |
| `make frontend-build` on exact WW-29 | PASS | 22/22 Vitest tests, TypeScript and Vite production build. |
| `make docs-build` on exact WW-29 | PASS | Strict MkDocs build. |
| `make verify` on exact WW-29 | FAIL before tests | `/tmp/ww29-exact-final2.log`; source compilation stops on missing unintegrated dependency APIs, including booking adapter contracts, `UseRules`, `HubView`, `bookingDepartmentOf`, `DepartmentQuota` and `DepartmentNotFoundException`. This is not a passing exact-branch test run. |
| Full `make verify` on valid control composition without WW-29 | FAIL: 1,010 tests, 18 failures, 1 error | `/tmp/ww29-baseline-valid-verify.log`. |
| Full `make verify` on WW-29 dependency composition | FAIL: 1,026 tests, 18 failures, 1 error | `/tmp/ww29-composed-final-verify.log`. XML comparison shows the exact same 19 failing testcase identities as the no-WW-29 control: `FlywayUpgradeIT` (5), `AccountConcurrencyIT` (11 failures + 1 error), and `AcceptanceIT` (2). The 16 WW-29 tests present in this full run passed. No additional failure was introduced by WW-29. |
| Targeted composed unit/PICT/property/integration suite: `./mvnw -B -ntp -Dtest=AvailabilityTest,AvailabilityPictModelTest,AvailabilitySearchPropertiesTest,SearchAvailabilityTest -Dit.test=AvailabilitySearchIT verify` | PASS: 19 unit methods, 17 integration tests | `/tmp/ww29-targeted-latest2.log`; ten jqwik properties ran 4,900 generated checks. |
| PICT tool `make test` at recorded source revision | PASS | `/tmp/ww29-pict-tool-test.log`. Pairwise 55-row and 3-way 267-row vector files were regenerated and byte-compared with checked-in files. Their tests execute rows against an independent oracle and the shared evaluator. |
| PIT mutation command targeting `Availability` and its domain suites | PASS: 28/28 mutants killed; 0 surviving; 0 without coverage; 40/41 lines (98%); test strength 100% | `/tmp/ww29-pit-latest.log`; thresholds were not changed. |
| `node --check app/load/k6-booking-flow.js` | PASS | Syntax only; no k6 workload or SLO result is claimed. |
| `npx playwright test --list` in dependency composition | PASS | 123 tests across 23 files discovered; discovery does not count as execution. |
| `make e2e BASE_PROJECT=ww29final COMPOSE_FILE=app/compose.e2e-long-health.yml KEEP=1` in isolated dependency composition | PASS: 123/123 tests in 5.7 minutes; all three WW-29 flows passed | `/tmp/ww29-e2e-retry.log`. The included axe checks passed. First cold-start attempt failed before Playwright during Authentik migrations (`/tmp/ww29-e2e-final.log`); retry preserved the readiness checks and changed only a temporary health retry count (30→90). The isolated `ww29final-e2e` containers and volumes were removed with the matching `make reset` command after the run. |

## 3. Evidence, risks and decisions

- Expanded route tests cover validation boundaries and errors before hub lookup; employee authorization negatives; hidden foreign vehicles/hubs, identical foreign/unknown 404 responses, RLS without tenant scope, and absence of superuser/bypass-RLS privileges; inventory response regression with a valid fixture; no writes; stale telemetry; turnaround; quota; alternatives; and search-to-booking agreement.
- UI test evidence covers field errors, empty results/alternative retry, unknown battery, stale result invalidation, booking handoff and axe in the Playwright flow. The full 123-test Playwright suite passed in isolated Compose; the three WW-29 cases are included.
- PICT/jqwik/PIT detailed results and reproduction commands: [test-design/results](test-design/results/README.md). Decision alternatives, justification, impact, affected files and rejection consequence: [autonomous decisions](autonomous-decisions.md); AD-29-01 through AD-29-04 remain pending individual PO validation.
- **External limits:** approved WW-84 dataset with 60 vehicles and 10,000 bookings is absent, so SLO2 k6 and `EXPLAIN (ANALYZE, BUFFERS)` remain unrun. QA must validate the corrected oracles, split WW-44, create Xray Tests and import execution evidence. PO/IAM/QA approval, Jira/source-document reconciliation, exact dependency integration and human merge review remain open.
- **AI assistance:** OpenAI Codex GPT-6 implemented code/tests/docs and ran the listed checks. An independent Codex subagent reviewed the result; accepted findings were fixed and rechecked. This review is advisory and does not replace human code review or QA sign-off.

## 4. Sign-off

- **Author handoff:** completed 2026-12-16 on local branch `WW-29-availability-search`; tested feature commit `91d548e2c828a3703b5c42983faf8ca0005a879d`, with documentation/evidence closeout committed afterward. No push was made. The final branch SHA is reported in the session closeout.
- **Independent review / QA verification:** pending human reviewer and QA; never filled in by the author or an agent.
