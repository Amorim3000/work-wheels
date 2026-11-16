# Walking skeleton implementation plan

**Goal:** establish a reviewable, buildable foundation that preserves the WW-21 architecture and enables incremental delivery of TQS stories.

## Work packages

1. **Repository structure:** relocate architecture, ADRs and requirements into `doc/`, retain `docs/` for PDF deliverables, and create `app/`. Remove the one-time GitHub setup script.
2. **Walking skeleton:** add a testable Spring Boot 4 API, React web shell and independent MQTT publisher without prematurely claiming business features.
3. **Automated checks:** backend Surefire/Failsafe/JaCoCo; frontend compile; MkDocs strict; dependency scanning; E2E kept separate.
4. **Publication:** use official GitHub Pages actions with minimum permissions, only on main.
5. **Traceability:** mirror the fifteen existing User Stories as GitHub issues with acceptance criteria; link Jira and Xray when available.
6. **Evidence:** preserve CI logs, screenshots, test execution IDs and deployment URLs in the QA Manual as each integration actually becomes functional.

## Explicit non-goals of this branch

No real booking logic, production billing, identity-provider deployment, database migrations, telemetry ingestion, SonarQube gate enforcement without a server, or live CD to an unconfigured VM.
