> Status: Draft for review, not approved. Prepared 2026-12-07.

# Research: WW-86 — Account administration

Findings from the code at `origin/main` cf86b0f, the ADRs and the sources listed in `spec.md`. Every claim cites a file. Engineering choices here are **proposed, pending review**.

## R1. What already exists (do not rebuild)

- **Invite:** `POST /api/v1/invitations` (`organization/web/ProvisioningController.java:55-68`). Route gate: ADMIN, FLEET_MANAGER, CLIENT_MANAGER (`iam/SecurityConfiguration.java:132-133`). Who may invite whom is in `InvitationService.authorize` (`organization/InvitationService.java:302-337`): ADMIN invites FLEET_MANAGER (operator organization) and CLIENT_MANAGER (a client organization); ADMIN can never be invited (`:304-306`).
- **Storage:** table `invitation` with status `PENDING` / `ACCEPTED` / `REVOKED`, partial unique index on `lower(email)` where `PENDING` (`V3__identity.sql`). Validity 72 h (`InvitationService.java:138`). An expired `PENDING` row is only retired to `REVOKED` when the same e-mail is invited again (`:236-254`); there is no `EXPIRED` status.
- **Binding:** first request after enrollment consumes the invitation and inserts the membership from the stored row (`JdbcMembershipService.java:69-124`).
- **Membership:** one row per `(subject, role)` (`V6__multiple_roles_per_identity.sql`); `subject` is the Authentik user UUID. No status column, no `deactivated_at`.
- **Authentik client:** `createInvitation`, `deleteInvitation`, `deleteInvitationNamed`, `userExists`, `userUuid` (`organization/AuthentikClient.java:418-524`). No call disables a user or changes groups.
- **Service-account permissions:** `authentik_flows.view_flow`, `authentik_stages_invitation.{add,view,delete}_invitation`, `authentik_core.view_user` (`app/authentik/blueprints/work-wheels.yaml:38-50`). Disabling a user or changing groups needs an additional permission (at least `authentik_core.change_user`; group changes may need a group permission). **Not verified against Authentik 2026.11 RBAC**; to check during implementation (see R6).
- **UI:** `AdminArea` shows a scope note and the invite form only (`app/frontend/src/pages/Areas.tsx:232-253`).
- **Tests to reuse:** `ProvisioningIT`, `ProvisioningControllerTest`, `AuthentikClientTest`, `SecurityApiTest`, `BrowserSessionTest` (incl. `aSessionWhoseMembershipWasRevokedLosesItsRolesOnTheNextRequest`, `:152`), e2e `invitations.spec.ts`, `login.spec.ts`, `authorization.spec.ts`.

## R2. Role change "from the next request": is it feasible without a token refresh?

**How roles are resolved today.**
- Bearer path: `ProvisionedJwtConverter.convert` runs on every request on the access token (`iam/ProvisionedJwtConverter.java:93-96`).
- Browser path: `ProvisionedSessionFilter` re-runs the converter on every request using the **ID token stored in the session at sign-in** (`iam/ProvisionedSessionFilter.java:18-23, 35-45`). The session keeps the original sign-in result.
- Rule: authorities = roles **claimed by Authentik** (groups claim, or `ww_role` from invitation enrollment, `iam/AuthentikAuthoritiesConverter.java:19-45`) **intersected with** roles held as local memberships (`ProvisionedJwtConverter.java:102-109`; `doc/content/architecture/authentication.md:14,21`).

**Consequence.**
- **Removing** a role (delete the membership row) applies from the next request on both paths. Already proven by `BrowserSessionTest:152` (A25).
- **Adding** a role does **not** apply from the next request: the stored ID token (browser) or the current access token (bearer) does not claim the new role, so the intersection drops it. It applies only after a new token: a new sign-in for the browser (the backend has no refresh of the ID token; authentication.md:137 "there is no refresh token"), or the next access token for bearer clients (15 min, ADR 0018 §7). And only if the Authentik claim also changes: invited users carry a fixed `ww_role` attribute (`InvitationService.java:220-221`), so the Authentik groups must be updated too.
- So **a role change that adds a role is not feasible from the next request** with the current rule, whatever is done in Authentik.

**Options (detail and recommendation in review-questions Q3).**
1. Make local memberships authoritative for business roles (drop the claim intersection for non-ADMIN roles; keep ADMIN gated by the Authentik group). Meets AC3 literally on both paths. It is a security-rule change: the intersection is documented in authentication.md but **not** in an accepted ADR. ADR 0018 §5 (superseded, details "retained where consistent") says "A role is granted only if a local membership with that same role exists", which matches option 1, not the intersection.
2. Keep the intersection, update Authentik groups too, and invalidate the user's backend sessions so the next browser request re-authenticates (silently while the 8 h Authentik session lives). The next request gets 401 and the SPA redirects: arguably "next sign-in", not "next request". Needs a session registry (sessions are in memory, authentication.md:136). Bearer clients still wait for a new token.
3. Keep the code; ask the PO to reword AC3 ("removal applies from the next request; addition from the next sign-in").

Note: the task framing names "ADR 0018 session topology". ADR 0018 is **Superseded by ADR 0014** (`decisions/index.md:24`, ADR 0018 status line). ADR 0014 governs; ADR 0018 is cited only for the membership details it still documents. `authentication.md:3` still calls ADR 0018 "Proposed" (inconsistency, see review-questions).

## R3. Deactivation: what makes the account inert, and in what order

Three effects must happen: (a) no authority in Work Wheels from the next request, (b) no new sign-in, (c) future bookings cancelled and quota released (D-10), guarded by (d) no active trip.

- (a) is cheap and immediate: memberships stop granting anything (the per-request gate in R2). This must be part of the local transaction.
- (b) needs Authentik: disabling the user (`is_active = false`; the seeded `ex.employee` proves an inactive Authentik user cannot sign in, `login.spec.ts:35-39`). Authentik is not part of the database transaction.
- (c) and (d) need the booking/trip modules, which do not exist yet. In a modular monolith on one PostgreSQL database they can run **in the same transaction** as (a) if `booking.api` exposes an operation that joins the caller's transaction.

**Ordering, proposed (pending review):** one local transaction does (d) check under lock, (c) cancel, (a) mark deactivated; after commit, (b) disable in Authentik, with retry and a visible "identity provider pending" state. Reasoning:
- If Authentik fails after the local commit, the person can still authenticate at Authentik but gets **no authority** in Work Wheels (a), so the window is harmless and visible to the admin. Retrying is idempotent.
- The reverse order (Authentik first) risks a disabled login with bookings still holding vehicles and quota if the local transaction then fails or is refused by the active-trip check; compensation would mean re-enabling a user in Authentik, which is worse.
- This mirrors the existing pattern: Authentik calls follow the local outcome via `TransactionSynchronization` (`InvitationService.java:256-298`).

**Concurrency (ADR 0003).** The active-trip check and a concurrent trip start (WW-87) or booking creation (WW-30) must serialize. Proposed: deactivation takes a row lock on the person's account record; trip start and booking creation re-check that the account is active under a shared lock (or `SELECT … FOR SHARE`) on the same row in their own transaction. This is a requirement on WW-30/WW-87 and must be agreed (review-questions Q7). Without it, a trip can start between the check and the commit.

**Tenant scope.** The admin has no tenant scope: `TenantContextFilter` grants scope only to operator and organization roles (`iam/TenantContextFilter.java:177-180, 213-232`). Booking tables will carry RLS (ADR 0016, V7 pattern), so a cancellation run under the admin's request would see **no rows**. The cancellation must run in explicit system scope (`TenantContext.system`, `organization/api/TenantContext.java:65`) limited to the target person, inside the agreed `booking.api` operation. This keeps ADR 0014 ("admin grants no business authority"): the admin never reads booking data; the operation only reports counts.

**Module dependency.** WW-30's design has `booking` call `organization.api` (quota). If `organization` called `booking.api` for the cancellation, the modules would depend on each other. Proposed: put the orchestration in `iam` (already depends on `organization.api`; would add `booking.api`), or define a port in `organization.api` that `booking` implements. Decide in the plan review.

## R4. Duplicate invitation (AC5)

Current refusals happen **before** anything is created: `IDENTITY_EXISTS` when Authentik has any user with that e-mail or username, active or not, in any organization (`InvitationService.java:173-175`, `AuthentikClient.java:491-506`); `INVITATION_PENDING` from the unique index (`:195-197`). Both are 409 Problem Details with a `code` (`ProvisioningExceptionHandler.java:249-253`) and have UI messages (`Areas.tsx:80-87`).
This is broader than AC5 ("active account in the organization"): it also refuses deactivated accounts and accounts in other organizations. Because one Authentik user is one e-mail, a second account for the same e-mail is impossible anyway; adding a role to an existing person is the role-change path, not an invitation. Recommendation in Q5: keep the existing rule and document that it satisfies AC5; distinguish "deactivated account" with its own code only if reactivation is approved.

## R5. Platform health (AC6)

`/actuator/**` is already allowed to ADMIN and FLEET_MANAGER (`SecurityConfiguration.java:106-107`); `/actuator/health` is public (`:86`) and shows status only (exposure `health,info,metrics`, `application.yml:65-66`; no `show-details`). The metrics panel is WW-117's; its route and roles ("client managers, operators and admins can see the panel") are defined there. WW-86 adds at most an admin page that embeds the WW-117 panel and the health status. AC6 is pending confirmation.

## R6. Interaction with PR #96 (Authentik 2026.11.0, open)

- PR #96 changes `app/compose.yml` (image, `AUTHENTIK_WEB__BASE_URL`) and the E2E helper `createAuthentikUser` (`PasswordDevice.set_password`), not `AuthentikClient`.
- Its notes list API changes in 2026.11 (`/core/applications/`, the `attributes=` filter, `user_obj` in tokens) and say the backend uses none of them. WW-86 **adds** Authentik calls (disable user, change groups, possibly a lookup by UUID). These must be written and tested against **2026.11**, not 2026.8, if #96 merges first; the lookup must not rely on the `attributes=` filter.
- WW-86 also needs a blueprint change (service-account permissions). #96 does not touch the blueprint, so no textual conflict, but the permission names must be checked against 2026.11 RBAC.
- E2E tests that create users must use the 2026.11 helper.
- Recommendation: rebase WW-86 implementation after #96 is merged or closed; do not implement Authentik calls before knowing the target version.

## R7. Neighbour ownership found while reading

- WW-85 (In Progress) owns registration, sign-in, the 401/403/CSRF/tenant matrix, and "a deactivated account can't sign in" (sign-in side). WW-86 AC2 repeats it. Split proposed in Q6.
- WW-22 AC2: "Setting an employee's department and roles gives them exactly those permissions". WW-86 AC3: admin changes roles. Split proposed in Q8.
- WW-117 owns the panel; WW-86 consumes it (AC6).
- D-10 consumers: the brief's matrix names WW-30/WW-31 for the cancellation; the neighbours digest adds WW-87 for the trip state. Both are needed.
