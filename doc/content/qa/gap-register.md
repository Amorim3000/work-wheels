# Register of unresolved gaps

Status on 2026-11-19, with later closures marked in the row (G-01, G-03, G-04). Each gap names the exact blocker and the action that closes it. Nothing here is hidden in a *Partial* row of the [quality manual](quality-manual.md).

| ID | Gap | Blocker (verified) | Closing action | Owner | Practice |
|---|----------------|--------------------------------|---------------------------|-------|-----|
| G-01 | ~~No real Xray Test Execution~~ **Closed on 2026-12-13** | The `XRAY_CLIENT_ID` and `XRAY_CLIENT_SECRET` Actions secrets exist (added 2026-11-19; the earlier "0 secrets" reading is out of date) | Done: the `Xray import` workflow (run [49173244235](https://github.com/Amorim3000/work-wheels/actions/runs/49173244235)) imported the Cucumber report of CI run [49160854152](https://github.com/Amorim3000/work-wheels/actions/runs/49160854152) (push to `main` at `ab9e9dc`) into Test Execution [WW-178](https://work-wheels-tqs.atlassian.net/browse/WW-178); readback in Xray by Nuno: 14 Tests, all PASS | Nuno + Jira admin | PM5, T1 |
| G-02 | Xray Test Plans have no native members | Correction on 2026-12-15: the Test Plans exist since 2026-11-29 ([WW-100](https://work-wheels-tqs.atlassian.net/browse/WW-100) TP-I3, [WW-129](https://work-wheels-tqs.atlassian.net/browse/WW-129) TP-I4, [WW-130](https://work-wheels-tqs.atlassian.net/browse/WW-130) TP-I5). Their descriptions list the intended Tests, but Tests and Test Executions are only members once added in Xray (WW-76); Test Execution [WW-178](https://work-wheels-tqs.atlassian.net/browse/WW-178) is not yet in WW-129 | Add to WW-129 in Xray the atomic Tests of the I4 stories that exist (they replace the umbrella Tests the plan lists) and WW-178; read the plan's progress back | Nuno | PM5 |
| G-03 | ~~WW-25 not implemented~~ **Closed 2026-12-01:** implemented (backend PR #43 and #67; screens on branch `WW-25-register-and-edit-vehicles`, in review in PR #79); evidence in [WW-25 acceptance](ww-25-acceptance.md) | `main` has no vehicle code or persistence; no WW-25 branch; the assignee's agent was not reachable | Implement WW-25; then run the Cucumber scenarios of PR WW-56 | Afonso (assignee) | T1, AI4 |
| G-04 | ~~Vehicle `type` and required attributes undefined~~ **Closed 2026-11-27:** the Product Owner approved H1 (types) and H4/H5 (required `model`, optional details) in the [vehicle contract](../requirements/vehicle-contract.md) | US05 and Jira WW-25 only say "type and attributes" | Product Owner defines the enum and mandatory attributes (README mentions electric and cargo bikes) | Afonso | T1 |
| G-05 | Authentication not on `main` | OIDC/roles work exists only in unpushed local commits | Merge it, then replace the pending auth step in the Cucumber steps | Francisco | T1 |
| G-06 | Jira and repository acceptance criteria differ | WW-26…WW-35 have 5–6 criteria, repository has 7 for all; WW-25 numbering differs | Pick one source of truth, update the other | Afonso + Nuno | PM2 |
| G-07 | Xray Tests are collections, not atomic Tests | Done only for WW-25 (WW-60…WW-66 created from WW-40). The other 15 Test issues hold 4–6 scenarios each | Split the rest as each story is implemented | Nuno | PM5 |
| G-08 | 14 of 15 stories have no points or sprint; sprint I2 not started | Jira data | Estimate; start sprint | Afonso | PM1, PM2 |
| G-09 | Burndown and velocity not exported | Not opened | Export I1 reports | Afonso | PM4 |
| G-10 | `main` protection and mandatory review not verifiable | Non-admin account; rulesets list empty; PR #23 merged with 0 reviews | Admin enables a ruleset (PR, 1 approval, required checks) | Francisco | D1, Q4 |
| G-11 | Quality gate not enforced | No Sonar secrets; job only warns | Configure Sonar and a required check; show a blocked PR | Francisco | Q1, Q2 |
| G-12 | Docs workflow failed on `main`; Pages status not verifiable | Run 44059863899 failed (log not retrievable); the Pages API returns 404 for a non-admin account | Admin checks Pages settings; re-run the failed job only | Francisco | D2 |
| G-13 | SLOs not agreed; k6 not run on a business flow | Booking flow does not exist; PO has not approved the proposal | PO approves SLOs; run k6 in I3/I4 | Afonso + Nuno | T5 |
| G-14 | E2E workflow never run | `gh run list --workflow E2E` is empty; no deployed instance | Deploy a test instance, run once | Francisco | T4 |
| G-15 | No continuous delivery or VM IaC | None exists | Deployment compose, deploy job, seeded synthetic data | Francisco | D3, D4 |
| G-16 | AI use before this manual cannot be quantified | 0 AI trailers on 37 commits | Declarations by each member; trailers from now on | All | AI1, AI5 |
| G-17 | Independent AI review has no human disposition | See [AI log](ai-log.md) | Human decides each finding | Nuno | AI3 |
| G-18 | Dependabot PRs #24–#36 open; #35 CI failure unexamined | Not triaged | Triage, merge or close | Francisco | Q3 |
| G-19 | Student numbers and legal names missing | Not in repository; Jira and README names differ | Team supplies | Afonso | cover |
| G-20 | Official assignment text of 17/11/2026 not available to the author | Not in repository | Check the matrix against it | Nuno | all |
| G-21 | Tenant isolation is database-enforced only for `vehicle` and `vehicle_attribute` | Row-level security (ADR 0016 addendum, migration V7) exists for the vehicle tables; `vehicle_telemetry_state` has no organization column and future tenant tables (booking, trip, charge) do not exist yet | Add `ENABLE` + `FORCE ROW LEVEL SECURITY`, a policy and a two-organization test in the migration of every new tenant-owned table | Whoever builds the table | T1 |
| G-22 | The application database role is created only by the Compose init script | `app/db/init/01-app-role.sh` runs on a fresh volume only; the VM deployment (ADR 0015) has no equivalent yet, and a superuser connection silently bypasses row-level security | Provision `workwheels_app` (NOSUPERUSER NOBYPASSRLS) in the VM deployment; existing local volumes need `make reset` | Francisco | D3 |

## Recorded runs

Real runs executed for this manual. Filtered output is committed under `docs/reports/2026-11-19/` in the branch that owns each run (`ww-55`, `ww-56`, `ww-57`); the commands are reproducible. Full Maven logs and JUnit XML are not committed because they embed host paths and environment.

| Date | Command | Result |
|---|---|---|
| 2026-11-19 | `docker run maven:3.9.11-eclipse-temurin-21 mvn -B -ntp clean verify` in `app/backend` at `origin/main` 8d9e19f | `BUILD SUCCESS`; Surefire: 1 test (`StatusResponseTest`) passed; Failsafe: 1 test (`ApplicationContextIT`) passed; 0 failures, 0 skipped |
| 2026-11-19 | `mvn verify -Dcucumber.filter.tags="@REQ_WW-25"` (PR #39) | 8 scenarios: 7 failed (404), 1 pending; default run: 8 skipped, build green |
| 2026-11-19 | `k6 run k6-booking-flow.js` against the skeleton (PR #40) | Aborted by the guard, exit 108, no measurement |

Baseline output: `docs/reports/2026-11-19/ww-55/baseline-mvn-verify-main.txt`.
