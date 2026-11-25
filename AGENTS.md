# AGENTS.md — Work Wheels

This project follows the TQS 2026/27 QA Manual and the architecture decisions under `doc/content/architecture/decisions/`.

## Boundaries
- Java 21 / Spring Boot 4, modular monolith; React frontend and replaceable MQTT telemetry simulator.
- Domains: iam, organization, fleet, telemetry, booking, maintenance, billing, reporting.
- Domain code must not depend on Spring/JPA/MQTT classes; new modules expose only `api` to other modules.
- Do not invent implemented features: walking skeleton is not booking, telematics processing or an authenticated platform.
- Do not commit secrets or production/personal data. Use synthetic fixtures.

## Commands
- Backend unit tests: `make test`
- Backend integration tests (includes Cucumber): `make integration`
- Frontend build & tests: `make frontend-build`
- Verification suite (integration + frontend + docs): `make check`
- Documentation build: `make docs-build`
- E2E tests (Playwright): `make e2e`

## Process and acceptance
- One Jira story per feature; branch and PR contain the actual Jira key. Never guess issue keys.
- Each delivered story has acceptance criteria in Given/When/Then, Gherkin/Cucumber where relevant, unit tests for business rules, integration tests for adapters and Xray traceability once configured.
- Keep tests meaningful: verify the rule independently from the implementation; don't weaken tests to make code pass.
- PRs reference Jira and GitHub tracking, include evidence and state what is still pending.
- No autonomous merge or production deployment; another human must approve.
