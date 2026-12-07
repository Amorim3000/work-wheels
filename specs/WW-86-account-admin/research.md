> Status: Draft — review consolidated 2026-12-07; not approved. Pending: see `spec.md` status line.

# Research: WW-86 — Account administration

Findings from the code at `origin/main` cf86b0f, the ADRs and the sources listed in `spec.md`. Every claim cites a file. Decision IDs and provenance are defined in `spec.md` → Decisions. Cross-cutting items follow the register: XD-10, XD-14, XD-15, XD-16, XD-17, XD-18, XD-20.

## R1. What already exists (do not rebuild)

- **Invite:** `POST /api/v1/invitations` (`organization/web/ProvisioningController.java:55-68`). Route gate: ADMIN, FLEET_MANAGER, CLIENT_MANAGER (`iam/SecurityConfiguration.java:132-133`). Who may invite whom is in `InvitationService.authorize` (`organization/InvitationService.java:194-229`) and matches the WW86-D02 matrix; ADMIN can never be invited (`:196-198`).
- **Storage:** table `invitation` with status `PENDING` / `ACCEPTED` / `REVOKED`, partial unique index on `lower(email)` where `PENDING` (`V3__identity.sql`). Validity 72 h (`InvitationService.java:30`, `VALIDITY`). An expired `PENDING` row is retired to `REVOKED` only when the same e-mail is invited again (`:125-140`); there is no `EXPIRED` status, so "Expired" is derived (`expires_at <= now`).
- **Binding:** inside the role gate, an identity with no membership and an `ww_invite` claim consumes the matching `PENDING`, unexpired invitation once (`JdbcMembershipService.java:71-124`).
- **Membership:** one row per `(subject, role)` (`V6__multiple_roles_per_identity.sql`); `subject` is the Authentik user UUID. No status column. No local name or e-mail for an account (only the invitation e-mail).
- **Authentik client:** `createInvitation`, `deleteInvitation`, `deleteInvitationNamed`, `userExists`, `userUuid` (`organization/AuthentikClient.java:43-150`); connect timeout 5 s, read timeout 10 s (`:32-33`). No call disables a user.
- **Service-account permissions:** `authentik_flows.view_flow`, `authentik_stages_invitation.{add,view,delete}_invitation`, `authentik_core.view_user` (`app/authentik/blueprints/work-wheels.yaml:38-50`).
- **After-commit pattern:** Authentik calls follow the local outcome via `TransactionSynchronization` (`InvitationService.java:148-156` `afterCommit`, `:158` `withdrawOnRollback`). No `@Scheduled` job exists in the backend yet.
- **UI:** `AdminArea` shows a scope note and the invite form only (`app/frontend/src/pages/Areas.tsx:232-253`).
- **Tests to reuse:** `ProvisioningIT`, `ProvisioningControllerTest`, `AuthentikClientTest`, `SecurityApiTest`, `BrowserSessionTest` (incl. `aSessionWhoseMembershipWasRevokedLosesItsRolesOnTheNextRequest`, `:152`), `ProvisionedJwtConverterTest`, e2e `invitations.spec.ts`, `login.spec.ts`, `authorization.spec.ts`.

## R2. Role gate today, and the WW86-D01 change

**How roles are resolved today.**
- Bearer path: `ProvisionedJwtConverter.convert` on every request on the access token (`iam/ProvisionedJwtConverter.java:35-38`).
- Session path: `ProvisionedSessionFilter` re-runs the converter on every request using the **ID token stored in the session at sign-in** (`iam/ProvisionedSessionFilter.java`). There is no refresh token (`authentication.md:137`).
- Rule: authorities = roles **claimed** by Authentik (groups, or `ww_role` from invitation enrollment, `iam/AuthentikAuthoritiesConverter.java`) **∩** roles held as local memberships (`ProvisionedJwtConverter.java:44-51`; `authentication.md:14,21`).
- Provisioning runs inside the same method, on every request: no membership → `bindInvitation` from the `ww_invite` claim; admin-group claim without ADMIN membership → `provisionAdmin` inserts one (`:53-67`). Neither checks an account status (none exists).

**Consequences found.**
- Removing a role applies from the next request (A25, `BrowserSessionTest:152`). Adding a role does not: the stored ID token or current access token does not claim it. So AC3 cannot be met with the intersection rule.
- A local ADMIN membership deleted by hand is **re-created on the next request** by `provisionAdmin` as long as the token still claims the admin group; a session's ID token keeps that claim for the whole session. ADMIN revocation therefore needs more than removing the Authentik group (Q12).
- `MeController` (`api/MeController.java:27-28`) refuses an identity with no memberships. It is correct today; it only needs to see "no memberships" for a deactivated account, which the membership filter of WW86-E01 provides. Not a demonstrated vulnerability.

**WW86-D01 (Reviewer decision).** Business roles (FLEET_MANAGER, CLIENT_MANAGER, EMPLOYEE, TECHNICIAN) are granted from local memberships alone, on every request and both paths; Authentik claims for them are ignored. ADMIN keeps a double condition (local ADMIN membership **and** the `work-wheels-admin` group claim). Before anything else, the gate reads the account status: a deactivated account gets no authorities, and no invitation binding or ADMIN provisioning runs.

The old alternatives (sync groups and invalidate sessions; reword AC3) are superseded by WW86-D01 and kept only in `review-questions.md` Q3 as history.

**Proposed ADR text (do not edit the ADRs; for team approval).** ADR 0014 is the accepted ADR; it does not state the role rule. ADR 0018 §5 (superseded, details retained) says "a role is granted only if a local membership with that same role exists", which already matches WW86-D01; `authentication.md:14,21` documents the intersection. Proposal: a dated amendment to ADR 0014, in the style of the ADR 0016 amendments:

> **Amendment (WW-86, date of approval) — local memberships are the authority for business roles.** Proposed by the WW-86 review; in effect only after team approval.
> *Decision.* Authentik authenticates identities and issues tokens; it owns credentials. Work Wheels decides authorization from its own data on every request, on the session and bearer paths alike: a business role (FLEET_MANAGER, CLIENT_MANAGER, EMPLOYEE, TECHNICIAN) is granted when the subject's account is active and holds a local membership with that role; Authentik group and `ww_role` claims are not required for it. ADMIN stays a separate, privileged assignment: granted only when the account is active, holds a local ADMIN membership, **and** the token carries the `work-wheels-admin` group claim; it is never obtainable through an invitation or a role-change endpoint. A deactivated account gets no authorities, and no invitation binding or ADMIN provisioning runs for it, whatever its token claims. Automatic ADMIN provisioning from the group claim is limited as decided in WW-86 Q12.
> *Why.* WW-86 AC3 requires a role change to apply from the next request; with claims ∩ memberships, an added role waits for a new token (next sign-in on the session path, which has no refresh). Account deactivation (WW-86 AC2, D-10) needs one place where a blocked account loses everything.
> *Consequences.* Authentik groups for business roles become informational; no group sync is needed for role changes. `authentication.md` lines 3 (ADR 0018 is Superseded, not Proposed), 14 and 21 are updated; acceptance rows A18 and A25 unchanged; A27 "gets both when Authentik claims both" becomes "gets every role held locally", and "a claimed role without a membership is not granted" stays. Memberships become the only source of business authority, so only the shared membership service (WW-22/WW-86) and invitation binding may write them (test guard).

Coordinate with WW-85 (Afonso), which owns sign-in and the generic 401/403 matrix.

## R3. Deactivation: what makes the account inert, and in what order

Effects: (a) no authority from the next request; (b) no new sign-in; (c) bookings without trip cancelled free (D-10, WW86-D03); guarded by (d) no active trip.

- (a) local and immediate: the account row becomes `DEACTIVATED`; the role gate and `findBySubject` then return nothing (R2).
- (b) needs Authentik (`is_active = false`). The seeded inactive user on 2026.8 shows that such a user cannot sign in (`login.spec.ts:35-39`). Whether disabling also ends Authentik sessions or revokes issued tokens is **not empirically validated** (docs only); it does not matter for Work Wheels because (a) already removes all authority.
- (c) and (d) need booking and trip modules (not built). On one PostgreSQL database they run in the same transaction as (a) through operations exposed by `booking.api`.

**WW86-E02 order (Engineering recommendation):**
1. Validate actor (ADMIN) and target (exists, non-ADMIN, not self) — 403/404 before any lock.
2. Read the target's client organization (a narrow read by subject) and open the transaction with the tenant scope of that organization set **before** it begins (R4).
3. Lock the account row (`FOR UPDATE`). Already deactivated → return current state (idempotent).
4. If the account holds CLIENT_MANAGER: call the WW-22 last-Client-Manager guard, which locks the organization row `FOR UPDATE` (after the account, XD-17) and refuses with `LAST_CLIENT_MANAGER` if no other active Client Manager remains (D-WW22-02).
5. Active-trip check (WW-87): a plain read, with no lock. It is safe because deactivation already holds the account row `FOR UPDATE` and trip start takes the same row `FOR SHARE` (XD-17): no trip can start for this person until this transaction ends. If a trip is active → `409 ACTIVE_TRIP`, rollback, nothing changed.
6. Cancel the person's bookings without trip (future and open-window) through the WW-31 operation, free, idempotent; the operation locks the booking rows itself, after the organization (XD-17). Quota is freed because cancelled bookings stop counting (XD-07, no counter).
7. Mark the account `DEACTIVATED`, `idp_sync = PENDING`.
8. Commit.
9. After commit: call Authentik to disable the user; on success set `idp_sync = DONE`.

**Failure handling.**
- Any failure before commit → full rollback (no partial effect).
- Authentik error or timeout after commit → stays `PENDING`; the account remains locally blocked; never re-enabled. A timeout is treated as "unknown" and retried (disabling twice is harmless).
- Reconciliation: one `@Scheduled` job (the first in the backend; no broker, no queue) selects accounts with `idp_sync = PENDING` and retries with backoff based on `idp_attempts` / `idp_last_attempt_at`. Persistent state means a restart loses nothing. The backend runs as one instance (sessions are in memory, `authentication.md:136`); the call is idempotent anyway.
- Repeated admin request → 200 with the current state, and an immediate sync attempt if still pending.
- The admin sees "Deactivated — synchronization pending" plus the last error time; no action is required from them.

The reverse order (Authentik first) is rejected: an active-trip refusal or local failure after disabling would need re-enabling the user in Authentik.

**Concurrency (ADR 0003, XD-17).** Global order `account → membership → organization → … → booking → trip → vehicle → hub`. Deactivation: account → (organization for the last-CM check) → bookings. Booking creation (WW-30) and trip start (WW-87) take the account row `FOR SHARE` first and refuse an inactive account. That serializes them with deactivation. Role change: account → memberships → organization; it touches bookings only when a client manager removes `EMPLOYEE` (WW-22 DEC-10). This is a proposal; deadlock freedom is not proven until concurrency tests with independent transactions exist.

**Deposits (D-16, ADR 0020, P-4).** A trip is active only after the hold is accepted. A booking whose start has a `PENDING` hold is not an active trip: deactivation cancels it and P-4 reconciles the hold (void or close), automatically and idempotently; that reconciliation belongs to WW-87/billing. WW-87 must re-check the account and booking under its lock before activating a trip after a retried hold. Whether WW-87 holds the account lock during the Stripe call is WW-87's decision; holding it only delays a deactivation by the call timeout.

## R4. Tenant scope and RLS

- ADMIN has no tenant scope (`iam/TenantContextFilter.java:61-93`). Booking tables will have RLS (ADR 0016, V7 pattern), so a cancellation under the admin's request would see no rows.
- `TenantTransactionManager` applies the scope when the transaction **begins** (ADR 0016). Changing `TenantContext` inside a running transaction does not change the effective policy. So the scope is opened before the transaction: `TenantContext.call(Scope.of(orgId), …)` around the transactional method, where `orgId` is the target's client organization (at most one, ADR 0016 amendment). Operator accounts (FLEET_MANAGER, TECHNICIAN) have no bookings; their deactivation needs no booking scope.
- This is narrower than `TenantContext.system` (all organizations) and gives the admin no business data: the response carries only counts.
- If WW-22 extends RLS to `membership`/`organization` (XD-16), the step-2 read and the last-CM check run under the same organization scope; the account table itself has no tenant column and no RLS.
- Tests use real PostgreSQL with an application user without BYPASSRLS (XD-16).

**Bounded system-scope reads (XD-16; coordinator decision 2026-12-07; the same list is in WW-22 research R6 and WW-86 research R4).** `ADMIN` has no tenant scope, so once `organization`, `department`, `membership` and `invitation` have RLS these reads would see nothing. Each is a bounded, read-only `TenantContext.system(...)` read, opened after the route and role check and before any transaction; never inside a running transaction and never instead of authorization. Exactly these four:
1. WW-86 platform-wide account and invitation list (`GET /api/v1/admin/accounts`, ADMIN).
2. Target lookup for an ADMIN or FLEET_MANAGER role change (`PUT /api/v1/admin/accounts/{subject}/roles`): the target's account status, memberships and client organization. The write transaction then runs under the target's organization scope.
3. ADMIN `GET /api/v1/organizations` (`iam/SecurityConfiguration.java:136`).
4. Target lookup for account deactivation (WW-86, ADMIN): the target's account status, memberships and client organization, read before the scoped transaction (added by the coordinator, 2026-12-07).

Separately, the identity lookups that run before any role or tenant is known (authentication membership lookup in `ProvisionedJwtConverter`, `TenantContextFilter` scope resolution, invitation binding and ADMIN provisioning reads) use the same bounded system scope. WW-22's regression IT (WW-22 T006) covers all of them.

*Open point for the coordinator (2026-12-07):* deactivation step 2 (R3) also reads the target's client organization from `membership` as ADMIN, before the scoped transaction. It is not one of the three reads above; under RLS it needs the same bounded system-scope read or another source for the organization. Not decided here. **Resolved by the coordinator (2026-12-07):** it is read 4 in the list above.

## R5. Module placement and dependencies

- WW-30 has `booking` call `organization.api` (quota, department). If `organization` called `booking.api` directly, the modules would form a cycle. Proposal: `organization.api` declares a small port implemented by `booking` (`hasActiveTrip(subject)`, `cancelBookingsWithoutTrip(subject, reason)` → count). `organization` never imports `booking`; ArchUnit rule `otherModulesUseOnlyOrganizationApi` stays green. The concrete signature is for the WW-30/WW-31/WW-87 owner to define; WW-86 states needs only.
- `ProvisionedJwtConverter` (in `iam`) reads the account status through `organization.api` (e.g. `MembershipService` returns nothing and refuses provisioning for a deactivated account).

## R6. Duplicate invitation (AC5)

Current refusals happen before anything is created: `IDENTITY_EXISTS` when Authentik has any user with that e-mail or username, active or not (`InvitationService.java:65-67`, `AuthentikClient.java:116-137`); `INVITATION_PENDING` from the unique index (`InvitationService.java:87-88`). Both are 409 Problem Details (`ProvisioningExceptionHandler.java:15-19`) with UI messages (`Areas.tsx:80-87`). Broader than AC5 ("active account in the organization"); one Authentik user per e-mail makes a second account for that e-mail impossible anyway. WW86-E06 keeps the rule.

## R7. Platform health (AC6) and WW-117

`/actuator/**` is allowed to ADMIN and FLEET_MANAGER (`SecurityConfiguration.java:106-107`); `/actuator/health` is public by the rule at `SecurityConfiguration.java:86`, exposure per `application.yml:62-66`. **The browser cannot reach it:** nginx proxies only `/api/v1/` to the backend (`app/frontend/nginx.conf:16`) and answers 404 for the rest of `/api/` (`:29`); in deployment actuator moves to the private management port 8081 (`app/compose.deploy.yml:27-28`). Decision (coordinator, 2026-12-07; Developer contract with WW-117, WW86-D06): WW-117's metrics response gets an additive `platformHealth` field (`UP` / `DOWN` / `UNKNOWN`), computed server-side from the backend's own health indicator and visible to FLEET_MANAGER and ADMIN; the WW-86 health page shows it. WW-117 owns the panel, its endpoint, queries and "unavailable" logic; ADMIN sees the platform view (XD-18; per-organization selection for ADMIN is only a WW-117 proposal). WW-86 adds an admin page that places the WW-117 component in the admin area and shows `platformHealth` (WW86-D05, WW86-D06). The ADR 0008 amendment for per-organization metrics is WW-117's pending item, not WW-86's.

## R8. Interaction with PR #96 (Authentik 2026.11.0, open)

- PR #96 changes `app/compose.yml` and the E2E helper `createAuthentikUser`, not `AuthentikClient` or the blueprint.
- Its notes list 2026.11 API changes (`/core/applications/`, the `attributes=` filter, `user_obj` in tokens). WW-86 adds one call: disable a user (PATCH of `is_active` on the user, looked up by UUID). The look-up must not rely on the `attributes=` filter.
- Minimal service-account permission: probably `authentik_core.change_user` (Q13). **Read in documentation only; not empirically validated on 2026.8 or 2026.11.** Object-level scoping of that permission is also unverified.
- Recommendation: implement the Authentik call after #96 is merged or closed, and test it against the version on `main` at that time.

## R9. Neighbour ownership

- WW-85: sign-in refusal for any disabled identity, generic 401/403/CSRF/tenant matrix, provisioning and profile data (contract).
- WW-22: builds the shared membership policy, the role-change service, the last-Client-Manager guard and the `EMPLOYEE`-removal booking effects (ownership in `spec.md` → Dependencies); department transfers never touch bookings (BR19).
- WW-86 for WW-22: the `account` table (lock target).
- WW-23 / WW-30: quota is simultaneous use (XD-07); no counter to decrement.
- WW-24: cancelled bookings are not usage; attribution by the booking's stored department (XD-08).
- WW-30 / WW-31 / WW-87 / WW-88: booking creation check, free idempotent cancellation, active-trip check and trip start lock, trip-ended definition.
- WW-117: the panel and the `platformHealth` field.
