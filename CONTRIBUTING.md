# Contributing to Work Wheels

## Branch and PR workflow

1. Choose a Jira issue in the [WW backlog](https://work-wheels-tqs.atlassian.net/jira/software/projects/WW/boards/1/backlog). Confirm the scope, assignee and acceptance criteria.
2. Branch from **`main`**, which already contains the [merged WW-21 architecture](https://github.com/Amorim3000/work-wheels/pull/22). Name branches `<WW-KEY>-short-description`.
3. Keep commits focused. Reference the Jira key in commits and PR descriptions; do not push directly to `main`.
4. Run backend unit/integration checks, frontend build, strict MkDocs and the security workflow.
5. Business stories need Given/When/Then acceptance coverage, meaningful unit/integration tests and a link to their Jira/Xray Tests. Distinguish test specification from recorded execution.
6. Request at least one independent human approval and confirm required CI checks before merge. No automatic merge or production deployment.

## Architecture principles

- Java 21 and Spring Boot 4, constructor injection, explicit module API boundaries.
- Keep domain logic independent of Spring/JPA/MQTT; use an injected `Clock` for time-sensitive logic.
- Respect the [seven approved ADRs](doc/content/architecture/decisions/index.md). If a design choice changes, document the superseding decision and why.
- Test client isolation, concurrent booking consistency and idempotent external operations where relevant.
- Keep test data synthetic. Never commit passwords, tokens, personal records or production data.

## Review checklist

- [ ] Jira scope, parent epic and intended ownership are clear
- [ ] Relevant ADRs and architectural boundaries preserved
- [ ] Acceptance criteria are independently testable and not merely UI descriptions
- [ ] Unit/integration and relevant Cucumber/E2E tests added or updated
- [ ] Jira/Xray links recorded; only real executions shown as evidence
- [ ] No secrets or cross-tenant data leaks
- [ ] CI green at the current commit; branch protection and human review respected
- [ ] AI assistance declared and independently reviewed where required by TQS
