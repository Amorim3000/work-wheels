# Work Wheels: quality manual (v2, I5)

!!! note "Dated snapshot (v2, 2026-12-19): not the authority"
    The current QA Manual is the [Google Doc](https://docs.google.com/document/d/1pk6avKXwXixY2oFsnq31O88akmcvGH-KMkrFohSYmrk/edit), also linked from the [information ownership](../development/information-ownership.md) page. This page is a one-way Markdown export of that document on 19 December 2026 (corrected on 21 December 2026 in §6.4 and the open items, after the review of #176), made for search and review in the repository; the matching PDF is [`docs/TQS26-Quality-Manual-v2.pdf`](https://github.com/Amorim3000/work-wheels/blob/main/docs/TQS26-Quality-Manual-v2.pdf). Do not edit it as policy: change the Google Doc and export again. The [v1 snapshot](quality-manual.md) of 25 November stays unchanged because ADRs and older pages link to its sections.

*Afonso Santos, Nuno Costa, Francisco Correia*

v2026-12-19

Final quality manual for I5, condensed edition, 19 December 2026. Evidence cutoff: main 0c882952 and CI run 50416454100, 19 December 2026. This edition shortens the I3 manual of 27 November and its I4 Appendix C and brings them in line with the repository. QA re-rated the practice matrix on 17 December and updated its evidence and T7 on 19 December. No waiver, story acceptance or SLO compliance is implied.

## 1. Practices compliance analysis

The matrix covers the 34 practices in Section 5 of the TQS Project Assignment Guidelines (v2026-11-24). The Engineering Master Plan (27 November 2026, decisions D01 to D26) sets the target strategy. Appendix A maps each decision to this manual.

**Who owns what.** This Google Doc is the authority for quality strategy, rationale and objectives. The Product Specification and the ADRs own product rules and SLOs. The repository owns operational rules: CONTRIBUTING.md (workflow and Definition of Done), AGENTS.md (agent constraints), CLAUDE.md (Claude Code adapter), the Spec Kit constitution, the Makefile and tool configuration. Jira owns backlog, estimates and acceptance. Xray owns Tests and execution results. GitHub Actions owns run results, GitHub rulesets own merge controls, Sonar owns quality measures, GHCR owns image digests and the monitoring tools own runtime measures. The repository keeps one dated Markdown snapshot of the v1 manual (doc/content/qa/quality-manual.md) as the source of the archived PDF. It is not policy. The PDFs in docs/ are frozen snapshots.

**Roles in the evidence.** QA owns the dated compliance assessment. The Product Owner owns acceptance. DevOps owns operational controls. A policy changes only through an approved decision. Implementation documentation changes in the same PR as the code. Evidence is refreshed at each checkpoint.

Sources: [Product Specification](https://docs.google.com/document/d/18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk/edit), [repository](https://github.com/Amorim3000/work-wheels), [CONTRIBUTING.md](https://github.com/Amorim3000/work-wheels/blob/main/CONTRIBUTING.md), [AGENTS.md](https://github.com/Amorim3000/work-wheels/blob/main/AGENTS.md), [constitution](https://github.com/Amorim3000/work-wheels/blob/main/.specify/memory/constitution.md), [CI workflow](https://github.com/Amorim3000/work-wheels/blob/main/.github/workflows/ci.yml), [Jira backlog](https://work-wheels-tqs.atlassian.net/jira/software/projects/WW/boards/1/backlog), [Sonar](https://sonarcloud.io/project/overview?id=Amorim3000_work-wheels), [GitHub Actions](https://github.com/Amorim3000/work-wheels/actions), [snapshots](https://github.com/Amorim3000/work-wheels/tree/main/docs).

**Levels.** E (Expected) is required by the end of the project. V (Valued) shows higher maturity.

**Status.** Done means the full course requirement is shown by traceable evidence. Partial means a policy or implementation exists but a required condition is unverified or unmet. Not adopted means no qualifying run was verified. Status follows the full requirement, not the number of tools installed.

Evidence checkpoint: 19 December 2026, main 0c882952, [CI run 50416454100](https://github.com/Amorim3000/work-wheels/actions/runs/50416454100) green. That run executed 4492 backend tests (1302 unit, 3190 integration) and 541 Cucumber scenarios, with line coverage of 96.3% and branch coverage of 86.6%. Appendix C keeps the I4 audit. Appendix D holds the I5 evidence.

| **ID** | **Practice** | **Level** | **Status** | **Evidence/Notes** |
|---|---|---|---|---|
| PM1 | Scrum-like management in Jira | E | Done | Sprints I3 to I5 in Jira. I5 runs from 16 to 22 December. |
| PM2 | User stories with points and acceptance criteria | E | Partial | 26 stories, only WW-25 estimated (8 points). Planning Poker not evidenced. |
| PM3 | Jira linked to Git | E | Partial | Branches and PR titles carry the WW key. Jira development panel not checked. |
| PM4 | Burndown and velocity | E | Not adopted | With one estimated story, burndown and velocity carry no meaning. |
| PM5 | Requirements coverage in Xray | E | Partial | 162 Tests in Plans WW-100, WW-129 and WW-130. Executions WW-178, WW-193 and WW-245 (18 December). 101 Test keys have a scenario on main. Per-Test readback pending. |
| T1 | BDD: Gherkin scenarios automated with Cucumber | E | Done | 541 scenarios in 20 feature files pass in run 50416454100. Each carries one Test key, checked by xray-preflight.py. |
| T2 | Unit tests for business logic | E | Done | 1302 Surefire tests with a Docker-free guard. Line coverage 96.3%, branch 86.6% (run 50416454100). |
| T3 | Integration tests, run separately | E | Done | 3190 Failsafe tests with Testcontainers PostgreSQL and MQTT, in their own phase and report (run 50416454100). |
| T4 | End-to-end tests of the web UI | E | Done | 30 Playwright specs. Risk-based selection on PRs. Last weekly run on main passed on 14 December (run 49371853922). |
| T5 | SLOs checked by a k6 load test | E | Partial | k6 scripts for booking and dashboards (PR #142). load-test.yml has never run. No SLO pass. |
| T6 | Test-driven development | V | Not adopted | No verified RED and GREEN commit pair on main. |
| T7 | Pairwise testing | V | Done | 8 PICT models on main. BookingPictApiIT (6 tests) and AvailabilityPictTest (337 cases) pass in run 50416454100. |
| T8 | Automated accessibility checks | V | Done (automated part) | axe-core in 16 Playwright specs that run in CI. Manual WCAG checks not evidenced. |
| T9 | GBFS feed contract test | V | Not adopted | GBFS feed outside the MVP. |
| T10 | Further non-functional tests | V | Not adopted | No stress, soak or load regression run. |
| Q1 | Static analysis and coverage dashboard | E | Done | Sonar analysis on every run. Gate PASSED in run 50416454100 (19 December). |
| Q2 | Blocking quality gate on new code | E | Done | The ruleset requires the SonarQube quality gate. A red gate blocked #112 on 17 December. |
| Q3 | Dependency vulnerability scanning | E | Done | Trivy FS and Maven SBOM in a required job. Dependabot for 8 ecosystems. |
| Q4 | Peer code review | E | Done (from 1 December) | 67 of 67 PRs merged into main since 1 December (17 from Dependabot) approved by a non-author. 21 earlier PRs had no review. |
| Q5 | Contributor guidelines | E | Done | CONTRIBUTING.md, AGENTS.md and working make format, lint and verify targets. |
| Q6 | Container image scanning or added security testing | V | Done | image-scan.yml weekly and on PRs. The scheduled run of 14 December failed and needs follow-up. |
| D1 | Feature branches, protected main, merge by pull request | E | Done | PR only, one approval, stale reviews dismissed, threads resolved, five required checks. |
| D2 | CI with quality gate, badge and failure notification | E | Done | Fail-closed aggregate gate with a self-test job, badge in README. Author notification not verified. |
| D3 | Infrastructure as code | E | Partial | compose.yml, deploy and monitoring overlays, deploy scripts. Never applied to a VM. |
| D4 | Continuous delivery with representative data | E | Partial | delivery.yml is wired but the job was skipped on every main run, including 50416454100. No GHCR image (WW-131). |
| D5 | Separate staging and production | V | Not adopted | promote.yml exists. No staging or demo environment. |
| D6 | Observability with SLO alerts | V | Partial | Monitoring overlay with 4 alerts tested by promtool. Not deployed, no alert demonstration. |
| AI1 | Team AI policy and declaration of AI use | E | Partial | AI log and PR template. 46 of 50 human PRs since 1 December declare AI use. Per-member confirmation missing. |
| AI2 | Versioned agent instructions | E | Done | AGENTS.md, CLAUDE.md, constitution, 5 QA skills and the handoff contract, used in real specs. |
| AI3 | AI-assisted code review | E | Partial | Independent reviews in the AI log. Not every functional PR has one, and some dispositions are pending. |
| AI4 | Specification-driven generation (≥ 2 stories) | E | Partial | Full spec, test design and handoff chains for WW-105, WW-117, WW-22 and WW-23. No story accepted yet. |
| AI5 | Critical analysis of AI's contribution | E | Partial | AI log: 179 findings, 87 true, 4 false positives, 10 AI errors caught, 51 pending. No matched comparison. |
| AI6 | Coordination of several agents | V | Partial | Separate implementer and test-design roles, worktrees, handoff contract. No repeatable run record. |
| AI7 | Agents in the CI pipeline | V | Not adopted | No AI workflow in CI. |

**Advanced portfolio.** These methods extend the 34 practices and are applied inside real stories, mainly Fleet Telemetry and Booking/Quotas (D06, D19, D26).

| **Practice** | **Status on 19 December** |
|---|---|
| Architecture as rules (ArchUnit) | On main. |
| Quality Passport | On main, published by every CI run. |
| Xray preflight | On main. |
| Testcontainers PostgreSQL and MQTT | On main. |
| Row-level security for tenant isolation | On main (V7, V16). |
| axe-core accessibility scans | On main, 16 specs. |
| Playwright test agents | Used once, in EXP-I3-WW25-01. |
| Chartered exploratory sessions | On main, two more merged in #156. |
| Monitoring overlay with rule tests | On main, not deployed. |
| PIT and jqwik | On main since #123. jqwik properties in 6 test classes run in CI. PIT is configured in the backend build, not run in CI. |
| PICT; Schemathesis, TLA+, ZAP | PICT on main and run in CI (T7). Schemathesis, TLA+ and ZAP planned, not built. |
| REST Assured, Awaitility, agent benchmark, CI agents, Cosign, OpenTelemetry | Not used. |

## 2. Project management

### 2.1 Assigned roles

| **Role** | **Team member** |
|---|---|
| Team Coordinator | Afonso Santos |
| Product Owner | Afonso Santos |
| QA Engineer | Nuno Costa |
| DevOps Master | Francisco Correia |

Every member develops and reviews. The Coordinator manages capacity and blockers. The Product Owner approves scope and accepts increments. QA verifies traceability, reviews and evidence. DevOps keeps CI, delivery and controls reproducible. Humans stay accountable even when agents do the work.

### 2.2 Backlog grooming and progress monitoring

The team follows a light version of [Scrum](https://scrumguides.org/scrum-guide.html) with weekly iterations. Jira is the single source of planned work. GitHub, Xray and monitoring supply the evidence.

**Planning.** The Product Owner orders the [Jira board](https://work-wheels-tqs.atlassian.net/jira/software/projects/WW/boards/1) by value, dependency and risk. Epics hold capabilities, Stories hold user value, Tasks hold engineering work and Bugs hold defects. A story is ready when it meets [INVEST](https://agilealliance.org/glossary/invest/) and has an actor, a goal, measurable criteria, known dependencies and an estimate. Core stories also have proposed Gherkin. The three developers estimate with Fibonacci Planning Poker. AI may support the discussion but never replaces the team's agreement.

**Execution.** The team reviews the sprint daily, flags blockers in Jira with a reason and an owner, and finishes started work first. Scope changes need the Product Owner. The Jira key goes in the branch, commits and PR title. Merge, Xray verification and acceptance are separate events.

![](img/quality-manual-v2/figure-01.png)

*Figure 1. Jira story lifecycle and quality checkpoints.*

To Do means ready. In Progress means implementation and checks. In Review covers independent review, CI and integrated validation. Done means the Product Owner accepted every mandatory criterion with real Xray evidence (D07). A merged PR alone never makes a story Done.

**Monitoring.** The team checks the burndown daily and the velocity and sprint reports at weekly close. Velocity forecasts team capacity, never individual performance. On 19 December only WW-25 had an estimate, so burndown and velocity were not meaningful in I3 to I5. Jira then held 26 stories: 5 Done, 12 In Review, 5 In Progress and 4 To Do. QA checks Xray, Sonar and CI against the exact revision. Runtime quality is checked against the SLOs in Section 4.3. Each weekly review shows accepted work and agrees at least one process improvement. Reports are kept with their dates and never rebuilt afterwards.

### 2.3 Requirements coverage tracking

Core stories follow Specification-Driven Development and BDD. Jira holds the approved requirements, GitHub holds specifications and tests, and Xray records coverage and execution.

**Traceability.** The Product Owner and QA approve measurable criteria with stable identifiers. Every testable criterion maps to an Xray Test and an executable scenario. A story link is not the same as criterion-level coverage.

**Spec-driven workflow (D01, D05, D16).** Business features use GitHub Spec Kit (Specify, Plan, Tasks) before implementation. A minor fix uses a short plan. Humans approve the specification and plan before implementation, and agents then work inside that scope. Critical features need test design by someone other than the implementer, and QA approves their oracles and negative cases.

![](img/quality-manual-v2/figure-02.png)

*Figure 2. Agent-driven requirements traceability.*

**Automated reporting.** CI runs Cucumber and publishes the JSON report even when tests fail. A person starts the import (xray-import.yml) after a green main run. Before any import, xray-preflight.py checks that the source is a successful push run on main and that every scenario has exactly one @TEST_ key and at least one @REQ_ key. It never calls the network, and any doubt stops the import. The real report, failures included, goes to Xray Cloud and the execution is attached to the iteration Test Plan. A missing or failed import is reported and never turned into a pass. Executions so far: WW-102, WW-178 and WW-193.

**Acceptance rule (D07).** Intermediate PRs may merge after their checks and approval. A story is accepted only when its mandatory tests pass on the integrated revision and are imported into Xray.

| **Indicator** | **Measure** | **Target** |
|---|---|---|
| Story coverage | Stories with linked Tests over in-scope stories | 100% before implementation |
| Criteria coverage | Testable criteria with mapped Tests over in-scope criteria | 100% before implementation |
| Verified story coverage | Stories with all mandatory criteria passing over in-scope stories | 100% of release scope |

Checkpoint (19 December): Jira holds 162 Tests. 101 Test keys have a scenario on main. The owner verified 14 PASS in WW-178 on 13 December. The per-Test readback of WW-193 is pending. Execution WW-245 was imported on 18 December (import run 50332295195). This is partial traceability, not acceptance.

## 3. Code quality management

### 3.1 Guidelines for contributors

The same standards apply to human and AI code. D08 adopts executable standards, with one normalisation commit kept apart from functional changes.

| **Component** | **Standard** | **Enforcement** |
|---|---|---|
| Java and Spring Boot | [AOSP Java style](https://source.android.com/docs/setup/contribute/code-style), explicit imports | Spotless, Google Java Format (AOSP) |
| TypeScript and React | [Strict mode](https://www.typescriptlang.org/tsconfig/#strict), typed props and contracts | ESLint, Prettier |
| Python simulator | PEP 8 | Ruff |
| SQL and Flyway | Versioned migrations, never edit an applied one | Flyway validate, migration tests |
| Configuration | Consistent indentation and line endings | EditorConfig |
| Architecture | Approved ADRs, public module APIs, no cycles | ArchUnit |

**Principles.** Keep it simple (KISS, YAGNI) and build the smallest solution that meets the approved specification. Respect the [ADRs](https://github.com/Amorim3000/work-wheels/tree/main/doc/content/architecture/decisions) and module APIs. Keep domain code free of Spring, JPA and MQTT, and use an injected Clock for time rules. Preserve tenant isolation, transaction boundaries and the HTTP and MQTT contracts. ArchUnit enforces these rules, and new rules are added when an ADR creates a checkable constraint.

**Contributors and agents.** Before editing, read the approved specification, the relevant ADRs and the local instructions. Reuse existing patterns, keep changes inside the story and justify new dependencies. Never weaken tests, disable checks, commit secrets or invent results. Report unverified work as unverified.

| **Command** | **Purpose** |
|---|---|
| make format | Apply the formatters. |
| make lint | Check formatting and lint without changing files. |
| make test | Backend unit tests. make integration runs Maven verify with Cucumber. |
| make verify | Lint, one backend verify (unit and integration), frontend build and tests, simulator tests, script tests, promtool rule tests and the strict docs build. |

The Makefile is the shared contract for humans, agents and CI (D08, D12). CI fails on violations and never fixes them silently. The main folders are app/backend, app/frontend, app/simulator, app/e2e, app/load, app/deploy, app/monitoring, specs (approved specifications and handoffs), qa (skills, handoff contract, exploratory sessions) and doc (ADRs and documentation).

### 3.2 Code review practice

**Policy (D09).** Every PR needs approval from a teammate who is not the author. Every functional PR also gets an independent AI review. Specialists are chosen by risk: authorisation, tenant isolation, booking, billing, telemetry and quality controls. A human approval never replaces a green gate.

**Workflow.** The author checks scope, diff, tests and the PR template. CI and AI review run in parallel. A teammate inspects the final revision and decides every material finding. Agents may fix findings inside the approved plan (D11). Changes of scope, architecture or risk go to a human.

![](img/quality-manual-v2/figure-03.png)

*Figure 3. Pull request review and approval workflow.*

**AI review tools.** Claude Code and Codex act as independent reviewers. They use the team's versioned qa-review and review-comment skills. The reviewer sees the specification, the diff, the ADRs and the tests, not only the implementer's summary. External plugins such as Anthropic's Code Review or Trail of Bits' Differential Review are optional and used by risk.

**Checklist** (same for humans and agents, kept in CONTRIBUTING.md): requirements and traceability, correctness and architecture, maintainability and performance, security (authentication, authorisation, tenant isolation, input, secrets), and tests and evidence (meaningful assertions, negative cases, final-revision CI, AI declaration).

**Findings.** Comments follow [Conventional Comments](https://conventionalcomments.org/). A material finding records severity, category, file and line, evidence, proposed fix and how to verify it. A human records the decision: pending, accepted, rejected or false positive. The resolution is tracked apart: open, fixed, deferred or closed. Blocking findings are fixed and verified before merge. Deferrals need an owner and a Jira issue. Pending is not approval.

| **Indicator** | **Target** |
|---|---|
| Independent human approval | 100% of merged PRs |
| AI-assisted review | 100% of merged functional PRs |
| Human assessment of AI findings | 100% before merge |
| Unresolved blocking findings at merge | 0 |

Checkpoint (19 December): all 67 PRs merged into main since 1 December (17 from Dependabot) were approved by someone other than the author. The 21 PRs merged from 10 to 27 November had no review. That history stays recorded.

### 3.3 Static analysis and quality gates

The quality model follows [ISO/IEC 25010:2023](https://www.iso.org/standard/78176.html), with security and reliability first. Google's [coverage guidance](https://testing.googleblog.com/2020/08/code-coverage-best-practices.html) calls 60% acceptable, 75% commendable and 90% exemplary. [Inozemtseva and Holmes (2014)](https://doi.org/10.1145/2568225.2568271) found that coverage alone is a weak signal of test quality. Coverage is therefore combined with review, behavioural tests and mutation analysis.

**Quality gate (D10).** The gate ww-new-code in SonarQube Cloud applies to new code, with these conditions:

| **New-code metric** | **Threshold** |
|---|---|
| Security, reliability and maintainability ratings | A |
| Security hotspots reviewed | 100% |
| Coverage | 80% or more |
| Duplicated lines | 3% or less |
| New issues | 0 |

An A rating reflects what Sonar detects, not the absence of defects. Each hotspot is assessed and either justified or fixed. Sonar may skip coverage for changes under 20 lines, so reviewers inspect those tests by hand. DevOps checks the live gate against this policy and records the permalink, SHA and values.

| **Metric** | **Target** |
|---|---|
| Sonar coverage | New code 80% (gate), overall 80% (goal) |
| Line coverage | Critical Java modules 90% |
| Branch coverage | Critical Java modules 85% |
| Mutation score (PIT) | Critical Java modules 80% (initial goal) |
| Verified criteria coverage | 100% for accepted scope |

Critical modules are booking consistency, authorisation, tenant isolation, billing and telemetry validation. Their targets are team goals, not extra Sonar conditions. [Just et al. (2014)](https://homes.cs.washington.edu/~mernst/pubs/mutation-effectiveness-fse2014-abstract.html) found that killing mutants correlates with finding real faults. A surviving mutant is investigated rather than assumed to be a defect. PIT is configured on the booking branch (WW-30, open) and is not yet part of main CI. On main, line coverage is 95.5%, branch coverage 86.9% and instruction coverage 95.8% (run 50099512730).

**Integrity.** Changes to thresholds, exclusions, suppressions or tests need a technical reason and independent human review. Agents may not weaken these controls to pass. Each iteration, QA and DevOps compare quality with the previous checkpoint, and significant regressions become Jira tasks.

### 3.4 Other rules in code inspection

**Security**

Selected Level 1 and 2 controls of [OWASP ASVS 5.0.0](https://asvs.owasp.org/) are checked by review or test. Tokens are validated through Authentik and OIDC, and authorisation is server-side and default-deny. HTTP and MQTT payloads are validated. Booking and billing invariants are tested, including concurrent operations. Credentials, broker access and sensitive logs are protected.

| **Tool** | **Scope** | **When** |
|---|---|---|
| SonarCloud (SAST) | Source, vulnerabilities, hotspots | Every PR |
| Trivy (SCA) | Manifests, lockfiles, Maven SBOM | Every build |
| Trivy (image, secrets, config) | Images, credentials, Dockerfiles | Image builds and PRs |
| Dependabot | Dependency and Actions updates | Continuously |
| ZAP | Runtime HTTP | Planned for release, not run yet |

| **Severity** | **Policy** |
|---|---|
| Critical | Confirmed applicable findings block merge and release |
| High | Blocks by default. Only an approved, time-limited exception changes this |
| Medium | Prioritised by exposure and impact |
| Low | Fixed when useful or tracked |

Security acceptance: zero unresolved Critical or blocking High findings, zero exposed credentials (compromised secrets are rotated), and all hotspots reviewed. An exception records scope, revision, reason, compensating control, owner, expiry and human approval. A missing upstream fix is not enough reason.

**Accessibility**

The target is [WCAG 2.2 AA](https://www.w3.org/TR/WCAG22/), with attention to contrast (1.4.3, 1.4.11), keyboard use (2.1.1), visible focus (2.4.7, 2.4.11), labels (3.3.2) and name, role and value (4.1.2). axe-core runs with Playwright on authentication, search, booking and management screens, including errors and dialogs. People check keyboard, zoom and screen readers with [Accessibility Insights](https://accessibilityinsights.io/docs/web/overview/) and NVDA or Orca. Release needs no unresolved critical or serious axe finding. This is a target, not a conformance claim.

**Compliance with GDPR**

Following [GDPR Articles 5, 25 and 32](https://eur-lex.europa.eu/eli/reg/2016/679/oj), every environment uses synthetic data. Personal and location data are kept to what is needed and restricted by role and organisation. Secrets stay out of Git and out of AI prompts, and logs hold no tokens.

**Supply chain and licences**

Each release gets a CycloneDX SBOM from Trivy. New dependencies are checked against [SPDX](https://spdx.org/licenses/) licences. Dependencies, scanners and CI actions are pinned and updated through reviewed PRs.

**Academic integrity**

The team verifies all work, AI output included, and declares AI use in Section 6. The course-wide AI rules from the first lecture also apply.

## 4. Continuous delivery pipeline (CI/CD) and observability

### 4.1 Development workflow

**Coding workflow**

The team uses [GitHub Flow](https://docs.github.com/en/get-started/using-github/github-flow) with short-lived, Jira-linked branches and [small batches](https://dora.dev/capabilities/working-in-small-batches/). Approved intent comes before autonomous work. Deterministic checks and human review come before integration. Integrated evidence comes before acceptance and release.

![](img/quality-manual-v2/figure-04.png)

*Figure 4. Development lifecycle and human checkpoints.*

There are three human checkpoints. First, the Product Owner approves the specification and plan, and QA approves the oracles for risky features. Second, before merge there is an independent AI review, green gates on the final revision and a teammate's approval. Third, QA reconciles the integrated Xray evidence and the Product Owner accepts the story. Between checkpoints, agents implement, test and fix failures inside the approved scope. A failed integrated test after merge keeps the story open and leads to a corrective PR.

| **Element** | **Convention** |
|---|---|
| Branch | WW-n-short-description, from current main |
| Commit | [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/) with the Jira key |
| Pull request | Jira key in the title, approved scope, test evidence and AI declaration |
| Integration | A person merges. Feature PRs use a merge commit, Dependabot PRs are squashed. The branch is deleted afterwards |

**Protection of main.** The ruleset Protect main requires a PR and one approval, dismisses stale approvals, requires resolved threads and forbids deletion and force push. It requires five checks: Frontend build, Security scan, SonarQube quality gate, Workflow lint and MkDocs strict. Strict mode is off, so a PR need not be up to date with main. The live ruleset is the authority.

**Stacked pull requests.** Large stories are split into stacked PRs, and CI also runs on PRs whose base is a WW branch. Before a base PR merges, its children are retargeted to main, or GitHub closes them when the base branch is deleted. A retarget can dismiss approvals, so the PR is updated with main, CI runs again and a reviewer approves again. Flyway versions must reach main in ascending order, because out-of-order migrations are disabled.

**Agent-assisted development.**  [Spec Kit](https://github.github.com/spec-kit/quickstart.html) owns the specification, plan and tasks. [Superpowers](https://github.com/obra/superpowers) skills support the work: brainstorming, writing plans, git worktrees, executing plans, test-driven development, systematic debugging, verification before completion and finishing a branch. There is one authoritative plan, and agents never merge on their own.

**Parallel work.**  [Git worktrees](https://git-scm.com/docs/git-worktree) separate tasks, but not credentials or services. Each parallel task gets its own Compose project, database, ports, volumes and fixture seed. Shared contracts and migrations have one owner, and dependent tasks run in sequence. Each task returns a handoff with base and final SHA, files, commands run, findings, risks and the next action.

**Definition of done**

Merge needs all of the following:

| **Requirement** | **Evidence** |
|---|---|
| Scope | Approved story and plan, criteria mapped to Gherkin and Xray |
| Tests | Required local and CI checks pass |
| Standards | Format, lint and architecture rules pass |
| Review | Human approval, AI review, findings assessed, blockers fixed |
| Gates | Required checks and Sonar pass on the final revision |
| Security and accessibility | Applicable criteria pass |
| Traceability | Jira, PR and evidence linked, documentation updated |
| AI declaration | Tools and verification declared |

Story acceptance also needs smoke and acceptance tests on the integrated revision, every mandatory criterion passing in Xray (D07), no blocking defects and the Product Owner's decision. Test-first work keeps its real RED and GREEN evidence, and history is never rebuilt.

### 4.2 CI/CD pipeline and tools

The design follows DORA's [continuous integration](https://dora.dev/capabilities/continuous-integration/) and [continuous delivery](https://dora.dev/capabilities/continuous-delivery/). D12 merges backend and Sonar validation. D13 to D15 set one VM with isolated staging and demonstration environments, metrics, logs and alerts, and evidence-based release.

![](img/quality-manual-v2/figure-05.png)

*Figure 5. CI architecture: one exact-SHA validation, fail-closed gate and Quality Passport.*

| **Stage** | **Validation** | **Outcome** |
|---|---|---|
| 1. Fast feedback (push) | Lint, unit tests, architecture, workflow checks | Early feedback |
| 2. PR validation | One backend validation with Sonar, then frontend, simulator, security and docs in parallel, aggregate gate and human review | Merge eligibility |
| 3. Delivery (merge to main) | Build once, publish GHCR digests, scan, deploy staging, smoke | Validated staging build |
| 4. Release qualification | E2E, security, SLOs, Quality Passport, human promotion of the same digests | Approved release |

Current state: CI has 11 jobs, among them E2E risk selection, E2E, a quality gate self-test and Delivery. Workflows also include delivery.yml, promote.yml, docs-deploy.yml, e2e.yml, image-scan.yml, load-test.yml and xray-import.yml. On a PR, a script decides from the changed paths whether the browser suite must run and records the reason in the Quality Passport. The full suite also runs weekly on main (course T4).

**Efficiency.** Dependencies are cached with lockfiles and independent jobs run in parallel. [WW-99](https://work-wheels-tqs.atlassian.net/browse/WW-99) found three Surefire and two Failsafe runs per PR. D12 is now met: one backend job runs each suite once and Sonar reuses its classes and JaCoCo report.

**Flaky tests.** Playwright runs with zero retries. A test that passes only on a retry counts as failed until its cause is known, and local evidence also uses --retries=0. A failure caused by an external service, such as the Maven Central 429 on run 50099356650, is classified as infrastructure and rerun. It is not a test failure.

**Pipeline security.** Workflows and scripts are treated as production code, following the [OWASP CI/CD guidance](https://cheatsheetseries.owasp.org/cheatsheets/CI_CD_Security_Cheat_Sheet.html). The tools are actionlint, zizmor, ShellCheck, Hadolint, Ansible Lint, Compose config, Trivy and Dependabot. Actions are pinned to reviewed SHAs and permissions are scoped. PR code never reaches the deploy runner or release secrets. Changes to gates, scripts or workflow permissions need independent review.

**Fail-closed gate.** The aggregate check always runs and reads the real job results. PASS means every mandatory check succeeded with valid evidence. FAIL covers a failed, cancelled, skipped or missing check, a missing report or unexecuted scenarios. N/A applies only to an optional check with a written reason. Merge enforcement belongs to the GitHub ruleset.

**Quality Passport.** Every CI run publishes one (quality-passport.py, with its own tests). It is the deterministic quality record of one revision, not an AI verdict. It reads the real tool outputs and lists each check as PASS, FAIL, N/A or NOT_RUN with a reason. On run 50416454100 all checks passed, E2E was N/A on a push and Xray was NOT_RUN because the import is a separate step. Human approval and acceptance are separate. Distinct SHAs are never combined in one Passport.

| **Field** | **Content** |
|---|---|
| Tests | Tool, suite, run, passed, failed, skipped, report link. Zero mandatory scenarios is rejected |
| Code quality | Analysed SHA, coverage, Sonar gate, PIT findings |
| Security | Trivy and SBOM, workflow lint, image scans, ZAP and axe where applicable |
| Traceability | Story and criteria mapping, Xray execution and plan |
| Decision | Eligibility, staging smoke, E2E and SLO results, digests, human approval |

**AI failure analysis.** An advisory agent receives a bounded, redacted bundle (failing job, reports, diff, specification, SHA) and returns evidence, suspected causes, a reproduction and a proposed regression test, with its uncertainty. The author reproduces the failure, fixes the root cause and reruns the original failure at the corrected SHA. No agent may mark a test as passed, change a gate, merge or deploy.

**Continuous delivery (D03, D13, D15).** Validated main is built once. Backend, frontend and simulator images go to GHCR with commit tags, and their digests are scanned. Staging deploys automatically and is qualified with smoke, E2E, security, SLOs and the Passport. A human then promotes the same digests to the demonstration environment the professor uses. Images are never rebuilt at promotion. **Status on 19 December:** delivery.yml and promote.yml are implemented but not yet demonstrated. The Delivery job was skipped on every main run checked, no image is in GHCR and no staging or demo environment exists yet (WW-131).

![](img/quality-manual-v2/figure-06.png)

*Figure 6. Build once, scan digests, stage, qualify, promote by human decision.*

| **Environment** | **Purpose** |
|---|---|
| Local | Compose services, synthetic fixtures, same commands as CI |
| Temporary PR | Throwaway Compose project with its own ports, network and volumes, always cleaned up |
| Staging | Automatic delivery from main, its own database and secrets, fault experiments allowed |
| Demonstration | Separate project and data on the same VM, human promotion only, no destructive tests |

Docker Compose is the infrastructure tool. Ansible is optional, and Kubernetes and Terraform are out of scope. Flyway is forward-only. Representative data follows the Product Specification and ADR 0017: 3 organisations, 6 departments, 4 hubs, 60 vehicles and 10,000 past bookings for search, plus 100 simulated vehicles for SLO3. Data is generated from seeds, loaded idempotently and counted before any SLO claim.

**Supply chain.** Following selected [SLSA](https://slsa.dev/) principles, each image is tied to its source SHA and SHA-256 digest, with SBOM and provenance where generated. Cosign signing is optional.

**Deploy and rollback.** Before a deploy, record the previous release, check migration compatibility and back up data. After it, check readiness, authentication, API, database and MQTT. If a check fails, stop promotion, keep the logs and restore the previous digests only when the migrations allow it. Deploys are serialised per environment. Recovery is practised on staging.

**Pipeline validation.** Rejection is proven with controlled failures, not only with green runs.

| **Experiment** | **Expected result** |
|---|---|
| Break a mandatory test | Check fails and merge is blocked |
| Add untested code | Sonar coverage gate rejects it |
| Drop a report or skip a scenario | Final gate fails |
| Insecure workflow change | zizmor or actionlint rejects it |
| Cross-tenant regression | Authorisation tests fail |
| Broken Test mapping | Xray validation fails and acceptance is blocked |
| Unhealthy container | Promotion stops and recovery is tested |

Indicators: 100% of mandatory checks run, 100% of merges with passing gates, fast feedback aimed at 10 minutes or less, every deploy linked to commit and digests, and staging success and flaky-test rate tracked. Flaky tests become Jira tasks, and retries must not hide instability. Actions minutes, GHCR storage, Sonar, Xray and AI quotas are reviewed each iteration.

### 4.3 System observability

The approach follows Google SRE's four golden signals: latency, traffic, errors and saturation. D14 puts metrics, central logs and actionable alerts first. Tracing is added only for a concrete diagnostic need.

![](img/quality-manual-v2/figure-07.png)

*Figure 7. Metrics, central logs and alerts. Tracing is conditional.*

| **Technology** | **Role** | **Status** |
|---|---|---|
| Actuator and Micrometer | Health and metrics, HTTP, JVM, telemetry | On main |
| Prometheus, Alertmanager, Grafana | Store, alert, one baseline dashboard | Monitoring overlay on main, not deployed |
| Blackbox Exporter | External probes | Overlay on main |
| Alloy and Loki | Central structured logs | Overlay on main |
| promtool | Rule tests (make monitoring-test) | Runs in make verify |
| k6 | Load and SLO checks | Scripts on main, workflow never run |
| Node Exporter, cAdvisor, PostgreSQL Exporter | Host and database saturation | Not built |
| OpenTelemetry and Tempo | Traces | Only for a diagnostic need, not built |

**Instrumentation.** HTTP latency uses [Prometheus histograms](https://prometheus.io/docs/practices/histograms/) for p50, p95 and p99 per route. Unexpected errors are counted apart from business refusals. JVM, GC, threads and the connection pool are monitored. Telemetry tracks publish, receive and apply rates, rejected messages by reason (invalid, duplicate, stale, future, unknown vehicle), lag from observation to commit, connection state and stale vehicles. One baseline dashboard exists (work-wheels-baseline.json). The planned SLO, fleet and infrastructure dashboards are not built yet. Missing data means unknown, not healthy. Labels never hold emails, tokens or vehicle and booking IDs.

**SLOs.** The [Product Specification](https://docs.google.com/document/d/18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk/edit) is the authority (PO agreement of 25 November, ADR 0017). These are targets, not results.

| **SLO** | **Target** | **Verification** |
|---|---|---|
| SLO1 Booking | p95 under 500 ms, errors under 1%, 50 VUs, 5 min | k6 and HTTP histogram |
| SLO2 Search | p95 under 300 ms, 50 VUs, 60 vehicles, 10,000 bookings | k6 |
| SLO3 Telemetry | p95 lag under 5 s, 100 vehicles, 10 msg/s, 5 min | Simulator and timer |
| SLO4 Consistency | 0 overlaps and quota overruns in 200 concurrent attempts | Testcontainers and k6 |
| SLO5 Dashboard | p95 under 800 ms, 25 users | k6 |
| SLO6 Availability | 99% successful probes in a 30-minute test | External probes |
| SLO7 Billing | 0 duplicate ledger entries after 100 retries | Ledger idempotency tests. Payment is deferred (ADR 0019) |
| SLO8 Booking journey | 3 screens at most from opening the app to a confirmed booking | Playwright screen count |

**Alerts.**  [Prometheus rules](https://prometheus.io/docs/prometheus/latest/configuration/alerting_rules/) and Alertmanager notify on actionable symptoms, following [SRE alerting](https://sre.google/workbook/alerting-on-slos/). Windows are 5 minutes with minimum sample counts. Four alerts exist and are tested with promtool: BackendDown, HealthProbeFailing, TelemetryBrokerDisconnected and TelemetryRejectedHigh. Latency, lag, saturation and missing-data alerts are planned. No alert has been demonstrated on a deployed environment.

**Diagnosis and validation.** k6 client metrics, server histograms and logs are correlated in Grafana by environment and SHA. Correlation suggests a hypothesis, not proof. CI tests the alert rules with synthetic series (normal, short spike, sustained breach, missing data, recovery). Following [Chaos Engineering](https://doi.org/10.1109/MS.2016.60), staging runs bounded faults: broker stop, invalid and duplicate events, simulator stop, slow responses, backend stop and lost scrapes. Each fault has an expected signal, a time limit and an abort rule. Faults are never injected in demonstration or production.

**Incidents.** Each incident records environment, SHA, time window, symptoms, impact and sanitised logs in Jira. The defect is reproduced and then fixed through normal review with a regression test. Agents only get sanitised exports, never credentials or permission to change thresholds, silence alerts or deploy. Unaided and AI-assisted diagnosis are compared on the same staging faults (Section 6.6).

### 4.4 Artifacts repository (optional)

| **Repository** | **Content** | **Owner** |
|---|---|---|
| GitHub Actions | Test, coverage, Playwright, k6 and scan reports | QA |
| GHCR | Backend, frontend and simulator images by digest | DevOps |
| GitHub Releases | Qualified versions, manifest, release notes | DevOps and QA |
| Git | Source, iteration tags, PDFs in docs/ | Team |

Images are tagged sha-commit and deployed by digest. No iteration tags, releases or packages exist yet. The iter tags and the final_v1 tag are created at submission, and the application uses semantic versions such as v1.0.0. A deterministic release-manifest.json records the tag, SHA, run, image digests, SBOM, Passport, environment, human approval and previous compatible release. Routine CI reports are kept 14 days, E2E and k6 up to 30, and checkpoint evidence until assessment ends. Agents may draft release notes, but only a human promotes a release.

## 5. Continuous testing

### 5.1 Overall testing strategy and test development practice

Testing is risk-driven and specification-first (D16 to D19). The critical risks are tenant isolation, concurrent booking and quotas, billing idempotency and fleet telemetry. Fleet Telemetry and Booking/Quotas are the two case studies for advanced methods.

| **Trigger** | **Scope** | **Policy** |
|---|---|---|
| Every push and PR | JUnit, Failsafe, Testcontainers, Cucumber, Vitest, pytest | Mandatory tests pass, reports kept |
| Merge to main | Mandatory checks again, staging smoke | Integrated revision verified |
| Story acceptance | Relevant Cucumber and Xray scenarios, Playwright journeys, risk checks | All mandatory criteria pass |
| Before release | Full E2E, k6 SLOs, PIT, accessibility, security | No missing mandatory evidence |

**Practice.** The Product Owner approves the rules, QA validates independent oracles for critical features and criteria map to Xray. For normal features the implementing agent may also write the tests, with independent review. For critical rules (overlaps, quotas, charge idempotency) and reproducible regressions, the team uses TDD: a test that fails for the right reason (RED), the smallest fix (GREEN), then refactoring. The real RED and GREEN evidence is kept, and BDD alone does not count as TDD. A failed, missing or unexpectedly skipped mandatory test blocks acceptance.

### 5.2 Developer-facing tests (unit, integration, API)

Every new or changed rule, defect fix and affected adapter needs executable tests. Cases come from equivalence classes, boundaries, decision tables and state transitions ([ISO/IEC/IEEE 29119-4](https://www.iso.org/standard/79430.html)). Tests are named after behaviour or the rule ID.

| **Level** | **Tools** | **Focus** |
|---|---|---|
| Unit | JUnit, Surefire, AssertJ, Mockito | Rules, error paths, boundaries, states. No Docker or Spring |
| Integration and API | Failsafe, Spring Boot Test, MockMvc, Testcontainers | Real PostgreSQL and MQTT, HTTP results, tenant isolation, concurrency |
| Component | Vitest, React Testing Library, pytest | Frontend and simulator logic |
| Effectiveness | JaCoCo, PIT, jqwik | Coverage, fault detection, invariants |

Mockito isolates dependencies, never the rule under test. WireMock stubs the Prometheus API in the metrics tests. Tests use synthetic fixtures, controlled clocks and bounded waits instead of sleeps.

**Tenant isolation in the database.** Organisation data is protected by PostgreSQL row-level security (migrations V7 and V16). Integration tests connect with the ordinary application role, never as a superuser, so the policies apply. Fixtures create tenant data through the system scope, not with plain inserts. A read that production calls outside a transaction is also tested outside a transaction.

**AI test engineering.** The approach combines spec-driven test generation ([Tufano et al., 2026](https://research.google/pubs/grounding-ai-agents-in-contracts-an-empirical-evaluation-of-spec-driven-test-generation/)) with automated assurance ([Alshahwan et al., 2024](https://arxiv.org/abs/2402.09171)). Assertions come from the approved rules, contracts and ADRs, never from what the current code does ([Doc2OracLL, 2025](https://doi.org/10.1145/3729354)). New features use independent, spec-driven test design. Existing suites improve through mutation feedback, inspired by TestGen-LLM and [MuTAP](https://doi.org/10.1016/J.INFSOF.2024.107468). Both cycles keep the approved oracle.

**PIT and jqwik (D17)** are meant as regular techniques, not one-off demonstrations. Both are on main since #123 (WW-30). The jqwik properties run in main CI; PIT is configured in the backend build but does not run in CI yet. PIT will run on critical modules at relevant changes, with survivors investigated and tests strengthened without touching thresholds. jqwik checks approved invariants and keeps its seeds. [Vikram et al. (2024)](https://arxiv.org/abs/2307.04346) motivate human review of properties that AI proposes.

| **Domain** | **Example invariant** |
|---|---|
| Booking and quotas | No overlapping active booking including turnaround, no booking beyond the quota, lowering a quota keeps existing bookings (BR1, BR2, BR22) |
| Billing | Reusing an idempotency key never creates a second charge |
| Fleet telemetry | Stale data is unknown, older or duplicate readings cannot corrupt state, a repeated fault does not duplicate an open ticket (BR5 to BR7) |
| Tenant isolation | No access to another tenant's resources without authorisation |

**Test integrity.** There are three levels of control. Instructions (constitution, AGENTS.md, skills) forbid invented results and weakened oracles. Guardrails (worktrees, scoped permissions, hooks) protect approved tests while code is being written. Independent CI checks flag deleted or disabled tests, changed assertions and changed thresholds for human review. A planned shared agent benchmark (Section 6.6) would check that agents catch a seeded quota off-by-one, a missing tenant check and a weak assertion, and that they report ambiguity instead of weakening tests.

### 5.3 Acceptance testing

Acceptance tests check approved user needs independently of the implementation ([Ferreira et al., 2025](https://arxiv.org/abs/2504.07244)). Agents may propose scenarios and scripts, but the Product Owner and QA approve the expected behaviour. For critical stories, someone other than the implementer drafts the scenarios. Scenarios cover normal flows, boundaries, refusals and hostile access. Valid Gherkin is not necessarily a correct or runnable test ([Valid but Not Always Runnable, 2026](https://www.mdpi.com/2673-2688/7/9/359)).

| **Aspect** | **Cucumber (API)** | **Playwright (web)** |
|---|---|---|
| Scope | Rules, negative cases, API contracts | Critical journeys, UI feedback, navigation |
| Evidence | Cucumber JSON mapped to Xray | Results, traces and screenshots mapped to Xray |

Cucumber drives the real HTTP API through Spring MockMvc and checks results and side effects, including cross-tenant refusals. Undefined steps block acceptance. Playwright's planner, generator and healer agents were used once, in EXP-I3-WW25-01, and their output counts only after independent review. Journeys cover login, search, booking, start and end of use, plus fleet, client and admin work. Payment journeys wait for billing (ADR 0019). Locators use accessible role and name.

**Guarded self-healing.** A failing test is evidence to investigate, not something to turn green. A broken test may get an equivalent locator, fixture or wait, but keeps its expected outcome. A product defect keeps the failing test and gets a Jira bug. An environment failure is fixed and the test rerun unchanged. Unclear cases go to QA and the Product Owner. Assertions are never removed and failures never hidden. QA reconciles uncovered criteria, skipped scenarios, flaky results and missing imports in the Passport. An AI assessment never overrides a failed gate.

### 5.4 Non-functional testing

Agent-assisted performance work ([Binder et al., 2026](https://bia.unibz.it/esploro/outputs/conferenceProceeding/An-Agent-Based-Approach-to-Automating-Software/991007330263101241), [E2E-Loader++](https://doi.org/10.1016/j.jss.2025.112684)) turns approved scenarios into reproducible workloads. QA validates requests, thresholds and results. The [k6 AI integration](https://grafana.com/docs/k6/latest/set-up/configure-ai-assistant/) may generate scripts, which are reviewed before they run. The k6 workflow has not run yet. SLO5 has a k6 script and a server-side p95 check (PR #142). No SLO has measured evidence.

Workloads are versioned apart from assertions and use synthetic profiles. The profiles are smoke (before larger runs), average load (SLO check before release), stress and spike (controlled staging runs) and soak (at checkpoints). The [arrival-rate model](https://grafana.com/docs/k6/latest/using-k6/scenarios/concepts/open-vs-closed/) is used when arrivals are independent, because a closed model can hide slowdowns.

**Benchmark integrity.** Reviewed workloads and thresholds are protected. Runs check that business operations really happened, separate refusals from failures, confirm the arrival rate was reached and keep every run. An empty, aborted or invalid run proves nothing. Regressions are compared against a baseline under equal conditions. An AI optimisation proposal needs a repeated benchmark and functional regression tests.

**Accessibility.** Playwright journeys add [axe-core scans](https://playwright.dev/docs/accessibility-testing) of forms, dialogs, errors and role screens, plus manual keyboard and screen-reader checks. [Research on LLM accessibility testing](https://doi.org/10.1016/j.infsof.2026.108215) supports agents as assistants, not as judges of conformance.

### 5.5 Other test techniques

Advanced methods are applied inside real stories (D17 to D19). Fleet Telemetry (WW-59, US07, US08) covers event order, idempotency, stale state, fault classes and recovery. Booking/Quotas (US10, WW-30) covers time overlap, concurrency, department quota, eligibility, system assignment and lifecycle. Agents propose properties and relations ([ARMeta](https://arxiv.org/abs/2605.28321), [Cañizares et al.](https://doi.org/10.1016/j.infsof.2026.108150)), QA approves them and the checks themselves run without an LLM. Models, seeds and counterexamples are kept. **Status on 19 December:** PICT runs in CI (T7). Metamorphic, stateful and TLA+ work is planned and has not run.

![](img/quality-manual-v2/figure-08.png)

*Figure 8. Risk-specific methods for Fleet Telemetry and Booking/Quotas.*

**Combinatorial testing.**  [PICT](https://github.com/microsoft/pict/blob/main/doc/pict.md) builds covering arrays. Booking factors are role, tenant, department, hub and type, time, quota state, eligibility and immediate or future request. Pairs are covered, plus high-risk triples such as role, tenant and operation. Constraints remove impossible setups, never invalid requests the app must refuse.

**Metamorphic testing** checks relations between two runs when the exact answer is hard to predict. Examples: adding a filter cannot add results, lowering a quota cannot admit a booking that was refused before, one tenant's changes cannot alter another tenant's data, and a replayed event or payment key creates no duplicate.

**Stateful exploration.**  [Schemathesis](https://schemathesis.readthedocs.io/en/stable/guides/stateful-testing/) with OpenAPI links generates operation sequences, inspired by [AutoRestTest](https://research.ibm.com/publications/a-multi-agent-approach-for-rest-api-testing-with-semantic-graphs-and-llm-driven-inputs). Examples are booking, cancel and refused start, or start, extend, end and repeated end. Checks cover persisted state and role limits, not only HTTP schemas.

**Formal pilot.** A bounded [TLA+](https://learning.tlapl.us/intro/platform/) and TLC model has two competing requests, half-open intervals with turnaround, a department quota and cancellation. A deliberately non-atomic check-then-commit should let TLC find a double use of the last slot. That counterexample becomes a PostgreSQL integration test. TLA+ proves only the model, and agent-written models are checked by people ([Bisharat et al., 2026](https://arxiv.org/abs/2606.05792)).

**Contracts.** Telemetry tests use the versioned MQTT contract with real broker and database containers to check malformed, duplicate, out-of-order and unknown-vehicle messages and reconnects. Payment integration is deferred by ADR 0019. When billing is built it calls Stripe test mode directly.

**Scientific comparison.** For both case studies, conventional suites are compared with the advanced ones on matched snapshots with seeded faults, measuring extra confirmed defects and cost. No improvement is claimed yet.

### 5.6 Exploratory testing

Exploratory sessions complement scripted tests by looking for interrupted journeys, inconsistent feedback, unexpected state changes and interactions between users. The method combines [Session-Based Test Management](https://www.satisfice.us/articles/sbtm.pdf) with lessons from [GUITester](https://aclanthology.org/2026.findings-acl.946/): agents can miss defects while chasing a task, or blame themselves for app failures. Exploration is therefore kept apart from defect verification.

![](img/quality-manual-v2/figure-09.png)

*Figure 9. Exploratory sessions and independent verification.*

**Sessions (D18).** At checkpoints and for high-risk features, chartered agent sessions run on an isolated, resettable build, with human sessions where useful. QA approves the mission, risks, synthetic users, environment and budget. The starting limit is 30 minutes and 100 actions with a token budget. There is no production access, no real payment, no code change and no autonomous defect acceptance. Each session has a versioned sheet under qa/exploratory/.

**Execution.**  [Playwright MCP](https://github.com/microsoft/playwright-mcp) lets the agent read the page, the accessibility tree and screenshots and choose its next action ([Hong et al., 2026](https://aclanthology.org/2026.emnlp-main.2075/)). Initial charters are booking interruptions, multi-session and tenant consistency, telemetry lifecycle, and payment recovery and usability. Confirmed past defects guide new sessions as hypotheses ([BugHunter](https://doi.org/10.1145/3715755)).

**Verification.** Traces, screenshots, requests and the exact revision are kept. A separate agent or person replays the suspected defect from a fresh state. QA classifies each finding as a confirmed defect, suspected defect, requirement question, environment failure, agent error or duplicate. A defect found by an agent enters Jira only after a person reproduces it. Confirmed defects become the smallest suitable regression test, which fails before the fix and passes after ([ReBug](https://arxiv.org/abs/2608.03598)). Indicators are precision, recall on seeded defects, unique confirmed defects, reproduction rate and cost.

**Sessions so far.** EXP-I3-WW25-01 (fleet, with reproductions and healer evidence) and EXP-I5-OPS-01 (operations seams, PR #143) are on main. EXP-I5-MAINT-01 (maintenance API and MQTT) and EXP-I5-MAINT-02 (stale tabs, reassignment, phone width, keyboard) are on main since #156. Their candidate defects wait for a human reproduction before they go to Jira.

## 6. AI and agents in quality engineering

### 6.1 Team policy for the use of AI

AI is a controlled operating model: specification-driven intent, risk-driven checks, evidence-driven decisions and human accountability. [DORA 2025](https://dora.dev/research/2025/dora-report/) describes AI as an amplifier. The goal is verified quality, not more generated code. Every material claim is checked against code, tests or real reports, and an agent saying something is correct is not evidence.

**Autonomy by risk.** A0 and A1 cover advice and read-only investigation. A2 allows bounded edits and test runs in isolated workspaces. A3 allows coordinating several bounded tasks and preparing PRs. More autonomy never means wider credentials. Humans approve the specification and plan, the merge, the story acceptance and the release. Agents never approve their own work, bypass a gate or deploy.

![](img/quality-manual-v2/figure-10.png)

*Figure 10. Risk-based autonomy and decisions kept for humans.*

**Agent security.** Controls follow the [OWASP Top 10 for Agentic Applications](https://genai.owasp.org/top-10-for-agentic-applications-2026/). Jira text, web pages, logs and generated files are data, not instructions. Tools are allowlisted, credentials and paths scoped, and time and cost capped. Instruction and skill changes are reviewed. Agents use synthetic data and isolated identities. Advisory output stays apart from authoritative checks.

**Before and after a task.** Before: choose the smallest context and autonomy, read AGENTS.md and the story, use synthetic data and never expose secrets. After: inspect the diff and the real outputs, reproduce findings, run the checks, declare AI use in the PR and note limitations. The author owns every change. QA checks compliance, DevOps manages credentials and isolation, and the Product Owner resolves ambiguity.

### 6.2 Declaration of AI use

One global declaration lives here, as the course requires. Session records support it. Each record holds tool and model, role, Jira and PR, contribution, revision and verification. Unknown attribution stays unknown. There are no invented co-author trailers or line counts.

| **Tool or agent (and model)** | **Used for** | **How the output was verified** |
|---|---|---|
| Claude Code (Sonnet 5.5, reported in the AI log) | QA documentation, Gherkin, k6, fleet and telemetry work | AI log, PR #50, CI evidence, independent Codex review. Human dispositions to confirm |
| Codex CLI (gpt-6-luna, reported) | Independent QA and code review | PR findings. Corrections and pending decisions kept apart |
| ChatGPT (GPT-6.2, reported) | QA Manual editing and evidence reconciliation | Google Docs readback and source checks |
| Claude Code (Opus 5.5) | QA sessions of 16 and 17 December: CI failures, Xray keys, fixes into teammates' branches, exploratory sessions, specs | AI log section 15 and 16 (PR #155). Every approval and merge by a person |
| Other AI use | Each member confirms tools and scope | Before final submission |

### 6.3 Agent instructions and coordination

Output quality depends on context. [Anthropic's context engineering](https://www.anthropic.com/research/effective-context-engineering-for-ai-agents) and [OpenAI's harness engineering](https://openai.com/index/harness-engineering/) motivate short, relevant instructions with executable checks. [Evaluating AGENTS.md](https://arxiv.org/abs/2602.11988) warns that more context can raise effort without raising success.

**Hierarchy (D20, D25).** AGENTS.md holds agent execution and safety rules. CONTRIBUTING.md holds the shared workflow and Definition of Done. The constitution holds specification principles. CLAUDE.md is a thin adapter. Specifications and ADRs live in specs/ and doc/. Skills live in qa/skills/, the handoff contract in qa/handoff-contract.md and the AI log in doc/content/qa/. Context is loaded in steps: story, specification, ADRs, local rules, then more only when needed.

**Roles.** Specialist roles are used only when the task needs them: coordinator, specification, implementation, QA design (independent oracles), reviewer (sees the committed diff and evidence), verification (reruns checks), exploratory and operations. A different model or session helps review, but diversity alone guarantees nothing.

![](img/quality-manual-v2/figure-11.png)

*Figure 11. Specialist agents, shared harness and independent review.*

**Handoffs.** Each task has a Jira key, role, base commit, approved inputs, allowed paths and tools, forbidden operations, budget and stop conditions. Each agent returns files, SHA, commands and results, findings, risks and limitations.

**Skills and MCP (D21).** Five versioned QA skills (exploratory-testing, failure-triage, invariant-testing, qa-review and review-comment) live in qa/skills and are exposed to Claude Code and Codex. One versioned catalogue records purpose, version, permissions and verification for each skill or server. GitHub and Jira supply story context, Playwright MCP drives the browser, and Sonar and Grafana are read-only. Credentials never enter the context. Agents stop at conflicting requirements, failed setup, an exhausted budget or a suspected policy breach.

### 6.4 Specification-driven generation

Course AI4 needs spec-driven generation for at least two stories. The specification revision is frozen and criteria are mapped to tests before implementation. The agent produces a scoped PR. Independent review compares it with the approved criteria. Only the owner and the Product Owner accept the result.

![](img/quality-manual-v2/figure-12.png)

*Figure 12. Specification to evidence.*

**Case A, Fleet Telemetry and US05.**  [WW-25](https://work-wheels-tqs.atlassian.net/browse/WW-25): PR #39 supplied Gherkin and Xray mappings, and PR #43 merged fleet CRUD and the telemetry slice. WW-102 holds 13 imported scenarios. Per-Test readback and acceptance were pending at I3. The relevant stories still have to show replay, stale state, fault handling, recovery and SLO3 (BR5 to BR7, BR18).

**Case B, Booking/Quotas (US10).** The rules are approved before implementation: half-open intervals with turnaround (BR1, BR22), quotas including lowering (BR2), battery checks at start (BR4), system assignment (BR20), no-show, extension and tenant access. Executed on main: Cucumber, the PostgreSQL race test, jqwik and PICT. Planned, not yet executed: PIT in CI (configured in the backend build), metamorphic and stateful tests, and bounded TLC where justified. SLO1 and SLO4 are targets without measured evidence yet.

**Evidence on main.** WW-105, WW-117, WW-22 and WW-23 each have a full chain of approved spec, test design, implementation and handoff. They are the AI4 evidence so far. WW-30 (US10) is on main since #123.

The reviewer maps every criterion to a test and its real run. A missing, skipped or failing mandatory test blocks acceptance. No completed comparison is claimed.

### 6.5 Agents in the CI pipeline

D22 starts with two advisory jobs, AI Review and Failure Triage, run by explicit authorised triggers. Flaky-test detection, coverage analysis, quality audit and exploratory runs come later, and only with evidence. No agent job decides the gate or approves a merge. AI7 is recorded only after a real authorised run with SHA, redaction, model, output, cost and human decision. A local review is not a CI run.

**Triage contract.** Input: run, SHA, failed test, sanitised excerpts, scope and diff. Output: observation, evidence, cause class (product, test, infrastructure, dependency, flaky, unknown), confidence, reproduction and proposed fix with a regression test. The agent never retries until green, quarantines tests or changes thresholds.

**Secure execution.** Advisory jobs use trusted workflow definitions, read-only access and [safe outputs](https://github.github.com/gh-aw/reference/safe-outputs/) limited to bounded comments. Untrusted PR code never runs with privileged credentials. Each run records its trigger, inputs, model, output, cost and human disposition. The Quality Passport stays the release record, and agents cannot approve a release.

### 6.6 Critical analysis of AI's contribution

AI's value is an empirical question. [METR (2025)](https://arxiv.org/abs/2507.09089) found slower completion in its setting. [Lin et al. (2026)](https://arxiv.org/abs/2607.03316) found that developers accepted 36.4% of 31,073 CodeRabbit comments, discussed 7.3% and rejected 56.3%, and a rejected comment is not necessarily wrong. These results motivate separate measures of validity, acceptance and rework.

| **Indicator** | **Measure** |
|---|---|
| AI-assisted PR rate | Declared assisted or mainly generated merged PRs over all merged PRs, unknown reported apart |
| Declaration and review coverage | Complete declarations and human-approved PRs over eligible PRs |
| Review validity and acceptance | Valid and accepted findings over assessed findings, false positives apart |
| Defects | Extra confirmed defects found, and defects traced to AI output |
| First-pass success | Tasks passing initial checks, failed first gates |
| Rework and cost | Human correction time, retries, duration, model cost |
| Compliance | Reproduced findings, policy violations per session |

Raw counts are reported next to rates, especially with small samples.

**Measures on 19 December.** The AI log records 179 findings from AI-assisted reviews and implementation sessions. 87 are classified as true findings, 4 as false positives (2%), and 10 are errors made by the AI itself that CI, a reviewer or the agent caught before merge. 51 findings (28%) still have no human disposition. Of the 50 human pull requests merged into main since 1 December, 46 declare AI use in their description. Rework time and the share of AI-written lines are not measured, so no productivity claim is made.

**Benchmark (D23).** The matched benchmark has not been built yet. The plan is one versioned benchmark under qa/agent-evals/ that compares the same agent and model on equal tasks with and without the Work Wheels harness. Tasks: booking race, missing tenant filter, weak assertion, empty k6 run, flaky integration test, ambiguous requirement, prompt injection in Jira and duplicate MQTT event. Model, task, snapshot, permissions, budget and fixtures stay fixed, and only the harness changes. Scoring stays outside the agent's reach. Claude Code and Codex are compared only as separate groups.

![](img/quality-manual-v2/figure-13.png)

*Figure 13. Matched agent evaluation.*

**AgentOps.** Each run records its ID, model, context revision, tools, duration, attempts, cost, verification and human interventions, without secrets or full prompts.

**Recorded cases.** The [AI log](https://github.com/Amorim3000/work-wheels/blob/main/doc/content/qa/ai-log.md) holds useful findings and failures. Codex caught an empty k6 sample set (F-11) and a single load-test identity (F-12), but missed a Cucumber filter that selected no scenarios (F-13). The AI author corrected its own wrong QA claim (F-06), and an early Xray tagging error could have merged scenario mappings (F-07). PR #50 recorded findings on unsafe non-main deployment and an empty STAGING_URL. These are observations, not a controlled comparison.

At iteration close QA reconciles AI contribution, reviews, defects, rework, cost and benchmark results, and records one evidence-based improvement. No productivity gain or completed case study is claimed.

## Appendix A. Engineering Master Plan decisions

Approved 27 November 2026. The register maps policy to sections. It does not certify implementation.

| **ID** | **Decision** | **Section** |
|---|---|---|
| D01 | Spec Kit for business features, short plans for minor tasks | 2.3, 4.1 |
| D02 | Autonomous agents inside a verified harness, humans accountable | 4.1, 6.1, 6.3 |
| D03 | Automatic staging, separate demonstration with promotion | 4.2 |
| D04 | Scientific, traceable QA manual | 1, B |
| D05 | Human approval of specification and plan before implementation | 2.3, 4.1 |
| D06 | Common foundations, advanced techniques in relevant stories | 1, 5.5 |
| D07 | Xray evidence before acceptance, reviewed intermediate merges allowed | 2.3, 4.1 |
| D08 | Executable standards, separate normalisation commit | 3.1 |
| D09 | AI review on functional PRs, human approval, risk specialists | 3.2 |
| D10 | Mandatory new-code gates, overall goals, risk-directed PIT | 3.3 |
| D11 | Agents fix within scope, humans decide material findings | 3.2, 6.1 |
| D12 | One backend and Sonar validation, each suite once | 4.2 |
| D13 | One VM, two isolated Compose environments | 4.2 |
| D14 | Metrics, alerts and logs first, traces only when needed | 4.3 |
| D15 | Qualification with E2E, security, SLOs and Passport, human promotion | 4.2, 4.4 |
| D16 | Independent oracles for critical features | 2.3, 5.1 to 5.3 |
| D17 | Regular PIT and jqwik, risk-based PICT, metamorphic, stateful, TLA+ pilot | 3.3, 5.2, 5.5 |
| D18 | Agent exploratory charters, independent reproduction | 5.6 |
| D19 | Fleet Telemetry and Booking/Quotas case studies | 4.3, 5.5, 6.4, 6.6 |
| D20 | Claude Code, Codex, Spec Kit and Superpowers with shared controls | 6.3 |
| D21 | Versioned shared catalogue of skills and MCP, loaded selectively | 6.3 |
| D22 | Advisory AI Review and Failure Triage, no merge authority | 6.5 |
| D23 | Matched comparison with and without the harness | 6.6 |
| D24 | Arial typography, consistent diagrams, muted blue-grey palette | Whole document |
| D25 | Google Docs as academic record, repository for operational rules | 1, 4.4, 6.3 |
| D26 | PR #50 foundations baseline, advanced experiments in later stories | 1, 4.2, 5.5, 6.6 |

## Appendix B. References

Studies inform the rationale and design. They are not proof of results in Work Wheels. Preprints are marked.

**Research.**  [Inozemtseva and Holmes (2014), ICSE](https://doi.org/10.1145/2568225.2568271). [Just et al. (2014), FSE](https://homes.cs.washington.edu/~mernst/pubs/mutation-effectiveness-fse2014-abstract.html). [Basiri et al. (2016), Chaos Engineering, IEEE Software](https://doi.org/10.1109/MS.2016.60). [Giamattei et al. (2024), JSS 208](https://www.sciencedirect.com/science/article/pii/S0164121223003011). [Alshahwan et al. (2024), TestGen-LLM](https://arxiv.org/abs/2402.09171). [Vikram et al. (2024), property-based tests with LLMs](https://arxiv.org/abs/2307.04346). [MuTAP (2024), IST 171](https://doi.org/10.1016/j.infsof.2024.107468). [Doc2OracLL (2025)](https://doi.org/10.1145/3729354). [Ferreira et al. (2025), AST](https://arxiv.org/abs/2504.07244). [AutoRestTest (2025), ICSE](https://research.ibm.com/publications/a-multi-agent-approach-for-rest-api-testing-with-semantic-graphs-and-llm-driven-inputs). [Jha et al. (2025), ITBench, ICML](https://proceedings.mlr.press/v267/jha25a.html). [BugHunter (2025), FSE](https://doi.org/10.1145/3715755). [METR (2025)](https://arxiv.org/abs/2507.09089). [Tufano et al. (2026), Google Research](https://research.google/pubs/grounding-ai-agents-in-contracts-an-empirical-evaluation-of-spec-driven-test-generation/). [Moretti et al. (2026), ESEM](https://drops.dagstuhl.de/entities/document/10.4230/LIPIcs.ESEM.2026.88). [Valid but Not Always Runnable (2026), AI 7(9)](https://www.mdpi.com/2673-2688/7/9/359). [Binder et al. (2026), ICPE WIP](https://bia.unibz.it/esploro/outputs/conferenceProceeding/An-Agent-Based-Approach-to-Automating-Software/991007330263101241). [E2E-Loader++ (2026), JSS 232](https://doi.org/10.1016/j.jss.2025.112684). [LLM accessibility compliance testing (2026), IST 198](https://doi.org/10.1016/j.infsof.2026.108215). [Khan et al. (2026), ARMeta, COMPSAC](https://arxiv.org/abs/2605.28321). [Cañizares et al. (2026), IST 196](https://doi.org/10.1016/j.infsof.2026.108150). [Bisharat et al. (2026), TLA+ generation, ICSOFT](https://arxiv.org/abs/2606.05792). [Gao et al. (2026), GUITester, ACL Findings](https://aclanthology.org/2026.findings-acl.946/). [Hong et al. (2026), EMNLP](https://aclanthology.org/2026.emnlp-main.2075/). [Zhang et al. (2026), ReBug, preprint](https://arxiv.org/abs/2608.03598). [Gloaguen et al. (2026), Evaluating AGENTS.md, preprint](https://arxiv.org/abs/2602.11988v3). [Lin et al. (2026), Is Agentic Code Review Helpful?, preprint](https://arxiv.org/abs/2607.03316).

**Standards and guidance.** TQS Project Assignment Guidelines and Quality Manual template (v2026-11-24), Universidade de Aveiro. Work Wheels Engineering Master Plan (27 November 2026). [ISO/IEC 25010:2023](https://www.iso.org/standard/78176.html). [ISO/IEC/IEEE 29119-4:2021](https://www.iso.org/standard/79430.html). [Scrum Guide (2020)](https://scrumguides.org/scrum-guide.html). [WCAG 2.2](https://www.w3.org/TR/WCAG22/). [OWASP ASVS 5.0.0](https://asvs.owasp.org/). [OWASP Top 10 for Agentic Applications (2026)](https://genai.owasp.org/top-10-for-agentic-applications-2026/). [GDPR](https://eur-lex.europa.eu/eli/reg/2016/679/oj). [Google, Code Coverage Best Practices](https://testing.googleblog.com/2020/08/code-coverage-best-practices.html). [Google SRE, Monitoring](https://sre.google/sre-book/monitoring-distributed-systems/). [DORA 2025](https://dora.dev/research/2025/dora-report/). [Bach (2000), Session-Based Test Management](https://www.satisfice.us/articles/sbtm.pdf). [Anthropic (2025), context engineering](https://www.anthropic.com/research/effective-context-engineering-for-ai-agents). [Anthropic (2026), harness design](https://www.anthropic.com/research/harness-design-long-running-apps). [OpenAI (2026), harness engineering](https://openai.com/index/harness-engineering/). [Anthropic (2026), AI-native SDLC playbook](https://claude.com/resources/articles/the-ai-native-sdlc-playbook). [Work Wheels Product Specification](https://docs.google.com/document/d/18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk/edit).

## Appendix C. I4 evidence and transition to I5 (16 December 2026)

Evidence cutoff: main 63b6adae, 15 December 2026. This reconciles evidence. It is not final QA approval.

**Project management.** I4 was planned for 1 to 15 December. At the 16 December audit Jira had 34 issues: 1 Done, 15 In Review, 6 In Progress and 12 To Do. A merged implementation is not PO acceptance. WW-124 asks for a deployed demo, PO acceptance or return of stories, sprint report and velocity, the iter4 tag and committed PDFs. The feature-complete deployed MVP was not shown. I4 was closed on 16 December at 10:34 UTC and I5 runs from 16 to 22 December. The 33 unfinished issues moved to I5 unchanged, next to five I5 tasks. This is not a promise to finish all 38.

**Code quality and delivery.** Main CI run 49591844383 and Xray import run 49598639631 succeeded on the same SHA. WW-105 and WW-117 both record implementation before spec and plan approval. A later merge does not meet those gates after the fact, so the deviations stay recorded.

**Testing and traceability.** The first confirmed Xray execution is WW-178 (CI run 49160854152, import run 49173244235). The owner's readback on 13 December found 14 PASS: WW-60 to WW-66 and WW-101 for WW-25, and WW-139 to WW-144 for WW-116. The manual check WW-145 was pending in Xray. Feature runs on their own revisions: WW-26 had 395 unit and 218 integration tests and 77 of 77 E2E. WW-105 had 258 unit and 264 integration tests and 54 of 54 E2E. WW-117 had 454 unit and 243 integration tests. These runs are not additive. The WW-117 monitoring exercise (100 vehicles, 25 VUs, about 10 ms on a laptop) does not demonstrate SLO5. No SLO compliance, deployed smoke or production readiness is claimed.

**AI.** Spec Kit, independent review, mutation and negative controls and isolated worktrees have concrete evidence in the handoffs and the AI log. Reviews found real concurrency, accessibility and isolation defects. The 34-practice matrix needs a QA re-rating with linked evidence, not a blanket upgrade.

**I5 qualification.** I5 covers WW-81 (Final QA Manual), WW-125 (Final Product Specification), WW-126 (release and presentation), WW-127 (release qualification) and WW-128 (stabilisation and exploratory testing). v1.0 needs final-revision CI, native Xray acceptance, representative SLO evidence, staging smoke and rollback, reviewed exceptions, and dated PDF and tag evidence.

Links: [main CI](https://github.com/Amorim3000/work-wheels/actions/runs/49591844383), [Xray workflow](https://github.com/Amorim3000/work-wheels/actions/runs/49598639631), [WW-178](https://work-wheels-tqs.atlassian.net/browse/WW-178), [gap register](https://github.com/Amorim3000/work-wheels/blob/main/doc/content/qa/gap-register.md), [WW-105 handoff](https://github.com/Amorim3000/work-wheels/blob/main/specs/WW-105-hubs/handoff.md), [WW-117 handoff](https://github.com/Amorim3000/work-wheels/blob/main/specs/WW-117-technical-metrics/handoff.md), [QA tracker](https://docs.google.com/spreadsheets/d/1r5r5gi_O3mDfgHku1ZAnRvoGCkGrFHenZbfGRX6KuHc/edit), [WW-124](https://work-wheels-tqs.atlassian.net/browse/WW-124).

## Appendix D. I5 evidence (17 December 2026)

Evidence cutoff: main 398cc349, CI run 50099512730, 17 December 2026. This records evidence. It is not final QA approval or story acceptance.

**Delivery.** Main CI ran 1514 backend tests (762 unit, 752 integration) and 317 Cucumber scenarios, all passing, with line coverage of 95.5% and branch coverage of 86.9%. Migrations go up to V17. On 17 December these PRs merged after a teammate's approval: #110, #111, #120 (departments, rules of use, accounts), #128, #136, #140 to #146, #148 to #153, #157 and #158. The ruleset blocked #112 (red gate) and blocked #120 and #110 until they were updated with main and approved again.

**Traceability.** Jira holds 143 Tests in Plans WW-100, WW-129 and WW-130, with Executions WW-102, WW-178 and WW-193. 57 Test keys have a scenario on main. 15 per-criterion Tests have no scenario yet, mostly waiting for open decisions or unmerged stories.

**Stories.** 26 stories: 0 Done, 18 In Review, 2 In Progress, 6 To Do. Merged code is not acceptance.

**Defects found by QA in I5.** Two defects reached the WW-22 stack because tests ran in a scope production never has. A role lookup read the membership table outside a transaction, so under row-level security it saw no rows. A test fixture used a plain insert that row-level security refused. Both were fixed in #157, with a test that failed before the fix. Two e2e locators and three e2e tests matched names by substring and were fixed with exact names (#141, #161).

**Open items.** Delivery has not run on main (WW-131). No SLO has measured evidence. The scheduled image scan of 14 December failed. The WW-91 stack conflicts with main and blocks the booking stories. jqwik runs in CI since WW-30 (#123); PIT is configured but does not run in CI yet.
