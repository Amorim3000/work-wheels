> Status: Draft — review consolidated 2026-12-07; not approved.

# Quickstart: how a reviewer verifies WW-22 (after implementation)

Nothing here modifies the repository. These steps describe a later verification; they are not results.

## Prerequisites

- The branch `WW-22-departments` at the PR head, rebased on `main`, with WW-86's `account` entity available and WW-30 merged for the AC3 integration test.
- Docker available for Testcontainers.

## Checks

| Command | What it should show |
| --- | --- |
| `make test` | `MembershipPolicyTest` and the BR19 rule test pass; `ArchitectureTest` still passes |
| `make integration` | `DepartmentsIT`, `PlacementIT`, `LastClientManagerIT`, `OrganizationTenantIsolationIT`, `Br19TransferIT` (with WW-30), the Cucumber `departments.feature` scenarios tagged `@REQ_WW-22`, and the existing `ProvisioningIT`, `BrowserSessionTest`, `TenantIsolationIT` pass |
| `make frontend-build` | Client area compiles and its tests pass |
| `make e2e` | `departments.spec.ts` passes, with the axe check if the axe dependency exists by then |

## Manual walk-through (local stack, synthetic personas)

1. Sign in as the seeded client manager of one organization; create a department; see it in the list.
2. Open the members list (names and e-mails, not subjects); set a seeded employee's department and the employee role; with the same session of that employee, confirm the next request reflects the change. Try to give `CLIENT_MANAGER`: refused.
3. Sign in as a client manager of a second organization; confirm the first organization's departments and members are absent and that a direct request with their ids returns the same response as an unknown id.
4. BR19: follow the Cucumber scenario for AC3 (needs bookings from WW-30); confirm the existing booking keeps the old department and a new one uses the new department.

Expected contracts: [contracts/departments-api.md](contracts/departments-api.md), [contracts/organization-api.md](contracts/organization-api.md).
