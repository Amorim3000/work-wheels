> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-15, Q14.

# Data model: WW-22

As built (read from migrations on `origin/main` @ cf86b0f, V1–V8), then the planned change after the review consolidation of 2026-12-07.

## As built

| Table | Columns that matter | Constraints | Source |
| --- | --- | --- | --- |
| `organization` | `id`, `name`, `kind` (`OPERATOR`/`CLIENT`) | `uq_organization_name` | `V3__identity.sql:3-10` |
| `department` | `id`, `organization_id` NOT NULL, `name` varchar(120), `is_default` | `uq_department_name (organization_id, name)` (case-sensitive); `uq_department_default` partial unique: one default per organization | `V3__identity.sql:12-17`, `V8__default_department.sql:3-4` |
| `membership` | `subject` varchar(64), `role`, `organization_id` NULL for `ADMIN`, `department_id` NULL, `created_at` | PK `(subject, role)`; role check | `V3__identity.sql:19-26`, `V6__multiple_roles_per_identity.sql:3-4` |
| `invitation` | `email`, `role`, `organization_id`, `department_id`, `status`, `accepted_subject` | one pending per e-mail | `V3__identity.sql:28-42` |

Observations:
- No row-level security on `organization`, `department`, `membership` or `invitation`; V7 covers only `vehicle` and `vehicle_attribute` (`V7__tenant_row_level_security.sql:8-21`).
- No "active" or status column on `membership`. "Duplicate active membership" (AC4) is already impossible per `(subject, role)` because of the PK; deactivation (WW-86) introduces the active/inactive state on a separate `account` entity, not on each membership.
- `department_id` lives on each role row, so two rows of one subject could point at different departments. Nothing enforces one department per person.
- "One client organization per account" (ADR 0016 amendment) is not enforced in the database.
- New client organizations get a `General` default department (`Organizations.java:33-37`).

## Planned

### Department

No new column from this story; the `quota` column (NOT NULL) is WW-23's, and a department created here starts at quota = F through WW-23's rule (DEC-20). Validation: name trimmed, 1-120 characters, unique in the organization ignoring case (DEC-14, Engineering recommendation): unique index on `(organization_id, lower(name))` replacing `uq_department_name`. Before creating the index, the migration checks existing rows for case-only duplicates (seed data has none known; verify at rebase).

### Membership

No new column, no new table (smallest change that meets the ACs).

Invariant kept by the placement service and checked by tests: all membership rows of one subject within one organization carry the same `department_id` (DEC-11). Roles without employee activity need no artificial department; the department used for bookings is the affiliation of a subject holding `EMPLOYEE`. Alternative, not chosen: split into `member(subject, organization_id, department_id)` plus `member_role(subject, role)`, which makes the invariant structural but rewrites the code paths of WW-85 (provisioning, `bindInvitation`), which is In Progress by another developer. See research.md R2.

Duplicate guard: the existing PK `(subject, role)` is the final guard and stays (DEC-12); inserts use `ON CONFLICT (subject, role) DO NOTHING` as `provisionAdmin` already does (`JdbcMembershipService.java:128-131`).

### Account (owned by WW-86, consumed here)

One row per subject, carrying active/inactive and the minimal profile (name, e-mail) shown in the member list (DEC-16). WW-22 uses it as the first lock of placement and role changes and of the last-manager check (XD-17). Schema and backfill are WW-86's.

### Row-level security (migration named by purpose; number taken at rebase, XD-20)

- `department`, `membership`, `invitation`: `ENABLE` + `FORCE` + policy identical in shape to `vehicle_tenant` (`app.cross_organization = 'on'` or `organization_id = app.organization_id`). `membership` rows of `ADMIN` (no organization) are visible only in cross-organization scope.
- `organization`: same shape on `id = app.organization_id`.
- Identity lookups that run before a tenant exists, and the three admin reads, use a bounded system scope (research R6). XD-16.
- Backfills: none of this story's migrations backfills data. Any migration that does (as WW-23's quota and WW-86's account backfills) sets `SET LOCAL app.cross_organization = 'on'` first, because V7 FORCEs RLS on the owner too and counts would read 0, and its FlywayUpgradeIT asserts non-zero results (coordinator decision 2026-12-07).

### Booking attribution (owned by WW-30, stated as a contract)

`booking.department_id` NOT NULL, foreign key to `department(id)`, set at acceptance and never updated (XD-08). No transfer-history table. See [contracts/organization-api.md](contracts/organization-api.md) §2.

## State

A membership has no lifecycle in this story. A placement changes `department_id` and adds or removes the `EMPLOYEE` row; it never creates or deletes the identity, never changes its organization, and never removes the person's only role (Q14, provisional). Account deactivation (WW-86) keeps memberships; the member list shows the person as "Deactivated", read-only, from `account.status` (DEC-19).
