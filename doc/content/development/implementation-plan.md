# Implementation plan after the architecture merge

**Goal:** keep the [accepted architecture](../architecture/index.md) intact while progressively implementing a testable vertical slice of Work Wheels.

## Phase 0 — CI and walking skeleton (this PR)

- Organize `app/`, `doc/` and `docs/` without altering the architecture decisions made in WW-21.
- Build and test the Spring Boot 4 / Java 21 status endpoint, React placeholder and independent MQTT simulator.
- Enforce backend, frontend, MkDocs and security checks in CI.
- Link 15 feature Stories to Xray Test issues and preserve the original author's contribution.
- Publish the architecture diagram, seven accepted ADRs, [dependency model](../architecture/components.md) and [implementation gaps](../architecture/implementation-gaps.md).
- Prepare GitHub Pages, SonarQube, Xray import and VM deployment workflows, distinguishing placeholders from verified integrations.

## Phase 1 — first end-to-end vertical slice

1. Implement organization/vehicle persistence with PostgreSQL and two-tenant isolation tests (ADR 0002).
2. Configure OIDC/Auth/Spring Security without building custom credential storage (ADR 0004).
3. Implement one narrow, accepted booking flow: exclusion constraint, quota lock and readable refusal reasons (ADR 0003).
4. Add Cucumber, integration tests and one real Xray Test Execution with CI evidence.
5. Verify that the app can be deployed to a nonproduction VM and observed with health probes.

## Phase 2 — telemetry and service operations

- Replace the publishing-only simulator demonstration with a versioned MQTT ingestion adapter and fake source (ADR 0006).
- Add latest vehicle state in PostgreSQL and history in TimescaleDB (ADR 0005).
- Implement maintenance/fault workflows with idempotency, followed by department billing in a sandbox (ADR 0007).
- Add load tests, latency/error targets, observability and an enforceable Sonar quality gate.

## Scope and acceptance

The initial CI skeleton is complete only when its **own** required checks pass on the current PR. A green skeleton build is not proof of completed booking, OIDC, tenancy, telemetry, Xray executions or CD. The official backlog remains [Jira WW](https://work-wheels-tqs.atlassian.net/jira/software/projects/WW/boards/1/backlog). No auto-merge.
