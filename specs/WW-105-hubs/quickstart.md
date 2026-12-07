> Status: Draft — review consolidated 2026-12-07; not approved.

# Quickstart: how a reviewer verifies WW-105 (after implementation)

Nothing here is a result; these are the checks a reviewer will run once the story is implemented. No command below modifies data outside the test containers it starts; do not run anything against staging.

## Prerequisites

Docker available; the worktree's own `WW_BASE_PROJECT` if a local stack is used.

## Checks

| Command | Will prove | Expected once implemented |
| --- | --- | --- |
| `make test` | `CapacityRule` boundary table (5/6, 80/79/70/60/59), `Hub` validation, `ArchitectureTest` (organization domain purity, no organization → fleet import) | PASS |
| `make integration` | migration from the previous version, RLS on `hub`, two-tenant isolation, concurrency on the last place and on BR23, seed shape, Cucumber `@REQ_WW-105` | PASS |
| `make frontend-build` | hub page compiles, unit tests | PASS |
| `make e2e` | operator hub journey with axe (no critical/serious findings) | PASS |

## What to look at

1. `CapacityRule` and its test: values match [contracts/capacity-check.md](contracts/capacity-check.md) boundary table, compared in integer arithmetic.
2. Concurrency ITs: real parallel transactions; assertions on persisted rows (I1–I4 in [data-model.md](data-model.md)), not only on responses.
3. Every `HubCapacity` method is `MANDATORY`; the lock order matches the contract.
4. RLS: `hub` has `ENABLE` + `FORCE` + policy; the two-tenant test fails if the policy is dropped (negative control).
5. OpenAPI (`/v3/api-docs`) lists the hub routes and the `HUB_*` problem codes.
6. Seed manifest log line shows the new profile, `hubs=4` and the placed/active counts from [research.md R6](research.md).
7. Lock acquisition matches XD-17 ([contracts/capacity-check.md §5](contracts/capacity-check.md)); no `TenantContext.system(...)` inside a running transaction.
8. Items still Pending PO approval (XD-04, XD-05, XD-12) were not implemented beyond literal BR23.
