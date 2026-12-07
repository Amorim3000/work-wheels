> Status: Draft for review, not approved. Prepared 2026-12-07.

# Quickstart: how a reviewer verifies WW-86 later

Nothing here modifies state outside a local test stack. Run in the task worktree.

## Read before running

1. `spec.md` (ACs and open markers), `review-questions.md` (what is still open), `traceability.md` (scenario → test).
2. Confirm the decisions Q2–Q4, Q7 and Q9 are recorded as approved before judging the related scenarios.

## Checks (as defined in CONTRIBUTING.md)

```bash
make test             # unit: DeactivationPolicy, RoleChange, status derivation
make integration      # Testcontainers: account repository, membership gate, deactivation transaction, two-tenant, concurrency
make frontend-build   # typecheck + build of the admin pages
make e2e              # Playwright + axe: admin list, deactivate, role change, sign-in refused
```

## What to look at

- Cucumber features tagged `@REQ_WW-86` under `app/backend/src/test/resources/features/iam/` (proposed path) and their reports.
- `BrowserSessionTest` and the new role-change test: next request after the change, both cookie and bearer.
- Concurrency IT output: no run with both an active trip and a deactivated account.
- Authentik admin UI (local stack only, read-only look): the deactivated user is inactive.
- PR evidence follows `qa/handoff-contract.md`.
