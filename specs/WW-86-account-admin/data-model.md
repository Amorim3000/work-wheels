> Status: Draft — review consolidated 2026-12-07; not approved. Pending: see `spec.md` status line.

# Data model: WW-86 — Account administration

Engineering recommendation (WW86-E01, WW86-E02). Migration: **one migration named "account status", taking the next free Flyway number at rebase** (XD-20; origin/main has V1–V8, PR #84 adds V9).

## Existing (unchanged)

- `membership (subject, role)` PK, `organization_id`, `department_id`, `created_at` — `V3`, `V6`. Unique `(subject, role)` kept.
- `invitation (id)`, `authentik_invitation`, `email`, `role`, `organization_id`, `department_id`, `invited_by`, `status ∈ {PENDING, ACCEPTED, REVOKED}`, `expires_at`, `accepted_subject`, `created_at`; unique `lower(email)` where `PENDING` — `V3`.

## New: `account`

| Column | Type | Notes |
| --- | --- | --- |
| `subject` | varchar(64) PK | Authentik user UUID (`sub`); same key as `membership.subject` |
| `status` | varchar(16) NOT NULL | `ACTIVE`, `DEACTIVATED` (CHECK) |
| `email` | varchar NULL | profile data for the admin list; origin per Q16 |
| `display_name` | varchar NULL | idem |
| `deactivated_at` | timestamptz NULL | set with status |
| `deactivated_by` | varchar(64) NULL | admin subject |
| `idp_sync` | varchar(16) NOT NULL DEFAULT `NONE` | `NONE`, `PENDING`, `DONE` (CHECK) |
| `idp_attempts` | int NOT NULL DEFAULT 0 | for backoff |
| `idp_last_attempt_at` | timestamptz NULL | |
| `idp_last_error` | varchar NULL | short code only, no secrets |
| `version` | bigint NOT NULL | optimistic check where useful |

- **Creation:** backfill from distinct `membership.subject` (`ACTIVE`, `NONE`); later rows created by invitation binding and ADMIN provisioning in the same transaction as the membership (contract with WW-85).
- **Status belongs to the account**, not to memberships. Memberships, bookings, trips and charges are never deleted (BR19, audit).
- **Gate:** `findBySubject` returns nothing for a `DEACTIVATED` account; `bindInvitation` and `provisionAdmin` do nothing for it; the role gate checks the account first.
- **No RLS:** no tenant column; read by the role gate and the admin routes only (XD-16 covers tenant tables).
- **Lock row:** `account` is the first row in the XD-17 order; deactivation and role changes take it `FOR UPDATE`, booking creation and trip start `FOR SHARE`.

## Statuses shown to the admin (WW86-E05)

| Shown | Rule |
| --- | --- |
| Pending | invitation `PENDING` and `expires_at > now` |
| Expired | invitation `PENDING` and `expires_at <= now` |
| Active | account `ACTIVE` |
| Deactivated | account `DEACTIVATED` and `idp_sync = DONE` |
| Deactivated — synchronization pending | account `DEACTIVATED` and `idp_sync = PENDING` |

An accepted invitation is not listed separately: its account is. A `REVOKED` invitation is not listed.

## State transitions

```text
invitation PENDING --accepted (binding)--> account ACTIVE
invitation PENDING --expires_at passes--> shown Expired (row unchanged)
account ACTIVE --deactivate, no active trip, not last CM--> DEACTIVATED (idp_sync PENDING) --Authentik ok--> DEACTIVATED (idp_sync DONE)
account ACTIVE --deactivate with active trip / last CM--> refused, unchanged
DEACTIVATED --> no transition back (reactivation out of scope, WW86-E08)
```

## Consumed (not owned)

- Booking (WW-30): person, department (stored at acceptance, BR19), interval, status. Cancellation by WW-31 semantics.
- Trip (WW-87/WW-88): active trip per person; "ended" per WW-88.
- Deposit hold (WW-87/billing): P-4 reconciliation on cancellation.
