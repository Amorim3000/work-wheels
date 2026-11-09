# AGENTS.md — instructions for AI agents (keep consistent with the QA Manual)

## Project
Spring Boot (Java 21) backend, web frontend, separate telemetry simulator. See README.md.

## Build and test commands
- Unit + slice tests (fast, no Docker): `cd backend && mvn test`
- Integration tests (Testcontainers, needs Docker): `cd backend && mvn verify`
- Naming: `*Test` = unit/slice (Surefire); `*IT` = integration/e2e (Failsafe).
- Never run e2e tests on every build; they run in a dedicated CI job.

## Code style
- Layers: `boundary` (controllers), `service`, `data` (JPA), `domain` (rules, exceptions).
- Controllers contain no business rules. Rules live in `domain`/`service` and are unit-tested.
- Constructor injection; no field injection. Time via injected `Clock`, never `LocalDateTime.now()`.
- Spring Boot 4 test API (`@MockitoBean`, not `@MockBean`).

## Test rules
- Every story needs: Gherkin scenario(s) for acceptance criteria, unit tests for the business rules.
- A test must be able to fail: assert the requirement, not whatever the code returns.
- Do not edit existing tests to make a change pass without explaining why in the PR.
- Use synthetic data only.

## Definition of done
Story branch named `<JIRA-KEY>-short-name`; PR references the key; CI green (build, tests, quality gate);
one human approval; acceptance scenarios linked to the story in Xray.

## Boundaries
- Never commit secrets or credentials. Never merge: a human approves every PR.
- Do not change CI, quality gate or branch protection without a human asking for it.
