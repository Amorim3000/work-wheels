# QA strategy and compliance evidence

The TQS 2026/27 guidelines require evidence of functioning practices, not merely placeholder YAML.

| Practice | Skeleton | Evidence / next step |
| --- | --- | --- |
| PM1–PM4 Jira Scrum, story points, Git traceability, velocity | Pending Jira | Configure the Jira project and align story keys |
| PM5 Xray coverage/import | Pending | Create Xray Tests and import a real execution |
| T1 Cucumber BDD | Pending business features | Add `.feature` and step definitions with the first booking story |
| T2 Unit tests | Initial infrastructure example | `app/backend/src/test` + CI backend job |
| T3 Integration tests | Initial Spring context check | `*IT` via Failsafe; add PostgreSQL/Testcontainers and MQTT adapter tests later |
| T4 E2E | Separate workflow scaffold | Run Playwright against a deployed test environment |
| T5 Load/SLO | Script scaffold | Define thresholds, capture load-test evidence |
| Q1 JaCoCo + SonarQube | JaCoCo configured | SonarQube server/token and dashboard pending |
| Q2 Blocking quality gate | Pending admin/config | Add SonarQube, enforce GitHub required statuses |
| Q3 Vulnerability scanning | CI Trivy job | Verify actual scan evidence and maintain Dependabot |
| Q4 Human code review | Process documented | Require 1 approval via repository ruleset |
| Q5 Contributor guidelines | Configured | `CONTRIBUTING.md` |
| D1 Feature branches and protected main | Branch/PR in use | Admin to enforce protection |
| D2 CI on push/PR | Workflow provisioned | Verify runs and their failure modes |
| D3 Infrastructure-as-code | Local Compose | Separate production deployment definition later |
| D4 Automated CD | Pending | Configure and verify deployment to department VM/cloud |
| AI1–AI5 AI engineering evidence | Partial `AGENTS.md` | QA Manual, review policy and critical analysis needed |

**Do not convert “scaffolded” into “compliant” without an actual successful/failed check and a URL to the evidence.**
