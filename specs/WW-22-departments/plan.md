> Status: Draft — review consolidated 2026-12-07, team answers incorporated 2026-12-11; not approved. Pending: approval of spec and plan (QA Manual §2.3), XD-15, XD-08, Q14; developer contracts XD-16, XD-17.

# Implementation Plan: WW-22 — Manage departments and employees

**Branch**: `WW-22-departments` | **Date**: 2026-12-07 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/WW-22-departments/spec.md`

Engineering choices below follow the review consolidation of 2026-12-07; decision ids (DEC-nn) and provenance are in [spec.md](spec.md#decisions), history in [review-questions.md](review-questions.md).

## Summary

Add department creation and listing, and declarative placement of an employee (department plus the `EMPLOYEE` role) to the existing `organization` module, through one membership policy and service shared with WW-86. BR19 is a contract: booking (WW-30) stores the department at acceptance and nothing re-attributes it. Extend RLS to `organization`, `department`, `membership` and `invitation` (XD-16). Sign-in and provisioning keep their behaviour, except the coordinated change that makes local memberships the role authority (DEC-09, with WW-85/WW-86, after the ADR amendment).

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
- Roles on every request: `iam/ProvisionedJwtConverter.authorities` returns the Authentik-claimed roles that also have a local membership (`ProvisionedJwtConverter.java:44-50`); `iam/ProvisionedSessionFilter` repeats it per request with the session's original ID-token claims. A local removal takes effect on the next request; a local addition does not (DEC-09).
- Tenant scope: `iam/TenantContextFilter.java:61-93` (FLEET_MANAGER/TECHNICIAN all; CLIENT_MANAGER/EMPLOYEE one organization; ADMIN none); bound per transaction by `organization/TenantTransactionManager.java`.
- RLS only on `vehicle`, `vehicle_attribute`: `V7__tenant_row_level_security.sql`.
- Route gates: `iam/SecurityConfiguration.java:86-137`.
- Problem Details: `api/Problems`; provisioning handler `organization/web/ProvisioningExceptionHandler.java` (uses `400 INVALID_REQUEST`).
- Client manager page: `app/frontend/src/pages/Areas.tsx:209-217`.

## Constitution Check

| Principle | Status | Note |
| --- | --- | --- |
| 1. QA process: Gherkin ACs, unit tests for domain logic, integration tests for adapters | PASS (planned) | [test-strategy.md](test-strategy.md); AC3 integration test depends on the real WW-30 implementation; AC3 not claimed before it |
| 2. Domain isolation | PASS | `MembershipPolicy` framework-free; consumers use `organization.api` only; ArchUnit unchanged |
| 3. Scope: only requested features | PASS with pending approvals | Rename/delete/default change excluded; last-manager rule (DEC-08) and role-removal effects (DEC-10, XD-15c) pending PO approval; Q14 open |
| 4. Testing integrity | PASS | Oracles from Jira AC and BR19, not from the implementation |
| 5. Secrets and privacy | PASS | Synthetic data; member list shows name and e-mail to the client manager of the same organization only (DEC-16) |

Gate result: no violation; pending approvals recorded.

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
│   └── MembershipPolicy.java         # new, no Spring; the one actor x role matrix (XD-15), shared with WW-86 and InvitationService.authorize
├── organization/
│   ├── Departments.java              # new, JdbcClient, implements DepartmentQuery; creation: organization FOR SHARE, quota = F via WW-23's rule
│   └── JdbcMembershipService.java    # + place(...), shared changeRoles(...) used by WW-86, bookingDepartmentOf, last-manager guard
├── organization/web/
│   └── MembershipController.java     # new: /departments, /memberships
└── iam/SecurityConfiguration.java    # + CLIENT_MANAGER gates (shared file, coordinate with WW-85)
app/backend/src/main/resources/db/migration/
├── V<next free at rebase>__organization_tables_row_level_security.sql   # RLS on organization, department, membership, invitation
└── V<next free at rebase>__department_name_case_insensitive_unique.sql   # may be the same migration; numbers are taken at rebase (XD-20)
app/backend/src/test/...
├── organization/domain/MembershipPolicyTest.java
├── organization/DepartmentsIT.java, PlacementIT.java, LastClientManagerIT.java, OrganizationTenantIsolationIT.java
├── acceptance/OrganizationSteps.java
└── resources/features/organization/departments.feature
app/frontend/src/pages/Areas.tsx       # ClientArea: Departments and Members sections (SectionedArea, DEC-23)
app/e2e/tests/departments.spec.ts
```

**Structure Decision**: extend the existing `organization` module in its current style (research R1).

## Design

### Placement (AC2, AC4)

`PUT /api/v1/memberships/{subject}` in one transaction, tenant scope set before it starts:
1. Resolve the caller's organization from his `CLIENT_MANAGER` membership (explicit filter, also when he holds an operator role).
2. Lock the subject's `account` row `FOR UPDATE` (WW-86 entity), then the subject's membership rows in that organization; none: `404 MEMBER_NOT_FOUND` (XD-17 order `account → membership`).
3. Check `departmentId` belongs to the organization; else `404 DEPARTMENT_NOT_FOUND`.
4. `MembershipPolicy` (built here, shared with WW-86): the caller may manage only `EMPLOYEE`, never his own roles; any other role in the request or a self-target: `403 TARGET_NOT_ALLOWED` (shared code set, [contracts/departments-api.md](contracts/departments-api.md)). Roles outside his authority are left as they are. Deactivated target: `409 ACCOUNT_DEACTIVATED` (DEC-19).
5. Add `EMPLOYEE` (`ON CONFLICT (subject, role) DO NOTHING`) or remove it; set `department_id` on all remaining rows of the subject. Removing the only role: refused per Q14 (provisional).
6. Removing `EMPLOYEE` applies DEC-10 (Pending PO approval, XD-15c): trip in progress → `409 ACTIVE_TRIP`; otherwise cancel the person's bookings not yet started (future and open start window), free, through `organization.api.PersonBookingsPort.cancelBookingsWithoutTrip` (defined by WW-86, implemented by `booking`; `Propagation.MANDATORY`), in the same transaction; `organization` never imports `booking` (Table 4.4). This is the only role removal that touches bookings. Bookings do not exist on main before WW-30, so the call is wired when WW-30/WW-31 provide that operation (Developer contract).
7. Last-manager guard (shared with WW-86 role changes and deactivation): when the operation removes `CLIENT_MANAGER` or deactivates an account holding it, lock the organization row `FOR UPDATE` after the account (`account → organization`), count active client managers, refuse `409 LAST_CLIENT_MANAGER` if none would remain.

The WW-86 endpoint `PUT /api/v1/admin/accounts/{subject}/roles` calls the same service with the admin or fleet manager as actor; it never changes departments. It has its own route rule allowing ADMIN and FLEET_MANAGER (declared before WW-86's `/api/v1/admin/**` → ADMIN rule); `MembershipPolicy` then enforces the matrix (ADMIN → FLEET_MANAGER, CLIENT_MANAGER; FLEET_MANAGER → CLIENT_MANAGER, TECHNICIAN). Fleet managers change roles only through that endpoint; the routes of this story stay client-manager only.

### Department creation and quota (DEC-20)

`POST /api/v1/departments` in one transaction: lock the caller's organization row `FOR SHARE`, read F (allocated vehicles) under that lock through WW-23's initial-quota rule, insert the department with quota = F. Needs WW-23's migration (`department.quota NOT NULL`). Developer contract with WW-23.

### Integration order (coordinator decision 2026-12-07; same text in WW-86 plan)

1. WW-86 `account` migration.
2. WW-22: `MembershipPolicy`, shared role-change service, last-Client-Manager guard, department quota (after WW-23's migration).
3. WW-86: role-change endpoint, account list, deactivation.
4. Later, separate phases (as WW-24): WW-86 T045 (needs WW-30/31/87 merged) and WW-86 Phase 8 health page (needs WW-117).

WW-117 depends on fleet `VehicleRef.organizationId` and WW-22's `MembershipPolicy`.

### Role authority (DEC-09)

Target: business roles come from local memberships on every request, for BFF sessions and bearer tokens; Authentik authenticates; `ADMIN` keeps its explicit Authentik-group assignment plus the local account state; a deactivated account never regains roles through automatic re-provisioning. This changes `ProvisionedJwtConverter`/`ProvisionedSessionFilter` (WW-85 area) and needs an ADR 0014/0018 amendment or a new ADR first. Owner of the change: to be agreed between WW-22, WW-85 and WW-86 (Developer contract). Until then, FR-008 holds for removals only.

### BR19

No booking code here. The organization side guarantees: placement never touches bookings; `bookingDepartmentOf` returns the current affiliation; the contract in [contracts/organization-api.md](contracts/organization-api.md) §2 tells WW-30 to store it at acceptance and count/charge by it (XD-08). No transfer-history table.

### Isolation (AC5)

Three layers: route gate `CLIENT_MANAGER`; explicit organization filter from the caller's client-manager membership on every query; RLS on `organization`, `department`, `membership` and `invitation` (XD-16), same policy shape as V7. Reuse `TenantContext` and `TenantTransactionManager`; the scope exists before the transaction starts; `TenantContext.system(...)` only for the bounded identity lookups that run before the tenant is known (sign-in membership lookup, admin provisioning reads) and the three admin reads listed in research R6, each listed and justified in the PR, never as an authorization shortcut.

### Concurrency (ADR 0003, XD-17)

Row locks only, no distributed or application locks: `account → membership` for placement, `account → organization` for the last-manager check; booking creation (WW-30) takes `account` FOR SHARE. See research R4. Deadlock freedom is not claimed; concurrency tests with independent transactions check each operation.

## Risks

| Risk | Mitigation |
| --- | --- |
| RLS on the organization tables breaks sign-in, `/me`, admin invitations (reads before a scope exists) | Bounded system-scope lookups listed one by one; regression tests `ProvisioningIT`, `BrowserSessionTest`, `TenantContextFilterTest` must stay green |
| `account` row (WW-86) not yet on main | Transfer and last-manager locks depend on it; follow the integration order above (XD-20) |
| `department.quota` (WW-23) not yet on main | Department creation waits for WW-23's migration (DEC-20) |
| DEC-09 needs an ADR change and touches WW-85 code | Do not change role resolution before the ADR amendment is accepted |
| `SecurityConfiguration`, `InvitationService` also changed by WW-85/WW-86 (both In Progress) | Small additive edits; rebase late; tell their owners |
| AC3 cannot be fully proved before WW-30 exists | Q6; keep Xray Test blocked, do not claim AC3 |
| Two role-change endpoints drift apart (WW-22, WW-86) | One `MembershipPolicy` and one service; `MembershipPolicyTest` covers the full matrix |
| Two departments for one person through other code paths (invitations bind a department per role) | Placement rewrites all rows; test the invariant |
| Flyway number collision | Name migrations by purpose; take the next free version at rebase (XD-20) |

## Complexity Tracking

No constitution violation to justify.
