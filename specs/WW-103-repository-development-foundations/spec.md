# Feature Specification: WW-103 — Repository & Development Foundations

**Feature branch:** `WW-103-repository-development-foundations`  
**Created:** 2026-11-27 | **Status:** Draft for approval | **Reviewer:** Nuno Costa  
**Input:** [WW-103](https://work-wheels-tqs.atlassian.net/browse/WW-103), [Product Specification](https://docs.google.com/document/d/18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk/edit), [QA Manual](https://docs.google.com/document/d/1HB4ii1TJ6MBImGku_dC5Zhr6fEaaROFM1a77ji38e34/edit), A01–A03/A21–A22, B02–B04/B18/B22/B25. See [integration contract](../../ENGINEERING-INTEGRATION.md) for baseline, ownership and shared interfaces. No new product behaviour.

## User scenarios & testing

### US1 — Find the authoritative context (P1)
As a developer or agent, I can locate approved requirements, story input, architecture and quality rules without reading duplicated manuals or stale status claims.

**Independent test:** from clean checkout, trace WW-25/FR-O1/BR17 to Jira, product projection, technical contract, tests and ADR; build docs strictly.

1. Given an approved source revision, when a projection is generated, then it preserves all 29 unique FR, BR1–26 and SLO1–8 with provenance and applicable approved parameters; malformed or conflicting input is rejected rather than silently repaired.
2. Given historical PDFs, ADRs and Markdown, when browsing repository docs, then the current authority, target versus as-built architecture and historical snapshots are identifiable, links resolve, and no independent edited normative FR/BR/SLO or QA Manual remains.
3. Given post-#67/#68 decisions, when resolving a discrepancy, then the agent preserves approved behaviour and records source/owner rather than altering rules to match implementation.

### US2 — Reproduce development and validation (P1)
As a developer, I can run real checks and develop in isolated worktrees without damaging a teammate's environment.

**Independent test:** clean checkout runs the C1 targets; deliberate Java/TS/Python formatting or lint violations fail; two concurrent stacks start, authenticate and clean up independently.

1. Given supported toolchain and locked dependencies, when running `make verify`, then one backend verify, frontend checks, simulator checks, lint and strict docs run; errors propagate, no implicit code modification occurs.
2. Given a formatting/lint violation, when running checks, then the relevant target fails; `make format` fixes supported mechanical formatting only and repeat execution is stable.
3. Given two different worktrees, when starting dev/E2E stacks with distinct identity and ports, then database, credentials, broker, container and frontend state do not cross; reset of one cannot remove the other or a deployment.

### US3 — Native agent execution and handoff (P1)
As a team member, I can delegate an approved story to Claude Code or Codex with context, constraints and evidence rather than a bespoke orchestration framework.

**Independent test:** each agent performs a bounded non-product-change pilot using a selected specification and canonical validation, then provides a verifiable handoff.

1. Given an approved feature directory and Jira key, when either agent starts in its worktree, then native context discovery selects the right spec, loads common rules and relevant skills only, respects boundaries and identifies mandatory human checkpoints.
2. Given a material ambiguity, unauthorised mutation or untrusted instruction in code/logs, when encountered, then the agent stops only the affected task, reports evidence and continues safe authorised work; never changes thresholds or merges autonomously.
3. Given a completed bounded task, when handed off, then the reviewer receives source/input revision, changed scope, commands/results, evidence, risks and open decisions; no secret or claimed approval is fabricated.

### Edge cases
- Docs export missing or duplicate ID, changed approved value without provenance, contradictory source revision, stale appendix or technical contract.
- Setup with an existing DB volume, unavailable Docker, simultaneous stack names/ports, reset of unknown project; preserve #67 fixes.
- Unavailable external MCP/skill, native Spec Kit version incompatible with Jira-style names, partial validation, Windows/Linux host differences (document supported environment, do not promise untested platforms).

## Requirements

- **FR-001:** Maintain one authoritative owner for each information class. Link to academic Docs, preserve original ADRs and dated PDFs, and use a deterministic one-way product projection with source revision and validation; no continuous Google credential in CI.
- **FR-002:** Correct static documentation drift (telemetry ACK on transient error, implemented tests, module/API names, status after #67/#68); preserve current contracts and accepted decisions. Jira owns story/AC/status; WW-104 owns Xray operational mapping.
- **FR-003:** Consolidate contribution DoD and peer-review workflow in CONTRIBUTING, agent constraints in AGENTS, native Claude adapter in CLAUDE, and spec-time principles in constitution; short PR template links to these and evidence; no autonomous merge or policy change.
- **FR-004:** Adopt native Spec Kit and Superpowers where supported, version/pin tooling and skills origins, use selective capabilities and least-privilege MCP access; avoid custom team runtime, repeated full context and global active-feature state. Demonstrate native loading for both agents.
- **FR-005:** Implement C1 command semantics with real non-mutating lint/verification, executable style standards for Java, TS and Python; preserve backend unit/IT separation and existing test intent. No duplicate test execution inside verify.
- **FR-006:** Provide reproducible clean-checkout setup with committed lockfiles/dependency constraints, preserve existing setup protections, and support simultaneous isolated worktrees and scoped cleanup.
- **FR-007:** Preserve architecture/module boundaries and testing integrity. Mechanical formatting is independently reviewable and must not change semantics, coverage intent or product policy.
- **FR-008:** Deliver a concise reusable handoff and skills catalogue with approved input, actual outcomes, scope, unresolved items and provenance; link native tool docs, avoid copied procedures and personal data.

**Key entities:** Product projection (generated input/revision/hash and records); feature directory; contribution contract; capability catalogue entry (purpose, source/version, scope and validation); worktree identity (project/env/ports); evidence handoff.

## Success criteria

- **SC-001:** All 29 FR/26 BR/8 SLO identifiers validated against approved export; repeat generation byte-stable for same inputs; invalid/changed input fails; strict MkDocs and tested links succeed, historical PDFs untouched. FR-001/002.
- **SC-002:** New contributor can discover authoritative input and checks from README/AGENTS without conflicting instructions. Two native agent pilots produce actual handoffs and exact commands; no unauthorised action. FR-003/004/008.
- **SC-003:** Clean checkout C1 commands behave as specified, format/lint negative controls fail, repeat format clean; verify unit/IT each once, frontend/simulator/docs each once. Preserve prior behavioural coverage. FR-005/007.
- **SC-004:** Two isolated stacks run simultaneously with distinct ports/DB/broker/credentials, exercise login/smoke and reset one while other remains healthy. FR-006.
- **SC-005:** Nuno can review mechanical changes separately and find no duplicate source ownership or policy drift; all blockers/unsupported tooling explicitly documented. FR-001–008.

## Scope / assumptions

Course Q5, AI2, D1 workflow support, PM3 linkage, AI6 handoff foundation. Existing Jira history and story-specific ACs unchanged; WW-51/55 historical evidence preserved. No new business feature, CI graph, external ruleset, Xray import, deployment, SLO experiment or report editing. QA Manual policy remains official; snapshot export is a human checkpoint, not automated rewriting. Existing approved documentation may lag #67; obtain owner reconciliation before freezing projection, never copy unapproved values. Missing real access to a native agent is NOT_RUN and prevents claiming the pilot demonstrated.
