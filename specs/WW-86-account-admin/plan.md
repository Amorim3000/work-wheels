> Status: Draft — review consolidated 2026-12-07; not approved. Pending: see `spec.md` status line.

# Implementation Plan: WW-86 — Account administration

**Branch:** `WW-86-account-admin` | **Spec:** [spec.md](spec.md) | **Research:** [research.md](research.md) | **Status:** Draft, not approved

Engineering choices here are **Engineering recommendations** unless labelled otherwise; product decisions and their provenance are in `spec.md` → Decisions. Open items are in [review-questions.md](review-questions.md).

## Summary

On top of the existing provisioning code: a local `account` per Authentik subject; the role gate switched to local memberships (WW86-D01) with an account-status check before any provisioning; a platform-wide account/invitation list; a deactivation command that, in one local transaction, checks the last Client Manager and active trips, cancels the person's bookings without trip and blocks the account, then disables the Authentik user after commit with a persistent reconciliation; the admin side of the role-change operation shared with WW-22; the admin 403 matrix; an admin health page embedding the WW-117 panel. No new module, broker, cache, distributed lock or state machine.

## Technical context (from the code)

- Java 21, Spring Boot 4, JdbcClient in `organization`, Flyway V1–V8 on `main`; PR #84 (WW-116) adds V9 (XD-20). React + TypeScript; Playwright + axe; Cucumber under `app/backend/src/test/resources/features/`.
- Identity: Authentik via BFF (ADR 0014); roles resolved per request in `iam/ProvisionedJwtConverter` (both paths).
- Tenant isolation: `TenantContextFilter` (ADMIN gets no scope), RLS on `vehicle` (V7); `TenantTransactionManager` applies scope at transaction begin.
- Booking, trip and billing modules do not exist.
- Authentik 2026.8.x on `main`; PR #96 (open) moves to 2026.11.0.

## Constitution check

| Principle | Result | Note |
| --- | --- | --- |
| 1. QA process (Gherkin, unit for domain, IT for adapters) | PASS (design) | Every AC mapped in [traceability.md](traceability.md). |
| 2. Domain isolation | PASS with a risk | Deactivation crosses `organization` and `booking`; port in `organization.api` avoids a cycle (research R5). |
| 3. Feature scope | **OPEN** | WW86-D03, WW86-D04 and D-WW22-02 are Pending PO approval; WW86-D01 needs the ADR 0014 amendment; AC6 refinement confirmation pending. |
| 4. Testing integrity | PASS (design) | A18/A25 kept; A27 wording changes only through the ADR amendment. |
| 5. Secrets and privacy | PASS (design) | Service token stays in the environment; list shows identity, organization, roles, status only; synthetic data. |

Gate: **fails on principle 3 until the pending approvals land.** Tasks that do not depend on them are marked in [tasks.md](tasks.md).

## Module placement (proposed)

```text
app/backend/src/main/java/pt/ua/workwheels/
├── organization/
│   ├── api/
│   │   ├── MembershipService.java        # findBySubject returns nothing for a deactivated account; bind/provision refuse it
│   │   ├── AccountStatus.java            # NEW: isActive(subject) for iam, booking (FOR SHARE variant inside the caller's tx)
│   │   └── PersonBookingsPort.java       # NEW port, implemented by booking (WW-30/31/87): hasActiveTrip, cancelBookingsWithoutTrip
│   ├── account/                          # NEW package: domain (pure rules), application (AccountAdministration), adapter (JDBC)
│   ├── membership/                       # shared policy + role-change operation with WW-22 (whoever lands first builds it)
│   ├── AuthentikClient.java              # + disableUser(subject)
│   └── web/AccountAdminController.java   # NEW: /api/v1/admin/accounts
└── iam/
    ├── ProvisionedJwtConverter.java      # WW86-D01 rule; account check before provisioning
    └── SecurityConfiguration.java        # /api/v1/admin/** -> ADMIN
```

## Data and migrations

- One migration, **named by purpose ("account status"), taking the next free Flyway number at rebase** (XD-20). Details in [data-model.md](data-model.md).
- `account` table with backfill from distinct `membership.subject` (all `ACTIVE`, `idp_sync = NONE`); new accounts created by provisioning (invitation binding and ADMIN provisioning) in the same transaction as the membership.
- No RLS on `account` (no tenant column; read by the role gate and admin routes only).

## Role gate (WW86-D01, waits for the ADR 0014 amendment)

`ProvisionedJwtConverter.authorities`:
1. If the account exists and is deactivated → no authorities; no binding, no provisioning.
2. Business roles = local memberships of the subject.
3. ADMIN = local ADMIN membership **and** admin-group claim. Automatic ADMIN provisioning from the claim: as decided in Q12 (recommendation: only when the subject has no account yet).
4. Invitation binding as today, only for a subject with no memberships and no deactivated account.

`ProvisionedSessionFilter` and `MeController` need no change beyond what `findBySubject` returns. `authentication.md` is updated with the amendment.

## Deactivation flow (WW86-E02)

`POST /api/v1/admin/accounts/{subject}/deactivation` (ADMIN; CSRF on the cookie path). Steps 1–9 in [research.md](research.md) R3. Summary:

| Step | Where | Lock |
| --- | --- | --- |
| Validate actor, target (non-ADMIN, not self) | controller / application | none |
| Read target's client organization; open tx under `Scope.of(org)` | application | none |
| Lock account; idempotent if already deactivated | account adapter | account `FOR UPDATE` |
| Last Client Manager check (if CLIENT_MANAGER) | membership policy | organization `FOR UPDATE` |
| Active trip → 409 | `PersonBookingsPort` (WW-87) | trip rows as WW-87 defines |
| Cancel bookings without trip (future + open window) | `PersonBookingsPort` (WW-31) | booking rows |
| Mark `DEACTIVATED`, `idp_sync = PENDING`; commit | account adapter | — |
| Disable in Authentik after commit; `DONE` on success | `TransactionSynchronization` | — |
| Retry pending syncs | one `@Scheduled` job, backoff | `FOR UPDATE SKIP LOCKED` on the row while updating its sync columns |

Lock order follows XD-17 (account → membership → organization → booking). Booking creation (WW-30) and trip start (WW-87) take the account row `FOR SHARE` and refuse an inactive account (developer contracts).

## Role change (shared with WW-22)

- One membership policy and one role-change operation in `organization` used by WW-22 (CLIENT_MANAGER → EMPLOYEE) and WW-86 (ADMIN → FM/CM, FLEET_MANAGER → CM/TECHNICIAN). Two endpoints share that operation: `PUT /api/v1/memberships/{subject}` (WW-22) and `PUT /api/v1/admin/accounts/{subject}/roles` (WW-86, roles only, no `departmentId`); coordinator decision following the WW-22 review. See [contracts/admin-accounts.md](contracts/admin-accounts.md).
- The request sets the actor-manageable roles; roles outside the actor's authority are untouched; ADMIN never accepted; self refused; tenant unchanged.
- In one transaction (account → memberships → organization → bookings): last Client Manager check; if EMPLOYEE (the booking role) is removed: active trip → 409, else cancel the person's bookings without trip (WW86-D04, Pending PO approval).
- No Authentik group sync (WW86-D01 makes groups informational for business roles).

## Duplicate invitation (AC5)

Keep `IDENTITY_EXISTS` and `INVITATION_PENDING`; tests pin that nothing is created in Authentik and no e-mail is sent on refusal.

## Platform health (AC6)

Admin page with `/actuator/health` status and the WW-117 panel component (platform view). No new metric, query or endpoint here.

## Frontend

Extend `AdminArea` (`app/frontend/src/pages/Areas.tsx:232-253`):
- Account list: search by name/e-mail, filter by status; status as text (not colour only); one API call per page, no per-row Authentik calls.
- Deactivate: confirmation dialog explaining that bookings without a trip are cancelled free of charge; result shows the number cancelled and, if any, "synchronization pending"; messages for `ACTIVE_TRIP`, `LAST_CLIENT_MANAGER`.
- Role change: the admin's rows of the shared form.
- Health page with the WW-117 panel.
- axe (WCAG 2.2 AA) on each view, keyboard-only flow for the dialog.

## Risks

| Risk | Impact | Mitigation |
| --- | --- | --- |
| Booking/trip modules not built; contracts not agreed | AC2 booking part untestable end to end | Agree the port early with the WW-30 developer; build with a fake port; real IT when WW-30/31/87 merge |
| ADR amendment not approved | AC3 additions not implementable | Keep role-gate change in its own task; nothing else depends on it except SC-005 |
| Authentik disable fails after commit | Person authenticates at Authentik but has no authority | Persistent reconciliation; visible pending status |
| Stale admin claim restores a revoked ADMIN | Privilege survives revocation | Q12 decision; account-status check first |
| Race trip start / booking creation vs deactivation | Active trip or booking on a deactivated account | Account `FOR SHARE` contract; concurrency IT with independent transactions |
| Scope set inside a running transaction | Cancellation sees no rows (RLS) | Scope opened before the transaction; IT asserts the count |
| Memberships become sole business authority | A buggy writer grants roles | Only the shared service and invitation binding write memberships; test guard; security review |
| Service account gains `change_user` | Larger blast radius if the token leaks | Least privilege, verified on the target Authentik version (Q13) |
| PR #96 changes the Authentik API | Call written for the wrong version | Implement after #96 lands; test on that version |

## Complexity tracking

One table, one controller, one port, one scheduled job, one Authentik call, one gate change. Nothing else.
