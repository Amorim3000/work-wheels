# Quality strategy and evidence register

Evidence is required for compliance with TQS 2026/27. A test specification, a workflow YAML file, an accepted ADR and an executed test are **four distinct things**.

## Current verification summary

- Jira `WW` contains four Epics, 15 feature Stories and linked acceptance Test issue records. [Requirement-to-test matrix](../development/traceability.md).
- Xray issue type and Jira `tests` links were checked. The Tests are **not executed**, and no Xray Test Plan or real Test Execution is yet verified.
- CI has previously passed for the skeleton ([example successful run](https://github.com/Amorim3000/work-wheels/actions/runs/43895351404)); review the latest PR execution independently before merging.
- Seven architecture decisions are Accepted in [the merged architecture](../architecture/decisions/index.md). The [implementation gap register](../architecture/implementation-gaps.md) is explicit about missing modules.

## TQS checklist

| Practice | Current state | Evidence or next requirement |
| --- | --- | --- |
| PM1–PM4 — Jira Scrum, estimation, traceability, velocity | **Partial**: backlog and links exist | Confirm story points, iteration assignments, Git key linkage and sprint reports |
| PM5 — Xray coverage and import | **Partial**: Story → Test links | Execute Tests and import a real CI run to a Test Execution |
| T1 — Cucumber BDD | Pending | Implement `.feature` + step definitions for an actual business story |
| T2 — Unit tests | Skeleton examples | Run and extend backend tests; link CI results |
| T3 — Integration tests | Spring context IT scaffold | Add PostgreSQL/Testcontainers and MQTT adapter tests |
| T4 — E2E | Separate Playwright workflow scaffold | Execute against a live test deployment and retain evidence |
| T5 — Performance and SLO | k6 scaffold | Define meaningful targets and run with the booking flow |
| Q1 — Coverage and SonarQube | JaCoCo configured | Configure Sonar instance and verify real analysis |
| Q2 — Blocking quality gate | Not enforced | Configure Sonar token, gate and required check |
| Q3 — Vulnerability scan | Trivy in CI | Review actual scan logs on current PR commit |
| Q4 — Human code review | Process specified | Enforce required approval with repository ruleset |
| Q5 — Contributor guidelines | `CONTRIBUTING.md` exists | Follow checklist and record evidence |
| D1 — Feature branches / protected main | Branch/PR workflow used | Admin must enforce protected main |
| D2 — CI | GitHub Actions workflow exists | Require successful checks on the final PR SHA |
| D3 — Infrastructure as code | Development Compose | Configure separate VM deployment file/credentials |
| D4 — CD to VM | Not yet verified | Build, deploy and check a real environment |
| AI1–AI5 — responsible AI evidence | Guidance partially present | QA Manual declaration, review, critical evaluation and limitations |

Do not mark any requirement complete without a link to a real check, Xray execution, PR review, report or deployed environment. Submission PDF files live in [`docs/`](https://github.com/Amorim3000/work-wheels/tree/main/docs) **after they are created**.
