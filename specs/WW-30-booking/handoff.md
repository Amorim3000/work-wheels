# WW-30 implementation handoff

## 1. Input and scope

- **Jira / branch / PR:** WW-30 / `WW-30-booking` / [PR #123](https://github.com/Amorim3000/work-wheels/pull/123), open and draft at last read.
- **Approved input:** `specs/WW-30-booking/spec.md` and `plan.md`; PO approval was supplied directly by Afonso Amorim in this session. RQ-01 (`OVERLAP`), RQ-03 (XD-09 snapshot and no-show deadline), and RQ-16 (horizon/start rules) were explicitly approved. Nuno's test-design approval was reported directly by the PO. See [ai-log.md](ai-log.md) for provenance limits.
- **Repository context:** fetched `origin` preserving local changes. WW-30 depends on changes from WW-24, WW-33 and WW-86 that are not integrated into the updated `origin/main`; final full verification therefore ran in a temporary local composition of those dependency branches plus WW-30. It is not a PR head or a CI result.
- **Authoring tool/model:** Codex, GPT-6. `/speckit-implement` was not present in the available local skills/commands; implementation followed the approved `tasks.md` without regenerating the spec or plan. A cached jqwik JAR printed an unsolicited agent-directed string; jqwik was removed and its test output was excluded from evidence. Deterministic seeded JUnit checks replaced it.
- **Scope:** booking request policy and wiring; immutable booking cancel/swap transitions; caller-scoped fleet vehicle port (A1/A8); department-level vehicle-type restriction removed per PO decision and PR #111; booking Gherkin acceptance scenarios; test, spike, load, traceability and handoff updates.

## 2. Verification

- `make verify` in `/tmp/ww30-composition` on the final code: lint passed and 840 unit tests passed; **FAIL** at `integration`. The integration phase ran 1005 tests with 18 failures and 1 error in WW-86 `AccountConcurrencyIT`, caused by duplicate `PersonBookingsPort` beans (`personBookingsAdapter`, `fakeBookings`). The `AcceptanceIT` report also has 2 WW-22 department scenarios failing the obsolete assertion that the booking table does not exist. Later Make targets were not reached in this run.
- Focused composed backend command: `./mvnw -B -ntp -Dtest=BookingRequestPolicyTest,BookingTest,AvailabilityTest -Dit.test=CreateBookingIT,HubVehiclesIT test failsafe:integration-test failsafe:verify` — **PASS**, 11 unit tests + 6 integration tests, no failures/errors/skips.
- Final focused unit command on the isolated composition: `./mvnw -B -ntp -Dtest=BookingRequestPolicyTest,AvailabilityTest,BookingDomainPropertiesTest test` — **PASS**, 14 tests, zero failures/errors/skips, including 500 deterministic seeded cases per property-style rule. A separate selector regression test covers explicit unknown battery ranking.
- PIT command: `./mvnw -B -ntp org.pitest:pitest-maven:mutationCoverage` — **PASS** in the isolated composition: 84 generated, 84 killed (100%), 0 survived, 0 no coverage; line coverage 138/149 (93%). The raw XML is retained under `test-design/pit/results/`. This is focused domain evidence, not full-module or PR CI evidence.
- Focused Cucumber command: `./mvnw -B -ntp -Dcucumber.filter.tags=@WW30_booking -Dit.test=AcceptanceIT failsafe:integration-test failsafe:verify` — **PASS** on final code, 2 WW-30 scenarios passed; 380 unrelated scenarios skipped by the tag filter.
- `make frontend-build simulator-test scripts-test monitoring-test docs-build` in `/tmp/ww30-composition` — **PASS**; 249 frontend tests, production build/typecheck, 6 simulator tests, environment scripts, Prometheus rules/overlay and strict MkDocs build passed.
- `make e2e` in `/tmp/ww30-composition` — **PASS** on final code, 120/120 Playwright scenarios, including booking form submission and axe accessibility checks. E2E stack and volumes were removed by the target.
- Actual WW-30 worktree `make test`: fails compilation because required cross-branch APIs are absent from this branch/base (`HubVehicles`, `CandidateVehicle`, `AccountGuard`, among others); this is a dependency integration limitation, not a result against the composed app.
- Local reports: `/tmp/ww30-composition/app/backend/target/failsafe-reports/pt.ua.workwheels.organization.AccountConcurrencyIT.txt`, `/tmp/ww30-composition/app/backend/target/failsafe-reports/pt.ua.workwheels.acceptance.AcceptanceIT.txt`, `/tmp/ww30-composition/app/e2e/test-results/junit.xml`. These are local files in the temporary composition, not CI artifacts.
- PostgreSQL T003: local `postgres:18-alpine` spike executed; observations and boundaries are recorded in [postgresql-spike.md](postgresql-spike.md).
- k6 SLO1 against WW-84 synthetic staging data: not run; no staging endpoint/tokens were supplied. The booking load script has been updated but no performance result is claimed.

## 3. Evidence, risks and decisions

- New unit/integration coverage checks duration/horizon parsing, candidate scoping and caller transaction locks, department deny-list behavior, and immutable booking cancellation/vehicle swap. The new WW-30 Cucumber scenarios passed in the isolated composition.
- **Known external work:** dependency PRs must integrate/rebase before this branch can build against `main`; QA must correct/import Xray oracles and replace pending tags; staging SLO1 needs WW-84 dataset access and a k6 runner; PICT API parameterized execution, full property/stateful coverage and several advanced interleavings remain open; the Jira AC6 eligibility wording remains stale and conflicts with PR #111/PO decision. The WW-86 duplicate-bean integration failure requires resolution in the dependency composition. WW-22 `DepartmentSteps.noBookings` still asserts that the booking table is absent; after WW-30 adds it, two examples fail. That dependency-owned assertion needs to count bookings for the intended subject instead; its branch was not changed in this worktree.
- **AI assistance:** Codex/GPT-6 authored implementation and documentation edits, tests and execution summaries. PO/QA decisions are reported by the PO, not independently verified here. Independent code review is pending.

## 4. Sign-off

- **Author handoff:** completed on 2026-12-15 at implementation commit `8485d1e`; documentation and handoff follow-up is committed separately.
- **Independent review / QA verification:** pending; no author self-approval is represented as independent review.
- **Merge, Xray execution and PO/QA acceptance:** pending human workflow after review; no remote mutation performed.
