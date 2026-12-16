> Status: **In implementation** (2026-12-16). PO decisions of 2026-12-14 and 2026-12-16 are applied: [decisions.md](decisions.md). Go-ahead: the PO's statement recorded there, not a formal review. Independent human review and QA verification: pending.

> **Out of scope (PO, 2026-12-14):** everything under "Proposed changes", "Normalization" and invariants 2, 3 and 6. WW-85 adds **no migration**. It only reads `account.status`.

# Data model: WW-85

The domain model has no Spring or JPA. Existing tables are cited from `origin/main` (V3, V8) and the stack `origin/WW-91-integration-base` (V15, V16, V17).

## Existing tables used

| Table | Columns used | Ref |
| --- | --- | --- |
| `organization` | `id`, `name`, `kind` (OPERATOR/CLIENT) | V3 |
| `department` | `organization_id`, `is_default` (one per organization) | V3, V8 |
| `invitation` | `id`, `authentik_invitation`, `email`, `role`, `organization_id`, `department_id`, `invited_by` (NOT NULL), `status` PENDING/ACCEPTED/REVOKED, `expires_at`, `accepted_subject`; partial unique index on `lower(email)` where PENDING | V3; RLS on stack V16 |
| `membership` | `(subject, role)`, organization, department | V3, V6 |
| `account` (stack) | `subject`, `status` ACTIVE/DEACTIVATED, `email`, `organization_id`, `holds_admin`, `idp_sync` | V15, V17, V18 |

## Proposed changes (one migration, named by purpose; number taken at rebase, first free on the composed tree is V22, re-check)

Migration purpose: "organization e-mail domains and invitation source".

### `organization_domain` (new, Proposed W85-Q1, Q4)

| Column | Type | Constraint |
| --- | --- | --- |
| `domain` | `varchar(253)` | PRIMARY KEY; `CHECK (domain = lower(domain))`; `CHECK (domain ~ '^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+$')` (ASCII LDH, at least two labels) |
| `organization_id` | `uuid` | NOT NULL, FK `organization(id)`; trigger or service check that the organization is `kind = 'CLIENT'` (the operator organization has no domain, W85-Q2) |
| `created_at` | `timestamptz` | NOT NULL default `now()` |
| `created_by` | `varchar(64)` | NOT NULL, subject of the Fleet Manager |

Indexes: PK covers the registration lookup; `ix_organization_domain_org (organization_id)` for listing. The primary key makes "one domain, one organization" a database fact, so concurrent allocations cannot both succeed (SC-003).

RLS (XD-16): ENABLE + FORCE; policy shaped as V7/V16: a client scope sees rows of its own organization; operator roles see all; no scope sees none. The registration lookup runs in a bounded system-scope transaction (same pattern as `JdbcMembershipService.findBySubject` on the stack), selecting by exact `domain` only. The deny list of public mailbox providers is configuration (`work-wheels.registration.denied-domains`), not a table.

### `invitation.source` (new column, Proposed)

`source varchar(16) NOT NULL DEFAULT 'INVITATION' CHECK (source IN ('INVITATION','DOMAIN'))`. For `DOMAIN` rows `invited_by` holds the fixed system value `system:domain-registration` (no schema change to the NOT NULL column) and `role = 'EMPLOYEE'`, `organization_id` = the domain's organization, `department_id` = its default department, all set by the service. A table check `CHECK (source <> 'DOMAIN' OR role = 'EMPLOYEE')` keeps the invariant in the database (FR-006).

Why a column and not a table: the single PENDING-per-e-mail index, binding, expiry, revoke and compensation already work on this table; a second table would need all of them again and a rule for the two pending rows (W85-Q5).

### Not added

No `account` column (V15 and V17 hold what is needed); no registration-request table (the invitation row is the request); no mail log (counters in metrics only).

## Normalization (service, not SQL)

Input e-mail → `strip`, split at the single `@`, local part lower-cased with `Locale.ROOT` and validated against safe characters (rejecting whitespace, control chars, CRLF, `%0A`/`%0D`, leading/trailing/consecutive dots, `"`, `(`, `)`, `,`, `;`, `<`, `>`), domain → ASCII punycode lower case (`IDN.toASCII(..., USE_STD3_ASCII_RULES)`). The canonical persisted/emailed/Authentik address uses the normalized local part + ASCII punycode domain (matching `bindInvitation` and SMTP without requiring SMTPUTF8). Length caps: ≤ 254 (address), ≤ 253 (domain), ≤ 63 (label), no label starting/ending with `-`. A refused input behaves like an unknown domain (neutral answer). The **throttle key** is derived separately: lower-case ASCII domain + local part cut at the first `+` (`a+b@x` stays a distinct invitation address).

## States

```mermaid
stateDiagram-v2
    [*] --> PENDING: invite() or domain request
    PENDING --> ACCEPTED: first verified sign-in, bindInvitation (one UPDATE)
    PENDING --> REVOKED: expired and replaced, or domain removed, or inviter policy
    ACCEPTED --> [*]
    REVOKED --> [*]
```

`ACCEPTED` and `REVOKED` rows never return to PENDING.

## Invariants

1. At most one PENDING invitation per `lower(email)` (existing index).
2. A DOMAIN invitation is EMPLOYEE in a CLIENT organization's default department.
3. `organization_domain.domain` is globally unique and ASCII lower case.
4. A domain is never re-evaluated after binding: `account.organization_id` is fixed by its first membership (stack V17).
5. A DEACTIVATED account is never given a membership by any path (binding returns empty; stack `JdbcMembershipService.java:181`).
6. A DOMAIN invitation whose domain is removed from the organization is REVOKED in the same transaction as the removal. The registration worker inserts a DOMAIN invitation only while holding `FOR KEY SHARE` on the `organization_domain` row, and removal locks that row `FOR UPDATE` first, so no DOMAIN invitation can be created after the removal commits.
