> Status: Draft for review, not approved. Prepared 2026-12-07.

# Data model: WW-86 — Account administration

Proposed, pending review. Migration: **next free Flyway version at merge time (V9 is taken by PR #84).**

## Existing (unchanged)

- `membership (subject, role)` PK, `organization_id`, `department_id`, `created_at` — `V3`, `V6`.
- `invitation (id)`, `authentik_invitation`, `email`, `role`, `organization_id`, `department_id`, `invited_by`, `status ∈ {PENDING, ACCEPTED, REVOKED}`, `expires_at`, `accepted_subject`, `created_at`; unique `lower(email)` where `PENDING` — `V3`.

## New: `account`

| Column | Type | Notes |
| --- | --- | --- |
| `subject` | varchar(64) PK | Authentik user UUID (`sub`); same key as `membership.subject` |
| `status` | varchar(16) NOT NULL | `ACTIVE`, `DEACTIVATED` (CHECK) |
| `deactivated_at` | timestamptz NULL | set with status |
| `deactivated_by` | varchar(64) NULL | admin subject |
| `idp_disabled_at` | timestamptz NULL | null while the Authentik step is pending |
| `updated_at` | timestamptz NOT NULL | |

- Row created lazily (on first admin operation) or by backfill from distinct `membership.subject` in the migration; both acceptable, backfill preferred so the lock row always exists for the concurrency contract.
- `JdbcMembershipService.findBySubject` excludes subjects whose `account.status = 'DEACTIVATED'`. Every existing consumer then sees "no membership" → no authority (`ProvisionedJwtConverter`, `TenantContextFilter`).
- Memberships are kept for attribution (BR19) and audit.

## Derived statuses shown to the admin (subject to Q1)

| Shown | Rule |
| --- | --- |
| Pending | invitation `PENDING` and `expires_at > now` |
| Expired | invitation `PENDING` and `expires_at <= now` [NEEDS CLARIFICATION: shown or hidden (Q1)] |
| Active | at least one membership and `account.status` absent or `ACTIVE` |
| Deactivated | `account.status = DEACTIVATED`; plus "identity provider pending" when `idp_disabled_at` is null |

## State transitions

```text
(invited) PENDING --accept--> ACTIVE --deactivate (no active trip)--> DEACTIVATED
PENDING --expires--> (expired)        ACTIVE --deactivate (active trip)--> refused, unchanged
DEACTIVATED --reactivate--> [NEEDS CLARIFICATION: not in any AC (Q5)]
```

## Consumed (not owned)

- Booking (WW-30): status, person, department, interval. Cancellation by WW-31 semantics.
- Trip (WW-87): active trip per person.
