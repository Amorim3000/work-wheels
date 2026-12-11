> Status: Draft — review consolidated 2026-12-07, team answers incorporated 2026-12-11; not approved. Pending: human approval of this spec and its plan (QA Manual §2.3), XD-15 (WW86-D03, last Client Manager D-WW22-02), XD-10, XD-17 developer contracts (WW-30/31/87/88), XD-18 (WW-117 ADR 0008 approval), ADR 0014 amendment for WW86-D01 (team), AC6 confirmation at refinement (PO), D-10 (PR #80 not merged), developer contracts with WW-22 (ownership, role-change endpoint) and WW-117 (`platformHealth`).

# Feature Specification: WW-86 — Account administration

**Feature branch:** `WW-86-account-admin`
**Created:** 2026-12-07 | **Review consolidated:** 2026-12-07 | **Status:** Draft, not approved
**Input:** [WW-86](https://work-wheels-tqs.atlassian.net/browse/WW-86) (Jira, In Progress, read 2026-12-07), umbrella Test [WW-93](https://work-wheels-tqs.atlassian.net/browse/WW-93), [Product Specification](https://docs.google.com/document/d/18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk/edit) (FR-M2, FR-M3, UC11, N5, US17), ADR 0004, ADR 0014, ADR 0016 (with its 2026-11-27 amendments), ADR 0018 (superseded, membership details retained), ADR 0019 and ADR 0020 (accepted on the PR #80 branch, not on `main`), PO decisions D-10, D-15, D-16, P-4 (WW-107, PR #80 not merged yet), cross-cutting register XD-10, XD-14, XD-15, XD-16, XD-17, XD-18, XD-20.

## Scope in one paragraph

Invitations and provisioning already exist on `main` (WW-25). This story adds what is missing for the platform admin: a list of accounts and invitations with their status, deactivating an account (cancelling the person's bookings that have not become a trip, refused while a trip is active), changing roles so that the change applies from the next request, the platform-only 403 matrix, and an admin page that shows platform health with the WW-117 technical-metrics panel. Role changes use one membership policy shared with WW-22, so the same rules apply whether an admin, a fleet manager or a client manager changes a role. Everything about bookings and trips is consumed from stories that do not exist in code yet (WW-30, WW-31, WW-87, WW-88).

### What exists today (verified in code at `origin/main` cf86b0f)

| Capability | Where | State |
| --- | --- | --- |
| Admin invites Fleet Manager / Client Manager (with organization) | `organization/web/ProvisioningController.java:55-68`, `organization/InvitationService.java:194-229` (`authorize`) | Exists |
| Invitation row with status `PENDING` / `ACCEPTED` / `REVOKED`, 72 h validity | `V3__identity.sql` (table `invitation`), `InvitationService.java:30` (`VALIDITY`), `:125-140` (expired invitations revoked on re-invite) | Exists; **no read endpoint**, so "shows as pending" is not visible anywhere |
| Refusal when the e-mail already has an Authentik user (`IDENTITY_EXISTS`) or a pending invitation (`INVITATION_PENDING`) | `InvitationService.java:66` (`IDENTITY_EXISTS`), `:88` (`INVITATION_PENDING`); messages in `app/frontend/src/pages/Areas.tsx:80-87` | Exists, broader than AC5 (see WW86-E06) |
| Roles re-resolved on every request on both paths | `iam/ProvisionedSessionFilter.java` (session: re-runs the converter on the **ID token stored at sign-in**), `iam/ProvisionedJwtConverter.java:44-51` (bearer) | Exists. Authorities = Authentik claims **∩** local memberships, so a **removed** role applies from the next request; an **added** role does not (the stored token does not claim it) |
| Automatic provisioning inside the role gate | `ProvisionedJwtConverter.java:53-67`: no membership → bind invitation from the `ww_invite` claim; Authentik admin-group claim without an ADMIN membership → `provisionAdmin` inserts one | Exists. Runs on every request, with no account-status check; a stale admin claim re-creates a deleted ADMIN membership (see Q12) |
| `/api/v1/me` refuses an identity without memberships | `api/MeController.java:27-28` | Exists. It does not know about account status; with the membership filter of WW86-E01 it refuses a deactivated account too (not a demonstrated vulnerability today: deactivation does not exist yet) |
| A deactivated Authentik user cannot sign in | `app/e2e/tests/login.spec.ts:35-39` (seeded `ex.employee`, `is_active: false`) | Exists on Authentik 2026.8 for a user seeded inactive; **no operation** deactivates one |
| Backend can disable an Authentik user | `organization/AuthentikClient.java` (invitations and user look-ups only); service-account role `app/authentik/blueprints/work-wheels.yaml:38-50` has no `change_user` | **Missing** |
| Role change, account status, account list | — | **Missing** |
| Admin health view | `/actuator/**` allowed to ADMIN and FLEET_MANAGER (`iam/SecurityConfiguration.java:106-107`); `/actuator/health` public (`:86`). The browser cannot reach either: nginx proxies only `/api/v1/` (`app/frontend/nginx.conf:16,29`) and the deployment moves actuator to the private management port 8081 (`app/compose.deploy.yml:27-28`); no UI | Partial; the health status for the UI comes from WW-117's `platformHealth` field (WW86-D06); metrics panel is WW-117 |

## Decisions

Each decision has exactly one provenance label (register definitions). "Reviewer decision" means taken by the story author during the review, not PO-approved.

| ID | Decision | Provenance | Source |
| --- | --- | --- | --- |
| D-10 | On deactivation, future bookings are cancelled automatically, quota is released, no charge; deactivation is blocked while the user has an active trip; a started trip is never closed by deactivation | PO decision (recorded in WW-107, PR #80 not merged yet) | WW-107, `product-decisions-i4.md` D-10; Jira AC2 |
| WW86-D01 | Local memberships are the authority for business roles, checked on every request on the session and bearer paths; Authentik keeps identity, credentials, authentication and tokens. ADMIN stays a separate privileged assignment (Authentik admin group plus local ADMIN membership), never through invitations or role-change endpoints | Reviewer decision; needs an ADR 0014 amendment approved by the team (proposal in [research.md](research.md) R2) | Report §2 WW86-D01; XD-15; Jira AC3 |
| WW86-D02 | Administration matrix: ADMIN → FLEET_MANAGER, CLIENT_MANAGER; FLEET_MANAGER → CLIENT_MANAGER, TECHNICIAN; CLIENT_MANAGER → EMPLOYEE in own organization only; EMPLOYEE, TECHNICIAN → none. Only ADMIN deactivates accounts, and only non-ADMIN accounts. Nobody assigns ADMIN through the product; no self-assignment; a role change never changes the account's tenant; roles outside the actor's authority stay untouched. One membership policy and service shared with WW-22 | Reviewer decision (= WW-22 D-WW22-01) | Report §2 WW86-D02; XD-15; ADR 0014; ADR 0018 §5 |
| WW86-D03 | Deactivation also cancels, free of charge, bookings whose start window is already open but that have no trip yet | Pending PO approval (extends D-10) | Report §2 WW86-D03; XD-15 |
| WW86-D04 | *(2026-12-07, coordinator: moved to WW-22.)* Booking effects of a role removal belong to WW-22 only: `EMPLOYEE` is the only role whose removal touches bookings, and only a client manager can remove it (WW-22 DEC-10, XD-15c). ADMIN and FLEET_MANAGER never remove `EMPLOYEE` through WW-86, so no WW-86 role change cancels bookings | n/a here (WW-22 owns; Pending PO approval there) | XD-15; WW-22 DEC-10 |
| WW86-D05 | WW-86 integrates the WW-117 health and technical-metrics panel in the admin area; WW-117 owns collection, formulas and the reusable panel | Reviewer decision (AC6 itself still "to be confirmed at refinement" by the PO) | Report §2 WW86-D05; XD-18; WW-117 RQ7/RQ10 |
| WW86-D06 | The admin health page shows the health status from the `platformHealth` field (`UP` / `DOWN` / `UNKNOWN`) that WW-117 adds to its technical-metrics response for FLEET_MANAGER and ADMIN, computed server-side from the backend's own health indicator. The browser never calls `/actuator/health` (not reachable, see "What exists today") | Developer contract with WW-117 (same author; coordinator decision 2026-12-07) | XD-18; `app/frontend/nginx.conf:16,29`; `app/compose.deploy.yml:27-28` |
| WW86-D07 | Ownership of the shared role-change work: see Dependencies (WW-22 builds the policy, the shared service and the last-Client-Manager guard; WW-86 builds the `account` table, the role gate and deactivation; FLEET_MANAGER uses WW-86's `PUT /api/v1/admin/accounts/{subject}/roles`) | Developer contract with WW-22 (coordinator decision 2026-12-07) | XD-15, XD-17 |
| WW86-D08 | One account belongs to one organization (ADR 0016, reconfirmed by the PO); one account may hold several roles inside it, for example `FLEET_MANAGER` and `ADMIN`. A role change never moves an account to another organization (FR-022). | Official requirement, reconfirmed by the PO | [PR #108](https://github.com/Amorim3000/work-wheels/pull/108#issuecomment-7556479346), 2026-12-09 |
| WW86-D09 | After a deactivation or role change, an open session learns its new rights on the next request (WW86-D01); the frontend re-reads `/me` through the shared `refreshProfile()` (Account page, window focus) built by the #108 developer when this story's changes exist. WW-86 supplies the multi-role seed identity (`FLEET_MANAGER` + `ADMIN`) for the #108 desktop and 360 px navigation test. | Developer contract with the #108 developer | [PR #108](https://github.com/Amorim3000/work-wheels/pull/108#discussion_r4874725361), [PR #108](https://github.com/Amorim3000/work-wheels/pull/108#discussion_r4874725692) |
| WW86-D10 | The admin pages (accounts, health) are `SectionedArea` sections (WW-25, PR #79) and follow the PR #108 keyboard and responsive conventions: focus moves to the heading after navigation, Tab-out closes menus, axe with menus open, widths 320 to 520 px with a long name and e-mail. | Developer contract with the WW-25 and #108 developers | [PR #108](https://github.com/Amorim3000/work-wheels/pull/108#discussion_r4874727167), [PR #108](https://github.com/Amorim3000/work-wheels/pull/108#discussion_r4874726773) |
| D-WW22-02 | An operational organization never loses its last active CLIENT_MANAGER, by role change (WW-22/WW-86) or by deactivation (WW-86): `409 LAST_CLIENT_MANAGER`, serialized per organization. "Operational organization" = one that currently has at least one active CLIENT_MANAGER (new organizations with none stay valid, XD-06); PO to confirm this reading | Pending PO approval (new rule, decided by the story author in WW-22; not re-asked) | XD-15 |
| ADR 0016 am. | An account belongs to at most one client organization | Official requirement (ADR 0016 amendment 2026-11-27, PO decision) | ADR 0016 |
| WW86-E01 | A local `account` per Authentik `sub`, created at provisioning, backfilled for existing identities; active/deactivated is a property of the account, not of each membership; memberships kept on deactivation | Engineering recommendation | Report §3; [data-model.md](data-model.md) |
| WW86-E02 | Deactivation is one local transaction; the Authentik disable runs after commit; on failure a persistent, automatic, idempotent reconciliation retries it; the account is never reactivated to compensate | Engineering recommendation | Report §4; [plan.md](plan.md) |
| WW86-E03 | Lock order: account → membership → organization → booking (global order of XD-17) | Engineering recommendation; Developer contract with WW-30/31/87/88 owner | XD-17 |
| WW86-E04 | Tenant scope for the cancellation is set **before** the transaction opens, narrowed to the deactivated person's organization; ADMIN never gets a business scope | Engineering recommendation | XD-16; ADR 0016 |
| WW86-E05 | Admin list statuses: Active, Pending, Expired, Deactivated, Deactivated — synchronization pending; a pending invitation is never shown as an account | Reviewer decision | Report §7 |
| WW86-E06 | Duplicate invitations keep the existing refusals (`IDENTITY_EXISTS`, `INVITATION_PENDING`), which cover AC5 and more | Engineering recommendation (AC5 wording difference recorded, Q5) | Jira AC5; code |
| WW86-E07 | HTTP codes: 401 / 403 / 404 (unknown or outside tenant, whether the id is in the path or the body) / 409 business refusal / 422 `VALIDATION_FAILED` only | Official requirement (ADR 0016) + Engineering recommendation | XD-14 |
| WW86-E08 | No notifications, no reactivation, no invitation revocation action in this story | Reviewer decision | Report §7 |

Earlier clarifications still valid:

- **D-15** (PO decision, "previously answered" in WW-107): a booked trip can start from the booking start until start + 15 min. Its window is what WW86-D03 refers to.
- **D-16 / ADR 0020 / P-4** (PO decisions, PR #80 not merged yet): a trip becomes active only after the deposit hold is accepted; a booking that ends without a trip reconciles its pending hold (void or close), automatically and idempotently.
- **ADR 0014** (Official requirement): roles are separate; admin rights are never implied by another role and grant no other authority.

## User scenarios and testing

### US1 — See invitation and account status (Priority: P1) — Jira AC1

Inês (platform admin) invites a user and needs to see that the account is waiting for the invitee, so she knows whether to chase it.

**Independent test:** invite a Client Manager as admin, then read the admin account list; the entry shows "Pending".

1. **Given** an admin, **When** they invite a user with a role and an organization, **Then** an invitation is sent and the account shows as pending. *(Jira AC1)*
2. **Given** an invitation whose 72 h validity has passed without acceptance, **When** the admin opens the list, **Then** it shows "Expired", not "Pending". *(WW86-E05)*
3. **Given** a deactivated account whose Authentik disable has not succeeded yet, **When** the admin opens the list, **Then** it shows "Deactivated — synchronization pending". *(WW86-E02, WW86-E05)*

### US2 — Deactivate an account (Priority: P1) — Jira AC2

An employee leaves the hospital. The admin deactivates the account so the person can no longer sign in or act, and their bookings stop holding vehicles and quota.

**Independent test:** with synthetic bookings for the account (fixture through the booking contract), deactivate it; sign-in is refused, existing sessions and tokens get nothing, the bookings are cancelled without charge; with an active trip, the deactivation is refused and nothing changes.

1. **Given** an active account, **When** the admin deactivates it, **Then** the account can no longer sign in. *(Jira AC2, first sentence)*
2. **Given** an account with future bookings and no active trip, **When** the admin deactivates it, **Then** its future bookings are cancelled automatically without charge and their quota is released. *(Jira AC2, second sentence; D-10)*
3. **Given** an account with an active trip, **When** the admin tries to deactivate it, **Then** the deactivation is refused, and it succeeds only after the trip has ended. *(Jira AC2, third sentence; D-10)*
4. **Given** a booking at 14:00 with no trip and the no-show limit at 14:15, **When** the admin deactivates the account at 14:07, **Then** the booking is cancelled immediately, free of charge, and its vehicle and quota are released; the system does not wait for the no-show. *(WW86-D03, Pending PO approval)*
5. **Given** a browser session or a bearer token issued before the deactivation, **When** it makes its next request, **Then** it gets no authority (401/403 as for an unprovisioned identity). *(WW86-D01, FR-011)*

### US3 — Change a role (Priority: P2) — Jira AC3

The admin changes what a person may do; the change must take effect without waiting for the person to sign in again.

**Independent test:** with a signed-in session and a bearer token for the same user, add and remove a role; the next request on each path is authorized with the new role set.

1. **Given** a signed-in user, **When** the admin changes their role, **Then** the change applies from the user's next request. *(Jira AC3; WW86-D01)*
2. *(Removed 2026-12-07: booking effects of removing `EMPLOYEE` are WW-22's, DEC-10; ADMIN and FLEET_MANAGER cannot remove `EMPLOYEE`.)*
3. **Given** a change by an admin or fleet manager (e.g. adding CLIENT_MANAGER to an employee), **Then** no booking is cancelled, because these actors never manage `EMPLOYEE`. *(WW86-D02)*

### US4 — Platform administration is admin-only (Priority: P1) — Jira AC4

**Independent test:** call every platform-administration operation of this story as each non-admin role and as an admin; call the shared role-change operation with every actor/target combination of the matrix; the admin gets no fleet or business permission.

1. **Given** a caller without the admin role, **When** they call any account operation, **Then** the response is 403. *(Jira AC4, first sentence; scope per FR-032)*
2. **Given** an admin with no other role, **When** they call a fleet or business endpoint, **Then** the response is 403 (admin rights grant no fleet or business permission). *(Jira AC4, second sentence; ADR 0014)*

### US5 — Duplicate invitation refused (Priority: P2) — Jira AC5

1. **Given** an e-mail that already has an active account in the organization, **When** the admin invites it, **Then** the invitation is refused with a reason. *(Jira AC5)*

### US6 — Platform health for the admin (Priority: P3) — Jira AC6

Jira: "29 Nov: added a platform-health criterion to cover FR-M3 (to be confirmed at refinement)." WW86-D05 keeps it; the refinement confirmation is still the PO's.

1. **Given** an admin, **When** they open platform health, **Then** they see the health status (the `platformHealth` value of the WW-117 response; `DOWN` and `UNKNOWN` are never shown as healthy) and the technical metrics panel from WW-117. *(Jira AC6; WW86-D05, WW86-D06)*

### Edge cases

- **Concurrent trip start and deactivation** (WW-87): the outcome is either "trip started, deactivation refused" or "deactivated, trip never started"; never both. Serialized by the account lock (WW86-E03).
- **Concurrent booking creation and deactivation** (WW-30): no booking is created on an account after its deactivation commits.
- **Concurrent role change and deactivation, or two admins deactivating the same person:** serialized on the account row; bookings cancelled once.
- **Trip start with deposit `PENDING`** (ADR 0020): not an active trip; the booking is cancelled and the pending hold is reconciled by P-4 (WW-87/billing). WW-87 must re-check account and booking state before activating a trip after a retried hold.
- **Authentik unavailable or slow** during deactivation: local deactivation commits; status "Deactivated — synchronization pending"; reconciliation retries automatically, also after a backend restart.
- **Deactivate twice** (retry, double click): 200 with the current state; no booking cancelled twice; may trigger an immediate sync attempt.
- **Stale claims or an old invitation after deactivation:** a deactivated account gets no authority, and no invitation binding or ADMIN provisioning runs for it, whatever the token claims.
- **Target is an ADMIN account or the caller themself:** refused (403); ADMIN accounts are administered in Authentik by the platform operator.
- **Last active Client Manager** of an operational organization: role removal or deactivation refused with `409 LAST_CLIENT_MANAGER` (D-WW22-02, Pending PO approval).
- **Re-inviting a deactivated person:** refused by the existing `IDENTITY_EXISTS` rule; reactivation is out of scope (WW86-E08; e-mail reuse is Q15).
- **Expired invitation:** shown as "Expired" (WW86-E05); the row stays `PENDING` in the table until re-invited (existing behaviour, `InvitationService.java:236-254`).

## Requirements

### Functional requirements

Each requirement cites its source and the decision it depends on.

**Status visibility (AC1)**

- **FR-001:** The admin MUST be able to list accounts and invitations platform-wide, each with its status, so that a sent, unaccepted invitation shows as pending. *Source: Jira AC1; FR-M3; UC11.*
- **FR-002:** Statuses shown: Active, Pending, Expired, Deactivated, Deactivated — synchronization pending. A pending invitation is never shown as a provisioned account. *Source: WW86-E05.*
- **FR-003:** Each entry shows only identity (name, e-mail), organization, roles and status; no booking, trip or other business data. The list MUST NOT call Authentik once per entry. *Source: report §7; BR17 (minimisation). Origin of name and e-mail: Q16.*

**Deactivation (AC2, D-10)**

- **FR-010:** Only ADMIN MAY deactivate an account, and only a non-ADMIN account other than their own. After deactivation the account MUST NOT be able to sign in. *Source: Jira AC2; FR-M3; N5; WW86-D02.*
- **FR-011:** From the next request after the deactivation commits, every existing session or bearer token of the account MUST receive no authority. The account status MUST be checked before any invitation binding or ADMIN provisioning, so that no stale claim, old invitation or automatic provisioning reactivates it. *Source: Jira AC2; WW86-D01; report §3.*
- **FR-012:** Deactivation MUST also disable the user in Authentik, after the local commit; a failure MUST leave the account locally deactivated and be retried automatically and idempotently until it succeeds; the account is never reactivated to compensate. *Source: Jira WW-86 implementation details; WW86-E02.*
- **FR-013:** On deactivation, every future booking of the account MUST be cancelled automatically, free of charge, through the WW-31 cancellation operation, so the bookings stop counting against the department quota. A repeated request cancels nothing more. *Source: Jira AC2; D-10; BR2; WW-31 AC "cancelling twice never releases the quota twice".* Quota is simultaneous use (XD-07); no persistent counter is assumed.
- **FR-014:** Deactivation MUST be refused while the account has an active trip (`409 ACTIVE_TRIP`), with no partial effect, and MUST succeed once all active trips have ended (WW-88 definition). *Source: Jira AC2; D-10; BR9.*
- **FR-015:** Deactivation MUST never close or end a trip that has started. *Source: D-10.*
- **FR-016:** Deactivation MUST NOT delete the account, its memberships or any business record; cancelled and past bookings keep the department they were accepted under (BR19). *Source: BR19; D-10; report §3.*
- **FR-017:** Bookings whose start window is open (D-15) and that have no trip MUST be cancelled like future bookings. *Source: WW86-D03 — Pending PO approval.*
- **FR-018:** Deactivating the last active CLIENT_MANAGER of an operational organization MUST be refused (`409 LAST_CLIENT_MANAGER`). *Source: D-WW22-02 — Pending PO approval.*

**Role change (AC3)**

- **FR-020:** A role change MUST apply from the user's next request, on both the browser session and the bearer path, without new sign-in or token expiry. *Source: Jira AC3; FR-M2; WW86-D01.*
- **FR-021:** Who may assign or remove which role follows the WW86-D02 matrix, applied by one membership policy shared with WW-22. No role change grants or removes ADMIN; no actor changes their own roles; roles outside the actor's authority stay untouched. *Source: WW86-D02; ADR 0014.*
- **FR-022:** A role change MUST NOT change the account's tenant: client roles are assigned only inside the account's existing client organization; operator roles belong to the operator organization. *Source: WW86-D02; ADR 0016 amendment.*
- **FR-023:** *(2026-12-07: not applicable to WW-86. The booking effects of removing `EMPLOYEE` are owned by WW-22, DEC-10, Pending PO approval (XD-15c); ADMIN and FLEET_MANAGER never remove `EMPLOYEE`.)* Original text, kept as history: A role change that removes the capacity to use existing future bookings MUST cancel them free of charge in the same transaction; if the removed role is needed for an active trip, the change MUST be refused with no effect. *Source: WW86-D04 — Pending PO approval.*
- **FR-024:** Removing CLIENT_MANAGER from the last active Client Manager of an operational organization MUST be refused (`409 LAST_CLIENT_MANAGER`). *Source: D-WW22-02 — Pending PO approval.*
- **FR-025:** Role changes on a deactivated account MUST be refused (`409 ACCOUNT_DEACTIVATED`). *Source: Engineering recommendation.*
- **FR-026:** Removing a person's only role through role management MUST be refused (`409 LAST_ROLE`, provisional); a person leaves the organization through WW-86 deactivation. *Source: XD-15 — Pending PO approval (WW-22 Q14).* Consequence for WW86-D04: its cancellation applies when the booking role is removed and another role remains.

**Authorization (AC4)**

- **FR-030:** The platform-administration operations (account list, deactivation, platform health page) MUST return 403 to any caller without ADMIN, and 401 without credentials. The role-change endpoint `PUT /api/v1/admin/accounts/{subject}/roles` has its own route rule allowing ADMIN and FLEET_MANAGER; the shared MembershipPolicy then lets FLEET_MANAGER change only its rows (CLIENT_MANAGER, TECHNICIAN) and answers 403 for anything else; every other role gets 403 at the route. *Source: Jira AC4; ADR 0014; WW86-D02; coordinator decision 2026-12-07.*
- **FR-031:** ADMIN alone MUST NOT grant any fleet or business permission, nor a tenant scope. *Source: Jira AC4; ADR 0014; XD-16.*
- **FR-032:** *(Reviewer decision, listed for PO confirmation (WW-153).)* "Every account operation" in AC4 means the platform-administration operations above. The existing manager flows (Fleet Manager and Client Manager invitations, WW-22 employee management) keep their permissions per WW86-D02. *Source: WW86-D02; ADR 0014. AC4 wording clarification: Q10.*

**Duplicate invitation (AC5)**

- **FR-040:** Inviting an e-mail that already has an account (any status, any organization) or a pending invitation MUST be refused with a stable code (`IDENTITY_EXISTS`, `INVITATION_PENDING`, 409) and a human-readable message, before anything is created in Authentik or sent by e-mail. *Source: Jira AC5; WW86-E06.*

**Platform health (AC6)**

- **FR-050:** The admin MUST be able to see the platform health status (`platformHealth`: `UP`, `DOWN` or `UNKNOWN`; `DOWN` and `UNKNOWN` never shown as healthy) and the WW-117 technical metrics panel (platform view) in the admin area. *Source: Jira AC6; FR-M3; WW86-D05, WW86-D06.*
- **FR-051:** WW-86 reuses the WW-117 endpoint, queries and component; it adds no metric, query, endpoint or infrastructure, and ADMIN gets no business data through it. The health status is read from WW-117's `platformHealth` field; the browser never calls `/actuator/health`. *Source: WW86-D05, WW86-D06; XD-18.*

### Key entities

- **Account:** a person known to Authentik by an immutable subject (`sub`); one per subject; status Active or Deactivated (with Authentik synchronization state). Holds one membership per role.
- **Invitation:** existing; e-mail, role, organization, department, inviter, status, expiry. Shown as Pending or Expired; never as an account.
- **Membership:** existing; subject, role, organization, department; unique `(subject, role)`. Kept on deactivation.
- **Booking / trip (consumed, not owned):** owned by WW-30/WW-31/WW-87/WW-88.

### Out of scope / owned by other stories

- Registration by e-mail domain, sign-in, the generic 401/403/CSRF/tenant matrix and the sign-in side of "a deactivated account can't sign in": **WW-85**. WW-86 owns the deactivation operation and proves its outcome end to end.
- Departments, employee transfers, the employee side of role management (CLIENT_MANAGER → EMPLOYEE): **WW-22**, on the shared membership policy.
- Booking creation and quota: **WW-30**; cancellation semantics: **WW-31**; trip start and deposit: **WW-87**; trip end: **WW-88**.
- Technical metrics panel, its queries and "unavailable" logic: **WW-117**.
- Reactivation, notifications, revoking an invitation: not in scope (WW86-E08).
- ADMIN grant and revocation: platform operator in Authentik (Q12).
- Upgrading Authentik: PR #96.

### Dependencies

| Direction | Contract | Owner | State |
| --- | --- | --- | --- |
| Provided | Admin account API: list, deactivate, `PUT /api/v1/admin/accounts/{subject}/roles` for ADMIN and FLEET_MANAGER (see `contracts/admin-accounts.md`) | WW-86 | Proposed |
| Provided | `account` table (lock target of WW-22 placement, role changes and the last-Client-Manager guard) | WW-86 | Developer contract with WW-22 |
| Consumed | MembershipPolicy, shared role-change service (matrix, tenant unchanged, refusal codes, `EMPLOYEE`-removal effects) and last-Client-Manager guard | WW-22 | Developer contract with WW-22 |
| Consumed | Account status, provisioning creates the account, minimal profile data | WW-85 (Afonso) | Developer contract with WW-85 |
| Consumed | Cancel a person's bookings without trip, free, idempotent, in the caller's transaction | WW-30 / WW-31 (Afonso, as WW-30 developer) | Developer contract, not agreed |
| Consumed | Booking creation checks the account is active under `FOR SHARE` on the account row | WW-30 | Developer contract, not agreed |
| Consumed | Active-trip check; trip start checks account active under the same lock; deposit `PENDING` is not active; P-4 on cancellation | WW-87 | Developer contract, not agreed |
| Consumed | Definition of "trip ended" (returned or closed) | WW-88 | Developer contract, not agreed |
| Consumed | Cancelled bookings excluded from usage, attribution per BR19 | WW-24 | Developer contract (information) |
| Consumed | Quota is simultaneous use (no counter) | WW-23 / WW-30 | Agreed in XD-07 |
| Consumed | Health and technical-metrics panel, and the `platformHealth` field of the metrics response | WW-117 | Agreed (XD-18, WW-117 RQ7/RQ10); `platformHealth`: Developer contract with WW-117 (WW86-D06); ADR 0008 approval pending in WW-117 |
| Consumed | Authentik admin API: disable a user | Authentik (version per PR #96) | Permission missing; behaviour not empirically validated |

**Ownership of the shared role-change work (coordinator decision 2026-12-07; Developer contract between WW-22 and WW-86; the same text is in both specs).** WW-22 builds `MembershipPolicy` (and owns its full matrix test), the shared role-change service, the last-Client-Manager guard and the booking effects of removing `EMPLOYEE` (the only role whose removal touches bookings; only a client manager can remove it under the matrix). WW-86 builds the `account` table, the role-gate change (local memberships as the authority for business roles; automatic ADMIN provisioning only on first provisioning, when the subject has no `account` row yet) and account deactivation, which calls the WW-22 guard. WW-22 depends on WW-86's `account` table: it is the first lock of placement, role changes and the guard (XD-17). Fleet managers and admins change roles through WW-86's `PUT /api/v1/admin/accounts/{subject}/roles`, which has its own route rule (ADMIN, FLEET_MANAGER) and calls the shared service. The refusal codes of the shared operation are written once in WW-22 `contracts/departments-api.md`. Each story tests only what it builds: WW-22 the policy matrix (every row), the service, the guard and the `EMPLOYEE`-removal effects; WW-86 its endpoint (route rule ADMIN + FLEET_MANAGER, body, codes passed through), the role gate and deactivation, including its call to the guard.

## Success criteria

- **SC-001:** After an admin invites a user, the admin list shows that user as Pending within the same page visit, without database or Authentik console access. *(AC1)*
- **SC-002:** For a deactivated account, 100 % of sign-in attempts are refused and 100 % of requests from a session or bearer token issued before the deactivation get no authority from the next request. *(AC2, FR-011)*
- **SC-003:** For a deactivated account with N future bookings (N = 0, 1, several) and M bookings in their open start window, exactly N + M bookings are cancelled with no charge, even when the deactivation is retried. *(AC2, D-10, WW86-D03)*
- **SC-004:** In concurrent runs of deactivation against trip start (and against booking creation) for the same person, no run ends with a deactivated account and an active trip or a new booking. *(AC2, D-10)*
- **SC-005:** After a role is added or removed, the very next request of that user is authorized according to the new role set on both the cookie and bearer paths. *(AC3)*
- **SC-006:** Each platform-administration operation returns 403 for each of the four non-admin roles and 401 without credentials (on the role-change endpoint FLEET_MANAGER gets 200 for its own rows and 403 for every other role); an admin-only identity gets 403 on every fleet and business endpoint; every actor/target pair of the WW86-D02 matrix gives the expected allow/deny. *(AC4)*
- **SC-007:** A duplicate invitation is refused with a stable code and a message, and no Authentik invitation or e-mail is created. *(AC5)*
- **SC-008:** The admin sees the health status from `platformHealth` and the WW-117 panel; `DOWN` and `UNKNOWN` are never shown as healthy, and an unavailable metrics source reads "unavailable", never healthy. *(AC6)*
- **SC-009:** When Authentik fails after a local deactivation, the account stays deactivated, shows "synchronization pending", and becomes synchronized after Authentik recovers, without admin action, also across a backend restart. *(FR-012)*

## Assumptions

- Authentik remains the identity provider and owns credentials (ADR 0004, 0014). Work Wheels never stores passwords.
- All test data is synthetic.
- Authentik behaviour described in this spec (disabling a user blocks sign-in, permission names, API shape) is taken from the current code, the seeded inactive user on 2026.8, and documentation. It is **not empirically validated on 2026.11** (PR #96 open).
- No assumption is made about product behaviour where the sources are silent; open points are listed in `review-questions.md`.
