> Status: Draft for review, not approved. Prepared 2026-12-07.

# Implementation Plan: WW-22 — Manage departments and employees

**Branch**: `WW-22-departments` | **Date**: 2026-12-07 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/WW-22-departments/spec.md`

Every engineering choice below is **proposed, pending review**. Product points stay open in [review-questions.md](review-questions.md).

## Summary

Add department creation and listing, and declarative placement of an employee (department plus explicit roles) to the existing `organization` module, with BR19 expressed as a contract: booking stores the department at booking time and nothing ever re-attributes it. Extend the tenant-isolation safety net (RLS) to `department`. No change to sign-in or provisioning behaviour.

## Technical Context

**Language/Version**: Java 21, Spring Boot 4 (backend); TypeScript, React (frontend).

**Primary Dependencies**: Spring Security (BFF session and bearer, ADR 0014), `JdbcClient`, Flyway, springdoc; Cucumber, Testcontainers, ArchUnit, Playwright.

**Storage**: PostgreSQL 18 with row-level security; app connects as non-owner `workwheels_app` (ADR 0016 addendum).

**Testing**: JUnit unit tests (`make test`); Testcontainers integration and Cucumber (`make integration`); Playwright (`make e2e`); frontend tests (`make frontend-build`).

**Target Platform**: Linux server, Compose (ADR 0015).

**Project Type**: web service plus SPA.

**Performance Goals**: none specific; not on an SLO path (SLO1 measures booking).

**Constraints**: domain code free of Spring/JPA; cross-module access only via `organization.api`; RLS fail-closed; synthetic data only.

**Scale/Scope**: representative workload 3 organizations, 6 departments (ADR 0017); no scale concern.

### What exists (cited)

- Memberships keyed by subject and role: `organization/JdbcMembershipService.java:15-51`; PK `(subject, role)`: `V6__multiple_roles_per_identity.sql:3-4`.
- Read-only `MembershipService` port in `organization/api/MembershipService.java`; `Membership` record has `departmentId`, `departmentName` (`organization/api/Membership.java`).
- Departments: `V3__identity.sql:12-17`; default department `V8__default_department.sql`; created with an organization `Organizations.java:22-38`; `departmentBelongsTo` `Organizations.java:77-83`.
- Grant policy for invitations only: `InvitationService.java:194-229` (ADMIN invites FLEET_MANAGER/CLIENT_MANAGER; FLEET_MANAGER invites CLIENT_MANAGER/TECHNICIAN; CLIENT_MANAGER invites EMPLOYEE in own organization; nobody invites ADMIN).
- Roles refreshed from the database on every request: `iam/ProvisionedSessionFilter.java` (class comment), `iam/ProvisionedJwtConverter.java:44-64`.
- Tenant scope: `iam/TenantContextFilter.java:61-93` (FLEET_MANAGER/TECHNICIAN all; CLIENT_MANAGER/EMPLOYEE one organization; ADMIN none); bound per transaction by `organization/TenantTransactionManager.java`.
- RLS only on `vehicle`, `vehicle_attribute`: `V7__tenant_row_level_security.sql`.
- Route gates: `iam/SecurityConfiguration.java:86-137`.
- Problem Details: `api/Problems`; provisioning handler `organization/web/ProvisioningExceptionHandler.java` (uses `400 INVALID_REQUEST`).
- Client manager page: `app/frontend/src/pages/Areas.tsx:209-217`.

## Constitution Check

| Principle | Status | Note |
| --- | --- | --- |
| 1. QA process: Gherkin ACs, unit tests for domain logic, integration tests for adapters | PASS (planned) | [test-strategy.md](test-strategy.md); AC3 integration test depends on WW-30 (Q6): recorded, not resolved |
| 2. Domain isolation | PASS | `RoleGrantPolicy` framework-free; consumers use `organization.api` only; ArchUnit unchanged |
| 3. Scope: only requested features | PASS with open points | Rename/delete/default change excluded; grantable roles (Q1) and last-manager rule (Q7) open |
| 4. Testing integrity | PASS | Oracles from Jira AC and BR19, not from the implementation |
| 5. Secrets and privacy | PASS with open point | Synthetic data; employee e-mail exposure in the list is Q8 |

Gate result: no violation; open decisions recorded. Re-checked after design: unchanged.

## Project Structure

### Documentation (this feature)

```text
specs/WW-22-departments/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/
│   ├── departments-api.md      # REST, owned here
│   └── organization-api.md     # in-process, owned here; BR19 note for WW-30
├── tasks.md
├── test-strategy.md
├── traceability.md
├── review-questions.md
└── checklists/requirements.md
```

### Source Code (proposed placement)

```text
app/backend/src/main/java/pt/ua/workwheels/
├── organization/api/
│   ├── DepartmentRef.java            # new
│   ├── DepartmentQuery.java          # new
│   └── MembershipService.java        # + bookingDepartmentOf(subject)
├── organization/domain/
│   └── RoleGrantPolicy.java          # new, no Spring; reused by InvitationService.authorize
├── organization/
│   ├── Departments.java              # new, JdbcClient, implements DepartmentQuery
│   └── JdbcMembershipService.java    # + place(...) and bookingDepartmentOf
├── organization/web/
│   └── MembershipController.java     # new: /departments, /memberships
└── iam/SecurityConfiguration.java    # + CLIENT_MANAGER gates (shared file, coordinate with WW-85)
app/backend/src/main/resources/db/migration/
└── V<next free at merge>__department_row_level_security.sql   # V9 is taken by PR #84
app/backend/src/test/...
├── organization/domain/RoleGrantPolicyTest.java
├── organization/DepartmentsIT.java, PlacementIT.java, OrganizationTenantIsolationIT.java
├── acceptance/OrganizationSteps.java
└── resources/features/organization/departments.feature
app/frontend/src/pages/Areas.tsx       # ClientArea: Departments and Members panels
app/e2e/tests/departments.spec.ts
```

**Structure Decision**: extend the existing `organization` module in its current style (research R1).

## Design

### Placement (AC2, AC4)

`PUT /api/v1/memberships/{subject}` in one transaction:
1. Resolve the caller's organization from his `CLIENT_MANAGER` membership.
2. Lock the subject's rows in that organization `FOR UPDATE`; none: `404 MEMBER_NOT_FOUND`.
3. Check `departmentId` belongs to the organization (`departmentBelongsTo`); else `404 DEPARTMENT_NOT_FOUND`.
4. `RoleGrantPolicy` decides which requested roles the caller may set (Q1); any other requested role: `403`.
5. Insert missing roles (`ON CONFLICT (subject, role) DO NOTHING`), delete removed grantable roles, set `department_id` on all remaining rows of the subject.
6. Last-manager guard if Q7 requires it.

### BR19

No booking code here. The organization side guarantees: placement never touches bookings; `bookingDepartmentOf` returns the current department; the contract in [contracts/organization-api.md](contracts/organization-api.md) §2 tells WW-30 to store it at booking time and count/charge by it.

### Isolation (AC5)

Three layers: route gate `CLIENT_MANAGER`; explicit organization filter from the caller's membership on every query; RLS on `department` (and on `membership` if Q10 approves). Identity lookups that run before a scope exists move under `TenantContext.system(...)` (research R6), otherwise `/api/v1/me` loses the department name and admin invitations fail.

### Concurrency (ADR 0003)

Row locks only, no application locks: see research R4. Move versus booking ordering is proposed in the contract and must be agreed with the WW-30 owner (Q5).

## Risks

| Risk | Mitigation |
| --- | --- |
| RLS on `department` breaks `/me` department name and admin invitations (scope-less reads) | System scope for identity lookups; regression tests `ProvisioningIT`, `BrowserSessionTest` must stay green |
| `SecurityConfiguration`, `InvitationService` also changed by WW-85/WW-86 (both In Progress) | Small additive edits; rebase late; tell their owners |
| AC3 cannot be fully proved before WW-30 exists | Q6; keep Xray Test blocked, do not claim AC3 |
| Grantable-role split undecided (Q1) | Implement `RoleGrantPolicy` as one table; values follow the decision |
| Two departments for one person through other code paths (invitations bind a department per role) | Placement rewrites all rows; test the invariant |
| Flyway number collision | Take the next free version at merge (V9 taken by PR #84) |

## Complexity Tracking

No constitution violation to justify.
