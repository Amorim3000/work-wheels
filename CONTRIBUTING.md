# Contributing to Work Wheels

## Branch and PR workflow

1. Choose a Jira issue in the [WW backlog](https://work-wheels-tqs.atlassian.net/jira/software/projects/WW/boards/1/backlog). Confirm the scope, assignee and acceptance criteria.
2. Branch from **`main`**, which already contains the [merged WW-21 architecture](https://github.com/Amorim3000/work-wheels/pull/22). Name branches `<WW-KEY>-short-description`.
3. Keep commits focused. Reference the Jira key in commits and PR descriptions; do not push directly to `main`.
4. Run `make verify` (see Commands) before asking for review.
5. Business stories need Given/When/Then acceptance coverage, meaningful unit/integration tests and a link to their Jira/Xray Tests. Distinguish test specification from recorded execution.
6. Request at least one independent human approval and confirm required CI checks before merge. No automatic merge or production deployment.

## Commands

All checks are Makefile targets; `make` lists them. Run `make setup` once.

| Target | What it does |
| --- | --- |
| `make format` | Applies mechanical formatting: Java (Spotless, google-java-format AOSP), TypeScript (Prettier), Python (Ruff). The only target that modifies code |
| `make lint` | Checks formatting and static rules, changes nothing (also `tsc --noEmit`) |
| `make test` | Backend unit tests, no Docker needed |
| `make integration` | Backend integration and Cucumber tests: one `mvn verify`, which also runs the unit tests once (Docker needed) |
| `make frontend-build` | Locked install, frontend tests, typecheck, production build |
| `make simulator-test`, `make scripts-test` | Simulator tests; setup script and product-baseline generator tests |
| `make docs-build` | Strict MkDocs build |
| `make verify` (`make check`) | lint + integration + frontend + simulator + scripts + docs, each suite once |
| `make e2e` | Playwright against its own isolated stack (separate from `verify`) |
| `make smoke [SMOKE_URL=https://host] [SMOKE_MODE=release]` | Non-destructive smoke; release mode requires an explicit URL |

Format and lint are blocking: a violation fails `make lint`. Never reformat in the same commit as a behaviour change.

### Working in parallel worktrees

One git worktree per task or review, created from `origin/main` under `worktrees/`, next to a `main/` checkout that stays on `main`. A second copy of the stack needs its own Compose project and ports: `make setup BASE_PROJECT=ww-<task> PORT_OFFSET=10` (the values are remembered in that worktree's `app/.env`), then `make up` / `make reset` act only on that project. `make reset` refuses names that look like a deployment. Layout, migration, cleanup and local-file protection: [local workspace and worktrees](doc/content/development/workspace.md).

## Definition of Done

- [ ] `make verify` passes at the commit under review; real results, not claims
- [ ] Given/When/Then acceptance criteria covered by meaningful tests; Jira/Xray links recorded (execution evidence only when real)
- [ ] Domain boundaries and ADRs preserved; no secrets, personal data or cross-tenant leaks
- [ ] Docs updated at their owner ([information ownership](doc/content/development/information-ownership.md))
- [ ] AI assistance declared and independently reviewed; PR states what is still pending
- [ ] One independent human approval; a human merges. No automatic merge or production deployment

## Architecture principles

- Java 21 and Spring Boot 4, constructor injection, explicit module API boundaries.
- Keep domain logic independent of Spring/JPA/MQTT; use an injected `Clock` for time-sensitive logic.
- Respect the accepted ADRs in the [decision index](doc/content/architecture/decisions/index.md) (the index lists which are superseded). If a design choice changes, document the superseding decision and why.
- Test client isolation, concurrent booking consistency and idempotent external operations where relevant.
- Keep test data synthetic. Never commit passwords, tokens, personal records or production data.

## Peer review

The reviewer checks the Definition of Done above against the exact PR head, the domain boundaries and that tests would fail if the rule were broken. Handoff format: [qa/handoff-contract.md](qa/handoff-contract.md).
