> Status: Draft for review, not approved. Prepared 2026-12-07.

# Implementation Plan: WW-86 — Account administration

**Branch:** `WW-86-account-admin` | **Spec:** [spec.md](spec.md) | **Research:** [research.md](research.md) | **Status:** Draft for review, not approved

All engineering choices below are **proposed, pending review**. Product points still open are listed in [review-questions.md](review-questions.md) and are not resolved here.

## Summary

Add the missing admin operations on top of the existing provisioning code: a read model of accounts and invitations with status, a deactivation command that (in one local transaction) checks for active trips, cancels future bookings through an agreed `booking.api` operation and removes all authority, then disables the Authentik user after commit; a role-change command; the 403 matrix for these routes; and an admin health page that embeds the WW-117 panel if AC6 is confirmed. No new module; no new infrastructure.

## Technical context (from the code)

- Java 21, Spring Boot 4, JdbcClient in `organization` (not JPA), Flyway migrations V1–V8 on `main`; V9 is taken by PR #84. React + TypeScript frontend; Playwright + axe E2E; Cucumber acceptance under `app/backend/src/test/resources/features/`.
- Identity: Authentik via BFF (ADR 0014). Roles resolved per request: claims ∩ local memberships (`iam/ProvisionedJwtConverter.java:102-109`, `iam/ProvisionedSessionFilter.java:35-45`).
- Tenant isolation: `TenantContextFilter` (admin gets no tenant scope), RLS on `vehicle` only so far (`V7`). `membership` and `invitation` have no RLS (they are not tenant-owned rows read by tenant users).
- `organization` is a flat package (no domain/application/adapter split yet), unlike `fleet`. ArchUnit rule `otherModulesUseOnlyOrganizationApi` (`ArchitectureTest.java:56-60`).
- Booking, trip and billing modules do **not** exist. Their contracts are consumed "to agree".
- Authentik 2026.8.x on `main`; PR #96 moves to 2026.11.0.

## Constitution check

| Principle | Result | Note |
| --- | --- | --- |
| 1. QA process (Gherkin, unit for domain, IT for adapters) | PASS (design) | Test strategy maps every AC; Gherkin proposed in traceability. |
| 2. Domain isolation | PASS with a risk | Deactivation crosses `organization` and `booking`. Proposed placement avoids a module cycle (see below). Domain rules (deactivation guard, role-change validity) stay free of Spring/JPA. |
| 3. Feature scope | **OPEN** | AC6 is unconfirmed (Q9); AC3 is not feasible as worded without a security-rule change (Q3); several product points open (Q1, Q2, Q4, Q5). Recorded, not resolved. |
| 4. Testing integrity | PASS (design) | Existing tests keep their assertions; A25 is extended, not changed. |
| 5. Secrets and privacy | PASS (design) | Authentik service token stays in the environment; list exposes only what Q1 approves; synthetic data only. |

Gate result: **fails on principle 3 until Q3 and Q9 are decided.** Planning continued as instructed; implementation tasks are blocked until the spec is approved.

## Module placement (proposed, pending review)

```text
app/backend/src/main/java/pt/ua/workwheels/
├── organization/
│   ├── api/
│   │   ├── MembershipService.java        # unchanged contract; findBySubject must return nothing for a deactivated account
│   │   └── AccountStatus.java            # NEW (if Q-decisions need it for other modules): ACTIVE / DEACTIVATED
│   ├── account/                          # NEW package inside organization
│   │   ├── domain/                       # pure Java: DeactivationPolicy, RoleChange (validity rules), AccountView
│   │   ├── application/                  # AccountAdministration service (list, deactivate, changeRole)
│   │   └── adapter/                      # JdbcAccountRepository
│   ├── AuthentikClient.java              # + disableUser(subject), setGroups(subject, roles)
│   └── web/AccountAdminController.java   # NEW: /api/v1/admin/accounts (see contracts/)
├── iam/SecurityConfiguration.java        # + routes for /api/v1/admin/** -> hasRole("ADMIN")
└── booking/api/…                         # CONSUMED, owned by WW-30/WW-31: cancelFutureBookingsOf(subject) and hasActiveTrip(subject)
```

**Cycle risk.** WW-30's design has `booking` call `organization.api` (quota). If `organization.account` calls `booking.api`, the two modules depend on each other. Two options:
- **(P1, proposed)** Dependency inversion: `organization.api` declares a port `PersonBookingsPort { boolean hasActiveTrip(String subject); int cancelFutureBookings(String subject); }`; `booking` implements it. `organization` never imports `booking`. ArchUnit stays green.
- (P2) Put the deactivation orchestration in `iam`, which may import both `organization.api` and `booking.api`.
The final shape of the operation is defined by WW-30/WW-31; the port only adapts it.

## Data and migrations

- **Next free Flyway version at merge time (V9 is taken by PR #84).** Never hard-code a number.
- Add account status to identities (see [data-model.md](data-model.md)): a small `account` table keyed by `subject` with `status`, `deactivated_at`, `deactivated_by`, `idp_disabled_at`. Memberships are **kept** (BR19 attribution, audit) and filtered out by status in `findBySubject`, so every existing caller of `MembershipService` gets "no authority" without change.
- No RLS on `account`: it is read only by the admin routes and the membership gate, like `membership`. Two-tenant tests still run on the consumed booking operation (RLS on booking tables, owned by WW-30).

## Deactivation flow (proposed)

1. `POST /api/v1/admin/accounts/{subject}/deactivation` (ADMIN only; CSRF on the cookie path).
2. One transaction:
   1. `SELECT … FOR UPDATE` on the `account` row (create it if absent). Already `DEACTIVATED` → return the current result (idempotent, no second cancellation).
   2. Policy checks from Q2 (who may be deactivated). [blocked by Q2]
   3. `hasActiveTrip(subject)` via the agreed port → if true, refuse with `ACTIVE_TRIP` (409), nothing changes.
   4. `cancelFutureBookings(subject)` via the agreed port, run in `TenantContext.system` limited to that subject; no charge, quota released once. [blocked by Q4 for bookings inside their start window, and by Q7]
   5. Mark `DEACTIVATED`; revoke any `PENDING` invitation to the same e-mail (if Q2 says so).
3. After commit: `AuthentikClient.disableUser(subject)`; on success set `idp_disabled_at`; on failure log and leave it null. The list shows "identity provider pending" and a retry endpoint (or the same POST, idempotent) completes it.
4. Concurrency contract (to agree with WW-30/WW-87): booking creation and trip start take `FOR SHARE` on the same `account` row (or call an `organization.api` method that does) and refuse a deactivated account. This makes SC-004 hold.

Why this order: see research R3. Local first keeps bookings and quota consistent with the account state; the Authentik step is idempotent and, while pending, harmless because the account has no authority in Work Wheels.

## Role change (proposed, depends on Q3 and Q8)

- `PUT /api/v1/admin/accounts/{subject}/roles` replaces or edits memberships in one transaction, with validity rules (organization role needs organization and department; operator role uses the operator organization; never ADMIN unless Q3 allows).
- After commit, update Authentik groups to match (keeps the Authentik view consistent and needed under option 2 of Q3).
- **Feasibility:** removal applies from the next request today. Addition applies from the next request **only** under Q3 option 1 (local membership authoritative for non-ADMIN roles), which changes `ProvisionedJwtConverter` and `authentication.md` and needs team approval and a security review. Under option 2, sessions of that subject are invalidated (needs a session registry; sessions are in memory). Implementation waits for the decision.

## Duplicate invitation (AC5)

Keep the existing checks (`IDENTITY_EXISTS`, `INVITATION_PENDING`). If Q5 approves reactivation semantics, add `ACCOUNT_DEACTIVATED` as a distinct code for a deactivated identity. Tests pin that no Authentik invitation and no e-mail are created on refusal.

## Platform health (AC6, pending confirmation)

If confirmed: an admin page that shows `/actuator/health` status (already allowed to ADMIN) and embeds the WW-117 panel per WW-117's plan. No new metric, no new endpoint here. If not confirmed: drop US6 and its tasks.

## Frontend

Extend `AdminArea` (`app/frontend/src/pages/Areas.tsx:232-253`): account list with status badges (text, not colour only), deactivate with a confirmation dialog that shows the refusal reason on `ACTIVE_TRIP`, role change form, health page (if AC6). Messages for every refusal code. axe (WCAG 2.2 AA) on each new view.

## Risks

| Risk | Impact | Mitigation (proposed) |
| --- | --- | --- |
| Booking/trip modules not built; contract not agreed | AC2 (bookings part) cannot be implemented or tested end to end | Agree the port early with Afonso; build deactivation with a fake port; the IT runs against the real one when WW-30/WW-87 merge. |
| IdP disable fails after local commit | Person can authenticate at Authentik but has no authority | Visible pending state, idempotent retry; alert in logs. |
| Race trip start vs deactivation | Active trip on a deactivated account | Shared row lock contract (step 4); concurrency IT. |
| Admin request has no tenant scope; RLS hides bookings | Cancellation silently cancels nothing | System scope inside the booking operation; IT asserts the count. |
| Q3 option 1 widens what a local DB row can grant | Security regression if memberships are writable by mistake | Only admin and invitation binding write memberships; ArchUnit/test guard; security review. |
| Service account gains `change_user` | Larger blast radius if the token leaks | Least privilege; check 2026.11 RBAC for a narrower permission; keep token out of logs (already). |
| PR #96 changes Authentik API behaviour | New calls written for the wrong version | Implement after #96 lands; test on 2026.11. |
| Module cycle organization ↔ booking | ArchUnit failure / tangled design | Port in `organization.api` (P1). |

## Complexity tracking

No new module, service or infrastructure. One table, one controller, a port, two Authentik calls. A session registry is needed only if Q3 picks option 2.
