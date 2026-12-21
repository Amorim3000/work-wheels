# Work Wheels: quality manual (v1, Iteration I2)

!!! note "Dated snapshot (v1, 2026-11-25): not the authority"
    **Superseded by the [v2 snapshot of 19 December](quality-manual-v2.md).** This page is kept unchanged because ADRs and older pages link to its sections.

    The current QA Manual is the Google Doc linked from the [information ownership](../development/information-ownership.md) page. This Markdown is the source of the archived checkpoint PDF in `docs/` and is not edited as policy. Current requirement identifiers: [product baseline](../requirements/product-baseline.md).

    **Superseded statements about WW-25 (update 2026-12-01).** This snapshot says WW-25 is not implemented (T1, AI4, sections 6.3 and 6.4). It was implemented after the snapshot: backend in PR #43 and #67 (merged 2026-11-27), screens on branch `WW-25-register-and-edit-vehicles` (in review in PR #79). Current status and evidence: [WW-25 acceptance](ww-25-acceptance.md). The practice ratings are not re-assessed here; that belongs to the QA Manual.


- **Version:** v1 · 2026-11-19 · Jira [WW-55](https://work-wheels-tqs.atlassian.net/browse/WW-55)
- **Team:** Afonso (Team Coordinator, Product Owner), Nuno Costa (QA Engineer), Francisco Correia (DevOps Master). Student numbers: *pending, to be added by each member before the PDF freeze.*
- **Language:** English only.
- **Source of the practice list:** the *TQS26 Quality Manual report (template)* in `docs/`, which enumerates the 34 practices and their level (E = expected, V = valued). The official assignment text of 17/11/2026 was not available to the author; the matrix therefore uses the template IDs and levels. Re-check against the assignment before the freeze.

!!! warning "Reading rule"
    A Jira Test issue, a workflow YAML file, an accepted ADR and an executed test are four different things. A practice without a link to a real artefact is **Not adopted**, however much is planned. Status values are the template's: *Done*, *Partial*, *Not adopted*. Evidence was collected on 2026-11-19 from GitHub and Jira with a non-admin GitHub account, so settings that need admin rights are reported as *not verifiable*, not as absent.

## 1. Practices compliance analysis

| ID | Practice | Level | Status | Evidence / notes | Owner | Missing work |
|---|--------------------|--|--------|----------------------------------------|--------|------------------------------|
| PM1 | Scrum-like management in Jira | E | Partial | [Board 1](https://work-wheels-tqs.atlassian.net/jira/software/projects/WW/boards/1/backlog); sprint I1 closed 2026-11-17 with goal; sprint I2 (17–24 Nov) is still in state *future*, i.e. not started in Jira. | Afonso | Start sprint I2; assign every I2 item to it. |
| PM2 | User stories with points and acceptance criteria | E | Partial | 15 Stories with Given/When/Then ([user-stories](../requirements/user-stories/index.md)). Only [WW-25](https://work-wheels-tqs.atlassian.net/browse/WW-25) has story points (8) and a sprint. Jira ACs of WW-26…WW-35 (5–6 criteria) differ from the 7 in the repository ([story review](story-review.md)). | Afonso | Estimate the other 14 stories; reconcile Jira and repository ACs; pick one source of truth. |
| PM3 | Jira linked to Git | E | Partial | 8 of 37 commits on `origin/main` carry a `WW-` key; branches `WW-19/20/21` follow the rule; Jira development panel shows 2 declined PRs on [WW-20](https://work-wheels-tqs.atlassian.net/browse/WW-20). PR [#23](https://github.com/Amorim3000/work-wheels/pull/23) was titled with WW-51/WW-52. | Francisco | Enforce key in branch, commit and PR title (PR template, optional commit hook). |
| PM4 | Burndown and velocity | E | Not adopted | No report was opened or exported; sprint I1 carried WW-20 over (label `carryover-i1`). | Afonso | Export I1 burndown and velocity from Jira; add at the end of I2. |
| PM5 | Requirements coverage in Xray | E | Partial | 16 Jira `Test` issues linked to the 15 stories ([matrix](../development/traceability.md)). No Test Plan, Test Execution or Test Set exists (JQL on 2026-11-19). No Xray credentials are configured as repository secrets (API list returned 0 secrets). | Nuno | Real import into a Test Execution ([gap G-01](gap-register.md)). |
| T1 | BDD: Gherkin automated with Cucumber | E | Not adopted | Feature files and steps for WW-25 are in PR [#39](https://github.com/Amorim3000/work-wheels/pull/39) (unmerged); 7 scenarios fail with 404 and 1 is pending, because WW-25 is not implemented. Nothing counts until merged and executed. | Nuno | Pass against the real WW-25 implementation. |
| T2 | Unit tests for business logic | E | Partial | One unit test on `main` ([`StatusResponseTest`](https://github.com/Amorim3000/work-wheels/blob/main/app/backend/src/test/java/pt/ua/workwheels/api/StatusResponseTest.java)); the application has no business logic yet. Run in CI job *Backend unit*. | Afonso | Unit tests per business rule (BR IDs) as modules land. |
| T3 | Integration tests, run separately | E | Partial | `ApplicationContextIT` runs in Failsafe, separate from Surefire ([ci.yml](https://github.com/Amorim3000/work-wheels/blob/main/.github/workflows/ci.yml)). No persistence, Testcontainers or MQTT adapter test exists. | Afonso | PostgreSQL Testcontainers (ADR 0003), simulator adapter contract test. |
| T4 | End-to-end tests of the web UI | E | Partial | `app/e2e/tests/skeleton.spec.ts` plus manual workflow `E2E`; the workflow has **zero runs** (`gh run list`). | Francisco | Deploy a test instance; run and keep the report. |
| T5 | SLOs checked by a k6 load test | E | Partial | `app/load/k6-smoke.js` probes only `GET /api/v1/status`; it is an availability probe, not a performance proof. SLOs (agreed 2026-11-25) and a critical-flow script are on `main` since PR [#40](https://github.com/Amorim3000/work-wheels/pull/40); the script has not been executed. | Nuno | SLOs agreed by the PO on 2026-11-25 ([ADR 0017](../architecture/decisions/0017-mvp-scope-extensions-and-quality-targets.md)); run against a deployed booking flow (I3/I4). |
| T6 | Test-driven development | V | Not adopted | No red→green commit history. WW-56 is specification-first, not TDD. | Afonso | Optional. |
| T7 | Pairwise testing | V | Not adopted | None. | Nuno | Optional: booking filters. |
| T8 | Automated accessibility checks | V | Not adopted | None yet. Adoption decided by the PO on 2026-11-25 ([ADR 0017](../architecture/decisions/0017-mvp-scope-extensions-and-quality-targets.md)). | Nuno | Add axe checks to the Playwright tests when the E2E suite exists. |
| T9 | GBFS feed contract test | V | Not adopted | No GBFS feed exists. | Afonso | Only if the feed is built. |
| T10 | Further non-functional tests | V | Not adopted | None. | Nuno | Optional: tenant-isolation and security tests. |
| Q1 | Static analysis and coverage dashboard | E | Partial | JaCoCo report uploaded as CI artifact `jacoco-report`. SonarQube job is a placeholder that only prints a warning ([CI run 43899450915](https://github.com/Amorim3000/work-wheels/actions/runs/43899450915)). | Francisco | Sonar project, token, dashboard link. |
| Q2 | Blocking quality gate on new code | E | Not adopted | The Sonar step is skipped without secrets and is not a required check. | Francisco | Gate on new code, required status check, a failing PR as proof. |
| Q3 | Dependency vulnerability scanning | E | Partial | Trivy filesystem scan (HIGH, CRITICAL) passed in run 43899450915; Dependabot opened PRs [#24–#36](https://github.com/Amorim3000/work-wheels/pulls) (none reviewed or merged; one CI failure on #35). | Francisco | Fix-by policy and triage of the Dependabot PRs. |
| Q4 | Peer code review | E | Not adopted | Policy exists (CONTRIBUTING). PR [#23](https://github.com/Amorim3000/work-wheels/pull/23) was merged with 0 reviews. | Afonso | Required review, recorded in PRs. |
| Q5 | Contributor guidelines | E | Partial | [CONTRIBUTING.md](https://github.com/Amorim3000/work-wheels/blob/main/CONTRIBUTING.md) and [AGENTS.md](https://github.com/Amorim3000/work-wheels/blob/main/AGENTS.md); no coding-style reference (formatter or linter) is adopted. | Afonso | Name the style (for example AOSP Java) and enforce it. |
| Q6 | Container image scanning or added security testing | V | Not adopted | Trivy scans the source tree only, not images. | Francisco | `trivy image` on the backend image. |
| D1 | Feature branches, protected main, merge by PR | E | Partial | Branches and PRs are used. Rulesets list is empty and classic protection returns 404 for this non-admin account: protection is *not verifiable*; #23 merged without review. | Francisco | Admin enables a ruleset: PR, 1 approval, required checks. |
| D2 | CI with quality gate, badge and failure notification | E | Partial | `ci.yml` with 6 jobs, badge in README; success on [WW-54 PR run 44622893926](https://github.com/Amorim3000/work-wheels/actions/runs/44622893926). No gate (see Q2). Docs workflow on `main` failed: [run 44059863899](https://github.com/Amorim3000/work-wheels/actions/runs/44059863899) (cause not confirmed; the Pages API returns 404 for this non-admin account). | Francisco | Gate, notifications, fix Docs workflow. |
| D3 | Infrastructure as code | E | Partial | `app/compose.yml` (local development). No VM deployment file. | Francisco | Deployment compose and provisioning for the VM. |
| D4 | Continuous delivery with representative data | E | Not adopted | No deployment exists. | Francisco | Deploy job with seeded synthetic data. |
| D5 | Separate staging and production | V | Not adopted | None. | Francisco | Optional. |
| D6 | Observability with SLO alerts | V | Not adopted | Only Spring Actuator health; ADR 0008 is a proposal in review. | Francisco | Optional. |
| AI1 | Team AI policy and declaration of AI use | E | Partial | Policy (§6.1) and global declaration (§6.2) are written in this manual; they count only after PR WW-55 is reviewed and merged. | Nuno | Each member completes their rows. |
| AI2 | Versioned agent instructions | E | Partial | [AGENTS.md](https://github.com/Amorim3000/work-wheels/blob/main/AGENTS.md) is versioned. Personal agent settings outside the repository are *not* evidence. | Afonso | Keep AGENTS.md consistent with §3.1 and §5 of this manual. |
| AI3 | AI-assisted code review | E | Not adopted | No PR on `main` has a recorded AI review. First log: [AI log](ai-log.md). | Nuno | Review at least one merged feature PR; record dispositions. |
| AI4 | Specification-driven generation (≥ 2 stories) | E | Not adopted | WW-25 is specified (Gherkin) but unimplemented; no agent PR exists. | Afonso | Two stories implemented from their specification. |
| AI5 | Critical analysis of AI's contribution | E | Not adopted | Method defined in §6.6; no data yet. | Nuno | Fill the measures at I3 and I5. |
| AI6 | Coordination of several agents | V | Not adopted | Concurrent agent sessions exist locally but roles and handoffs are not documented. | Nuno | Optional. |
| AI7 | Agents in the CI pipeline | V | Not adopted | None. | Francisco | Optional. |

Totals (2026-11-19): **Done 0 · Partial 16 · Not adopted 18** out of 34. This is the honest baseline of the walking-skeleton phase; do not read *Partial* as compliance.

## 2. Project management

### 2.1 Assigned roles

| Role | Team member |
|---|---|
| Team Coordinator | Afonso |
| Product Owner | Afonso |
| QA Engineer | Nuno Costa |
| DevOps Master | Francisco Correia |

Source: README. The Jira display names (Afonso Amorim, Nuno Carvalho Costa) and the README names differ; the team must confirm the legal names for the cover page.

### 2.2 Backlog grooming and progress monitoring

Jira project `WW` (Scrum board 1) is the backlog; GitHub issues #6–#20 mirror it. Epics: Organization (WW-12), Fleet and telemetry (WW-16), Booking (WW-17), Maintenance (WW-18). A story is *ready* when it has points, a sprint and Given/When/Then criteria that a tester can run without the author; it is *accepted* by the Product Owner when the Definition of Done (§4.1) holds. Branches are `WW-<key>-short-name`; commits and PR titles carry the key. Burndown and velocity are read from Jira reports at the end of each sprint (PM4 is open, see matrix).

### 2.3 Requirements coverage tracking

Each story has one or more Xray `Test` issues ([matrix](../development/traceability.md)). Tests become *evidence* only through a Test Execution created by importing CI results (§5.3). Stories without any Test: none (15/15 have at least one), but 0/15 have an execution. Test identity convention for imports: Cucumber scenarios carry the tag `@TEST_<Xray Test key>` (for example `@TEST_WW-60`), the form shown in the Xray Cloud REST v2 sample; matching rules are confirmed at the first real import.

## 3. Code quality management

### 3.1 Guidelines for contributors

Java 21, Spring Boot 4, constructor injection, explicit module APIs, domain code free of Spring/JPA/MQTT classes, injected `Clock` for time (see [CONTRIBUTING](https://github.com/Amorim3000/work-wheels/blob/main/CONTRIBUTING.md)). Synthetic test data only; no secrets in the repository. These rules must match `AGENTS.md`; the QA Engineer re-reads both whenever either changes. A formatter or style reference is *not yet adopted* (Q5).

### 3.2 Code review practice

Every change reaches `main` through a PR with at least one approval from a person who did not write it. Checklist: Jira scope; ADRs respected; acceptance criteria independently testable; tests added; no secret or cross-tenant leak; CI green on the final SHA; AI use declared. AI-assisted review (Codex or Claude Code) runs on the PR diff; each significant finding is written in the [AI log](ai-log.md) with the reviewer's decision (accept, reject, false positive) and reason. An AI tool never approves or merges. *Current state:* PR #23 shows no review; this practice is not yet in force.

### 3.3 Static analysis and quality gates

Planned: SonarQube with JaCoCo; gate on new code (coverage ≥ 80 %, no new bug or vulnerability, duplication ≤ 3 %), thresholds to be confirmed by the team. **Not active:** no Sonar project, token or required check exists, so no merge has been blocked by a gate. Do not claim Q1 or Q2 until a failing PR is shown blocked.

### 3.4 Other rules in code inspection

**Security.** Trivy filesystem and SBOM scans (HIGH, CRITICAL, including findings without a fix) run on every push; Dependabot proposes updates weekly. Triage owner: DevOps Master; HIGH or CRITICAL findings are fixed or formally accepted before the next merge. Image scanning is not adopted (Q6). **Accessibility:** axe checks in Playwright decided (ADR 0017), not yet implemented (T8). **Regulatory compliance:** not applicable to the course scope; personal data is synthetic.

## 4. Continuous delivery pipeline (CI/CD) and observability

### 4.1 Development workflow

#### Coding workflow

GitHub flow: branch from `main` named after the Jira key, small commits, PR, review, merge by a human. Branch protection must be enabled by a repository admin (D1 open). AI is allowed to draft code, tests and documents under §6; the author remains responsible and the PR states the tool used.

#### Definition of done

A story is done when all of the following have real evidence linked in the PR:

1. Jira key in branch, commits and PR; story has points and sprint.
2. Acceptance criteria in Given/When/Then, each mapped to a Gherkin scenario or a named test.
3. Unit tests for each business rule; integration tests for adapters (persistence, MQTT, API).
4. Cucumber results imported into an Xray Test Execution linked to the story (never hand-edited).
5. CI green on the final SHA, including security scan; quality gate green once Q2 exists.
6. One human approval; AI review findings triaged in the AI log.
7. Documentation updated (MkDocs strict passes); no secret; tenant isolation tested where data is tenant-owned.
8. Not-yet-met criteria stay visible as failing or pending, never deleted.

### 4.2 CI/CD pipeline and tools

`.github/workflows/ci.yml` (push to `main`, `WW-*`, `chore/**`; PR to `main`): *Backend unit* (Maven test), *Backend integration* (`clean verify`: Surefire, Failsafe, JaCoCo, JUnit artifacts), *Frontend build*, *MkDocs strict*, *Security scan* (Trivy), *SonarQube (pending configuration)*. Other workflows: `docs-deploy.yml` (Pages), `e2e.yml` (manual), `load-test.yml` (manual), `xray-import.yml` (manual). Failures reach the author through the default GitHub notification; no chat or e-mail integration is configured. Continuous delivery is **not implemented** (D3, D4).

### 4.3 System observability

Not implemented. Actuator health only. SLOs are agreed but unmeasured (§5.4) and alerts are planned after deployment.

### 4.4 Artifacts repository

Not used. JUnit and JaCoCo reports are retained 14 days as CI artifacts.

## 5. Continuous testing

### 5.1 Overall testing strategy and test development practice

| Level | Tool | Runs | Gates |
|---|---|---|---|
| Unit (open box) | JUnit 5, Surefire | every push | CI job *Backend unit* |
| Integration | Failsafe, Spring context, Testcontainers (planned) | every push | CI job *Backend integration* |
| Acceptance (closed box) | Cucumber JUnit Platform, tags `@TEST_<key>` | every push in the Failsafe run; scenarios of unimplemented stories carry `@wip` and are excluded (reported skipped, never passed) | the `@wip` scenarios do not gate until WW-25 lands |
| End to end | Playwright | manual, before release | not required per build |
| Performance | k6 | manual, against a deployed flow | I3/I4 |
| Security | Trivy, Dependabot | every push | CI job *Security scan* |

Specification first: Gherkin scenarios are written from the story before implementation; a scenario that cannot pass yet is reported as *pending* or *failing* and never faked. Test results gate the pipeline only for jobs that exist in `ci.yml`; Sonar and Xray gates do not exist yet.

Baseline run (2026-11-19, `mvn -B clean verify` on `origin/main`): 1 unit test and 1 integration test passed, `BUILD SUCCESS` (details in [recorded runs](gap-register.md#recorded-runs)).

### 5.2 Developer-facing tests (unit, integration, API)

Each business rule gets unit tests including boundary values and carries a rule ID (BR) in the test name. Integration tests cover persistence with Testcontainers on the production PostgreSQL image, the simulator adapter behind its port (contract tests, ADR 0006), the payment sandbox and the REST API. Integration tests are `*IT` classes run by Failsafe in the `verify` phase, kept apart from Surefire unit tests. TDD is not adopted.

### 5.3 Acceptance testing

Every P0 story has Gherkin scenarios written by the QA Engineer with the Product Owner before implementation and automated with Cucumber (JUnit Platform) over the real HTTP API of the Spring context. Web UI automation (Playwright) is separate and not wired to Cucumber. **Xray link:** each Xray Test is the stable identifier (for WW-25: atomic Tests WW-60…WW-66 split from WW-40); scenarios carry `@TEST_WW-60` and so on; the CI job produces Cucumber JSON, and `POST /import/execution/cucumber` creates the Test Execution. The generic JUnit endpoint is *not* used because it creates new Test issues for unmapped test cases. **Blocker (2026-11-19):** no Xray Cloud API key exists in the repository secrets, the Atlassian MCP has no tool to create one, and the GitHub account lacks admin rights to add secrets, so no import has been executed ([G-01](gap-register.md)).

### 5.4 Non-functional testing

SLOs were agreed by the Product Owner on 2026-11-25 with SLO2 at 300 ms and SLO8 measured in screens ([ADR 0017](../architecture/decisions/0017-mvp-scope-extensions-and-quality-targets.md)); none is measured yet. Status smoke test of `/api/v1/status` is an availability probe only and is not evidence of booking performance. No k6 run against a business flow exists.

### 5.5 Other test techniques

Not adopted (T7, T9). Tenant-isolation tests with two organizations are required by ADR 0002 and are open.

### 5.6 Exploratory testing

Not adopted. Planned: one 45-minute charter per iteration against the deployed instance; findings become Jira bugs or Gherkin scenarios.

## 6. AI and agents in quality engineering

### 6.1 Team policy for the use of AI

1. AI assistants may draft production code, tests, documentation and reviews. The author remains the owner, understands the change and answers for it.
2. Never send secrets, credentials, personal data or non-synthetic records to a tool. Never commit them.
3. Output is verified independently: run the tests, reproduce the command, open the link. A claim in documentation needs a link or a command that produced it.
4. AI never approves, merges or deploys. Every merge needs a human approval from someone else than the author.
5. Do not weaken or delete a test to make code pass; do not create mocks that make absent behavior pass.
6. Declare AI use in the PR description and keep the global declaration (§6.2) up to date.
7. Newcomer advice: give the agent the Jira key, the acceptance criteria and `AGENTS.md`; review the diff line by line; ask a second tool for an independent review of risky changes.

### 6.2 Declaration of AI use

One declaration for the whole project. Rows for tools used by other members are **pending** and must be completed by them; the author declares only what he or she did.

| Tool or agent (and model) | Used for | How the output was verified |
|------------------|---------------------|----------------------------|
| Claude Code, model Sonnet 5.5 (this QA work, 2026-11-19) | Collecting evidence from Jira and GitHub; drafting this manual, the story review, the gap register, Cucumber feature files and k6 script | Every fact was re-obtained with a command or Jira query recorded in the documents; builds run in Docker (`mvn verify`, `mkdocs --strict`); human review through PR |
| Codex CLI (independent reviewer; model as reported by the CLI) | Second-opinion review of the three QA branches | Findings pasted unedited into the [AI log](ai-log.md); each decided by a person |
| Claude Code in earlier project work (the commit "inicial Claude setup" shows AI tooling was set up; its scope is not documented) | *Pending: each member declares scope* | *Pending* |
| Other assistants (chat, IDE completion) | *Pending: each member declares* | *Pending* |

### 6.3 Agent instructions and coordination

`AGENTS.md` (repository root) fixes boundaries (Java 21, Spring Boot 4, modular monolith, no domain dependency on frameworks), commands (`mvn -B clean verify`, `npm run build`, `mkdocs build --strict`), the rule not to invent implemented features, synthetic data only, one Jira story per feature, evidence in PRs and no autonomous merge. The QA Engineer maintains consistency between it and this manual at every manual revision. Several sessions worked in parallel during I2: documentation and architecture (WW-53/54), functional implementation (WW-25, not located), and QA (WW-55/56/57). Handoffs happened through written messages and PRs on disjoint files; the human checkpoint is PR approval.

### 6.4 Specification-driven generation

| Story | Specification | Agent PR | Human review | Corrections |
|---|---|---|---|---|
| WW-25 (US05) | [us05.md](../requirements/user-stories/us05.md), Jira ACs 1–7, Gherkin in PR [#39](https://github.com/Amorim3000/work-wheels/pull/39) | none yet (implementation absent) | pending | The type enum and required attributes are not defined by the PO; Jira and repository AC numbering differ ([story review](story-review.md)) |

AI4 requires two stories; 0 are complete.

### 6.5 Agents in the CI pipeline

Not adopted. If adopted later, agents may summarize PRs or triage failures; they can never approve or merge, because merges require a human approval enforced by repository rules.

### 6.6 Critical analysis of AI's contribution

**Measurement method (reproducible).**

| Measure | Definition | Source |
|---|---|---|
| M1 AI share of merged changes | Merged PRs declaring AI use ÷ merged PRs | PR template "AI" field; `gh pr list --state merged` |
| M2 AI-attributed commits | Commits with a `Co-Authored-By` AI trailer ÷ commits | `git log --format=%B` |
| M3 Review yield | Findings accepted, rejected, false positive ÷ findings | [AI log](ai-log.md) |
| M4 Rework | Fix commits on the same files within 7 days of an AI-flagged PR | `git log --follow` |
| M5 Gate failures | First-attempt CI or gate failures on AI-flagged PRs | `gh run list` |

**Baseline (2026-11-19).** `origin/main` has 37 commits, 0 with an AI trailer, and one commit titled "inicial Claude setup"; therefore M2 is 0 % although AI use is evident. The earlier work cannot be quantified retroactively; from this manual on, trailers and the PR field are mandatory. M1, M4 and M5 are *not measured*. M3: see the log, where all decisions are currently *pending the human reviewer*.

**Observed weaknesses so far (examples, all checkable).** Jira acceptance criteria of 10 of 15 stories (WW-26…WW-35) differ from the repository text; the Jira stories point to a closed PR branch as "canonical specification"; a status-only smoke test could be mistaken for performance evidence; PR #23 merged with no recorded review. These are failure modes of confident claims without evidence, which the policy targets.

**What the team would do differently.** To be completed at the end of the project from the measures above.
