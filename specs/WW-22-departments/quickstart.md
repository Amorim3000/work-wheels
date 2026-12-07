> Status: Draft for review, not approved. Prepared 2026-12-07.

# Quickstart: how a reviewer verifies WW-22 (after implementation)

Nothing here modifies the repository. These steps describe a later verification; they are not results.

## Prerequisites

- The branch `WW-22-departments` at the PR head, rebased on `main`, with WW-30 merged for the AC3 integration test (Q6).
- Docker available for Testcontainers.

## Checks

| Command | What it should show |
| --- | --- |
| `make test` | `RoleGrantPolicyTest` and the BR19 rule test pass; `ArchitectureTest` still passes |
| `make integration` | `DepartmentsIT`, `PlacementIT`, `OrganizationTenantIsolationIT`, the Cucumber `departments.feature` scenarios tagged `@REQ_WW-22`, and the existing `ProvisioningIT`, `BrowserSessionTest`, `TenantIsolationIT` pass |
| `make frontend-build` | Client area compiles and its tests pass |
| `make e2e` | `departments.spec.ts` passes, with the axe check if the axe dependency exists by then |

## Manual walk-through (local stack, synthetic personas)

1. Sign in as the seeded client manager of one organization; create a department; see it in the list.
2. Open the members list; set a seeded employee's department and roles; sign in as that employee and confirm the visible areas match the roles.
3. Sign in as a client manager of a second organization; confirm the first organization's departments and members are absent and that a direct request with their ids returns the same response as an unknown id.
4. BR19: follow the Cucumber scenario for AC3 (needs bookings from WW-30); confirm the existing booking keeps the old department and a new one uses the new department.

Expected contracts: [contracts/departments-api.md](contracts/departments-api.md), [contracts/organization-api.md](contracts/organization-api.md).
