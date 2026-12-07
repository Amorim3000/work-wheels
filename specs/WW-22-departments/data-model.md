> Status: Draft for review, not approved. Prepared 2026-12-07.

# Data model: WW-22

As built (read from migrations on `origin/main` @ cf86b0f), then the proposed change. Proposed items are pending review.

## As built

| Table | Columns that matter | Constraints | Source |
| --- | --- | --- | --- |
| `organization` | `id`, `name`, `kind` (`OPERATOR`/`CLIENT`) | `uq_organization_name` | `V3__identity.sql:3-10` |
| `department` | `id`, `organization_id` NOT NULL, `name` varchar(120), `is_default` | `uq_department_name (organization_id, name)` (case-sensitive); `uq_department_default` partial unique: one default per organization | `V3__identity.sql:12-17`, `V8__default_department.sql:3-4` |
| `membership` | `subject` varchar(64), `role`, `organization_id` NULL for `ADMIN`, `department_id` NULL, `created_at` | PK `(subject, role)`; role check | `V3__identity.sql:19-26`, `V6__multiple_roles_per_identity.sql:3-4` |
| `invitation` | `email`, `role`, `organization_id`, `department_id`, `status`, `accepted_subject` | one pending per e-mail | `V3__identity.sql:28-42` |

Observations:
- No row-level security on `organization`, `department`, `membership` or `invitation`; V7 covers only `vehicle` and `vehicle_attribute` (`V7__tenant_row_level_security.sql:8-21`).
- No "active" or status column on `membership`. "Duplicate active membership" (AC4) is already impossible per `(subject, role)` because of the PK; deactivation (WW-86) will introduce the inactive state.
- `department_id` lives on each role row, so two rows of one subject could point at different departments. Nothing enforces one department per person.
- "One client organization per account" (ADR 0016 amendment) is not enforced in the database.
- New client organizations get a `General` default department (`Organizations.java:33-37`).

## Proposed (pending review)

### Department

No new column. Validation: name trimmed, 1-120 characters, unique in the organization. Case rule open (Q11); if case-insensitive uniqueness is approved, add a unique index on `(organization_id, lower(name))` in the same migration.

### Membership

No new column, no new table (smallest change that meets the ACs).

Invariant kept by the placement service and checked by tests: all membership rows of one subject within one organization carry the same `department_id`. Proposed alternative, not chosen: split into `member(subject, organization_id, department_id)` plus `member_role(subject, role)`, which makes the invariant structural but rewrites the code paths of WW-85 (provisioning, `bindInvitation`), which is In Progress by another developer. See research.md R2.

Duplicate guard: the existing PK `(subject, role)` is the final guard; inserts use `ON CONFLICT (subject, role) DO NOTHING` as `provisionAdmin` already does (`JdbcMembershipService.java:128-131`). When WW-86 adds an inactive state, the guard must become a partial unique index over active rows; that change is WW-86's (Q2).

### Row-level security (next free Flyway version at merge time; V9 is taken by PR #84)

- `department`: `ENABLE` + `FORCE` + policy identical in shape to `vehicle_tenant` (`app.cross_organization = 'on'` or `organization_id = app.organization_id`).
- `membership`: open (Q10). Proposal: same policy, with rows of `ADMIN` (no organization) visible only in cross-organization scope, and every identity lookup (`findBySubject` from authentication and the tenant filter) wrapped in `TenantContext.system(...)`.

### Booking attribution (owned by WW-30, stated as a contract)

`booking.department_id` NOT NULL, foreign key to `department(id)`, set at acceptance and never updated. See [contracts/organization-api.md](contracts/organization-api.md) §2.

## State

A membership has no lifecycle in this story. A placement changes `department_id` and the set of `(subject, role)` rows; it never creates or deletes the identity.
