> Status: Draft — review consolidated 2026-12-07; not approved. Pending: see `spec.md` status line.

# Quickstart: how a reviewer verifies WW-86 later

Nothing here modifies state outside a local test stack. Run in the task worktree, once implemented.

## Read before running

1. `spec.md` (Decisions table with provenance), `review-questions.md` (what is still pending), `traceability.md` (scenario → test).
2. Check which Pending PO approvals (WW86-D03, WW86-D04, D-WW22-02) and the ADR 0014 amendment were approved before judging the related scenarios.

## Checks (as defined in CONTRIBUTING.md)

```bash
make test             # unit: role policy matrix, deactivation guard, status derivation
make integration      # Testcontainers: role gate, deactivation transaction, reconciliation, two-tenant, concurrency
make frontend-build   # typecheck + build of the admin pages
make e2e              # Playwright + axe: list, deactivate, role change, sign-in refused, health page
```

## What to look at

- Cucumber features tagged `@REQ_WW-86` and their reports.
- `BrowserSessionTest` / `SecurityApiTest`: next request after deactivation and after a role change, both paths.
- Concurrency IT output: no run with a deactivated account and an active trip or new booking.
- Reconciliation IT: pending → done after the Authentik stub recovers, also after restart.
- Authentik admin UI (local stack, read-only look): the deactivated user is inactive.
- PR evidence follows `qa/handoff-contract.md`.
