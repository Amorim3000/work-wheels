> Status: Draft for review, not approved. Prepared 2026-12-07.

# Feature Specification: WW-86 — Account administration

**Feature branch:** `WW-86-account-admin`
**Created:** 2026-12-07 | **Status:** Draft for review, not approved
**Input:** [WW-86](https://work-wheels-tqs.atlassian.net/browse/WW-86) (Jira, In Progress, read 2026-12-07), umbrella Test [WW-93](https://work-wheels-tqs.atlassian.net/browse/WW-93), [Product Specification](https://docs.google.com/document/d/18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk/edit) (FR-M2, FR-M3, UC11, N5, US17), ADR 0014 (and ADR 0018, superseded, for the membership details it still documents), decision D-10 (tier b: decided by the PO in WW-107, recorded only in unmerged PR #80).

## Scope in one paragraph

Invitations and provisioning already exist on `main` (WW-25): an admin can invite a Fleet Manager or a Client Manager, the invitation is stored as `PENDING`, Authentik creates the account, and the first request binds the membership. This story specifies **only the remaining work**: showing invitation and account status to the admin, deactivating an account (D-10), changing a role so that it applies from the next request, refusing duplicate invitations with a reason, the 403 matrix for the new admin operations, and an admin view of platform health (pending confirmation). Everything about bookings and trips is consumed from stories that do not exist in code yet (WW-30, WW-31, WW-87).

### What exists today (verified in code at `origin/main` cf86b0f)

| Capability | Where | State |
| --- | --- | --- |
| Admin invites Fleet Manager / Client Manager (with organization) | `organization/web/ProvisioningController.java:55-68`, `organization/InvitationService.java:302-310` | Exists |
| Invitation row with status `PENDING` / `ACCEPTED` / `REVOKED`, 72 h validity | `V3__identity.sql` (table `invitation`), `InvitationService.java:138,180-194` | Exists; **no read endpoint**, so "shows as pending" is not visible anywhere |
| Refusal when the e-mail already has an Authentik user (`IDENTITY_EXISTS`) or a pending invitation (`INVITATION_PENDING`) | `InvitationService.java:173-175, 195-197`; messages in `app/frontend/src/pages/Areas.tsx:80-87` | Exists, but broader than AC5 (see review question Q5) |
| Membership re-resolved on every request (revocation is immediate) | `iam/ProvisionedSessionFilter.java:18-45`, `iam/ProvisionedJwtConverter.java:102-109` | Exists; **grants** are not immediate (see Q3) |
| A deactivated Authentik user cannot sign in | `app/e2e/tests/login.spec.ts:35-39` (seeded `ex.employee`, `is_active: false` in `app/authentik/demo/work-wheels-demo.yaml:103-111`) | Exists for a user deactivated in Authentik by seed; **no operation** deactivates one |
| Backend can disable an Authentik user | `organization/AuthentikClient.java` (create/delete invitation, look users up only); service-account role `app/authentik/blueprints/work-wheels.yaml:38-50` has no `change_user` | **Missing** |
| Role change | — | **Missing** |
| Admin health view | `/actuator/**` allowed to ADMIN (`iam/SecurityConfiguration.java:106-107`); no UI | Partial; metrics panel is WW-117 |

## Clarifications

Only approved decisions are recorded here.

- **D-10 (tier b, decided by the PO in WW-107, recorded only in unmerged PR #80):** on deactivation the user's future bookings are cancelled automatically, the corresponding quota is released, there is no charge, and deactivation is blocked while the user has an active trip; a started trip is never closed by deactivation. The same text is already in the Jira AC.
- **D-15 (tier b, "decided and need no new validation" per the PO comment of 2026-12-01; text survives only in an earlier WW-107 description):** a booked trip can start from the booking start until start + 15 min; the vehicle becomes reserved when this window opens. Relevant to the edge case "booking inside its start window" below, which D-10 does not resolve.
- **ADR 0014 (tier a):** roles are separate; admin rights are never implied by another role and grant no other authority.

## User scenarios and testing

### US1 — See invitation and account status (Priority: P1) — Jira AC1

Inês (platform admin) invites a user and needs to see that the account is waiting for the invitee, so she knows whether to chase it.

**Independent test:** invite a Client Manager as admin, then read the admin account list; the entry shows "pending".

1. **Given** an admin, **When** they invite a user with a role and an organization, **Then** an invitation is sent and the account shows as pending. *(Jira AC1)*

### US2 — Deactivate an account (Priority: P1) — Jira AC2

An employee leaves the hospital. The admin deactivates the account so the person can no longer sign in, and their future bookings stop holding vehicles and quota.

**Independent test:** with synthetic bookings for the account (fixture through the booking contract), deactivate it; sign-in is refused, future bookings are cancelled without charge, quota is released; with an active trip, the deactivation is refused and nothing changes.

1. **Given** an active account, **When** the admin deactivates it, **Then** the account can no longer sign in. *(Jira AC2, first sentence)*
2. **Given** an account with future bookings and no active trip, **When** the admin deactivates it, **Then** its future bookings are cancelled automatically without charge and their quota is released. *(Jira AC2, second sentence; D-10)*
3. **Given** an account with an active trip, **When** the admin tries to deactivate it, **Then** the deactivation is refused, and it succeeds only after the trip has ended. *(Jira AC2, third sentence; D-10)*

### US3 — Change a role (Priority: P2) — Jira AC3

The admin changes what a person may do; the change must take effect without waiting for the person to sign in again.

**Independent test:** with a signed-in session for a user, change the role; the next request from that same session is authorized with the new role and refused for the old one.

1. **Given** a signed-in user, **When** the admin changes their role, **Then** the change applies from the user's next request. *(Jira AC3)*

### US4 — Only the admin administers accounts (Priority: P1) — Jira AC4

**Independent test:** call every account operation of this story as each non-admin role and as an admin; the 403 matrix holds; the admin gets no fleet or business permission.

1. **Given** a caller without the admin role, **When** they call any account operation, **Then** the response is 403. *(Jira AC4, first sentence)*
2. **Given** an admin with no other role, **When** they call a fleet or business endpoint, **Then** the response is 403 (admin rights grant no fleet or business permission). *(Jira AC4, second sentence; ADR 0014)*

### US5 — Duplicate invitation refused (Priority: P2) — Jira AC5

1. **Given** an e-mail that already has an active account in the organization, **When** the admin invites it, **Then** the invitation is refused with a reason. *(Jira AC5)*

### US6 — Platform health for the admin (Priority: P3) — Jira AC6, **pending confirmation at refinement**

Jira: "29 Nov: added a platform-health criterion to cover FR-M3 (to be confirmed at refinement)." The scenario is specified so it can be tested if confirmed; it is not approved scope.

1. **Given** an admin, **When** they open platform health, **Then** they see the health status and the technical metrics panel from WW-117. *(Jira AC6; [NEEDS CLARIFICATION: AC6 was added on 29 Nov "to be confirmed at refinement"; confirmation pending (Q9)])*

### Edge cases

- **Booking inside its start window.** A Confirmed booking whose start has passed but which has no trip yet (D-15 start window, up to start + 15 min) is neither clearly "future" nor an "active trip". [NEEDS CLARIFICATION: does deactivation cancel it, or block like an active trip? (Q4)]
- **Concurrent trip start and deactivation.** A trip start (WW-87) or a booking creation (WW-30) racing with the deactivation must not leave an active trip or a new booking on a deactivated account. The outcome must be one or the other, never both (see plan, locking).
- **Identity provider unavailable** during deactivation. The local deactivation and the Authentik disable cannot share a transaction. The account must not end up able to act in Work Wheels; the admin must see that the identity-provider step is still pending (see plan, ordering).
- **Deactivate twice** (retry, double click): the second call has no further effect and releases no quota twice (WW-31 AC "Cancelling twice never releases the quota twice" applies to the consumed operation).
- **Deactivate an account with a pending, not yet accepted invitation:** [NEEDS CLARIFICATION: is withdrawing a pending invitation the same operation as deactivation, or a separate "revoke invitation" action? (Q2)]
- **Admin deactivates themself, or the last admin:** [NEEDS CLARIFICATION: allowed? (Q2)]
- **Which accounts the admin may deactivate or change** (every role in every organization, or only the roles the admin may invite today, Fleet Manager and Client Manager): [NEEDS CLARIFICATION (Q2)]
- **Re-inviting a deactivated person:** today `IDENTITY_EXISTS` refuses any e-mail that has an Authentik user, active or not (`InvitationService.java:173-175`). Reactivation is not in any AC. [NEEDS CLARIFICATION: is reactivation or re-invitation of a deactivated account in scope? (Q5)]
- **Expired invitation:** a `PENDING` row past `expires_at` is still `PENDING` in the table until the next invite to that e-mail retires it (`InvitationService.java:236-254`). The list must not show it as pending. [NEEDS CLARIFICATION: is "expired" a status the admin sees? (Q1)]
- **Role change to or from ADMIN:** ADMIN comes only from the Authentik admin group and is never obtainable through an invitation claim (`AuthentikAuthoritiesConverter.java:41-45`, ADR 0014). [NEEDS CLARIFICATION: can the in-app role change grant or remove ADMIN? (Q3)]
- **Role change for a user with several roles** (a membership per role, V6): [NEEDS CLARIFICATION: is a role change "replace the role" or "add / remove one role"? (Q3)]
- **Notifications:** D-10 and the ACs say nothing about telling the user or their client manager that bookings were cancelled. Not specified here; listed as a non-blocking question (Q11).

## Requirements

### Functional requirements

Each requirement cites its source. Requirements inherit the tier of their source: Jira AC and Product Specification are tier (a); D-10 is tier (b).

**Status visibility (AC1)**

- **FR-001:** The admin MUST be able to list the accounts and invitations within their administration scope, each with its status, so that a sent, unaccepted invitation shows as pending. *Source: Jira AC1; FR-M3; UC11.*
- **FR-002:** A pending invitation whose validity has passed MUST NOT be shown as pending. [NEEDS CLARIFICATION: shown as "expired" or hidden? (Q1)] *Source: Jira AC1; existing 72 h validity (`InvitationService.java:138`).*
- **FR-003:** The list MUST show, per entry, at least the e-mail, name, role(s), organization and status. [NEEDS CLARIFICATION: exact fields and which accounts are in the admin's scope (all organizations, or only roles the admin provisions) (Q1, Q2)] *Source: Jira AC1; BR17 for data minimisation.*

**Deactivation (AC2, D-10)**

- **FR-010:** The admin MUST be able to deactivate an account. After deactivation the account MUST NOT be able to sign in. *Source: Jira AC2; FR-M3; N5 ("accounts can be created and deactivated").*
- **FR-011:** After deactivation, any existing session or bearer token of that account MUST receive no business or admin authority from the next request on. *Source: Jira AC2 ("can no longer sign in") combined with the existing per-request membership gate (authentication.md, A25). Derived, to confirm at review (Q6).*
- **FR-012:** Deactivation MUST also disable the user in the identity provider (Authentik). *Source: Jira WW-86 implementation details ("deactivation must also disable the identity-provider user").*
- **FR-013:** On deactivation, every future booking of the account MUST be cancelled automatically, without charge, and the corresponding department quota MUST be released, exactly once. *Source: Jira AC2; D-10 (tier b); BR2; WW-31 AC "cancelling twice never releases the quota twice".* The cancellation itself is performed through a `booking.api` operation owned by WW-30/WW-31 ([NEEDS CLARIFICATION: contract to agree with the booking owner (Q7)]).
- **FR-014:** Deactivation MUST be refused while the account has any active trip, with a reason, and MUST leave the account, its bookings and its quota unchanged. It MUST succeed once all active trips have ended. *Source: Jira AC2; D-10 (tier b); BR9.* The active-trip check is consumed from WW-87 ([NEEDS CLARIFICATION: contract to agree (Q7)]).
- **FR-015:** Deactivation MUST never close or end a trip that has started. *Source: D-10 (tier b) "a started trip is never closed by deactivation".*
- **FR-016:** Deactivation MUST keep the history needed for attribution: past bookings, trips and charges keep the department and person they were attributed to. *Source: BR19 (cited in WW-86 implementation details); D-10.*
- **FR-017:** Whether a booking inside its start window (D-15) is cancelled or blocks deactivation: [NEEDS CLARIFICATION (Q4)] *Source: gap between D-10 and D-15.*
- **FR-018:** Which accounts may be deactivated (roles, own account, last admin): [NEEDS CLARIFICATION (Q2)] *Source: Jira AC2 is silent.*

**Role change (AC3)**

- **FR-020:** The admin MUST be able to change an account's role, and the change MUST apply from that user's next request, on both the browser session and the bearer path. *Source: Jira AC3; FR-M2; authentication.md ("both paths end in the same rule").*
- **FR-021:** A role change MUST NOT grant ADMIN implicitly, and MUST NOT give the admin any business authority. *Source: ADR 0014.*
- **FR-022:** The role and organization of the changed membership MUST be valid for the organization (an organization role needs an organization and department; an operator role belongs to the operator organization). *Source: existing invitation rules (`InvitationService.java:302-365`); ADR 0014; BR17.*
- **FR-023:** Which role changes the admin may make, and how they divide with client managers setting employee roles in WW-22: [NEEDS CLARIFICATION (Q3, Q8)] *Source: Jira AC3 vs WW-22 AC2.*

**Authorization (AC4)**

- **FR-030:** Every account operation defined by this story (list, deactivate, change role) MUST return 403 to any caller without the admin role, and 401 without a session or token. *Source: Jira AC4; ADR 0014 tests ("no token returns 401, wrong role returns 403").*
- **FR-031:** The admin role alone MUST NOT grant any fleet or business permission. *Source: Jira AC4; ADR 0014; `Role.java` javadoc.*
- **FR-032:** The existing invitation endpoint keeps its current role matrix (admin, Fleet Manager and Client Manager may invite within their rules). [NEEDS CLARIFICATION: confirm that "every account operation" in AC4 does not include invitations by managers, which ADR 0014 requires (Q10)] *Source: Jira AC4 vs ADR 0014 "by invitation from the client manager".*

**Duplicate invitation (AC5)**

- **FR-040:** Inviting an e-mail that already has an active account in the organization MUST be refused with a stable reason code and a human-readable message. *Source: Jira AC5.* Existing behaviour already refuses (`IDENTITY_EXISTS`, `INVITATION_PENDING`); [NEEDS CLARIFICATION: keep the broader existing rule or narrow it to AC5's wording (Q5)].

**Platform health (AC6, pending confirmation)**

- **FR-050:** The admin MUST be able to see the platform health status and the technical metrics panel from WW-117. *Source: Jira AC6; FR-M3 ("monitors platform health", Should).* [NEEDS CLARIFICATION: AC6 pending confirmation at refinement (Q9); "health status" content not defined (Q9)]
- **FR-051:** The metrics panel is consumed as defined by WW-117 and is not redefined here. *Source: ownership matrix (WW-117 owns the panel).*

### Key entities

- **Account:** a person known to Authentik by an immutable subject (`sub`), with one membership per role held in Work Wheels. Status: pending (invited, not accepted), active, deactivated. [NEEDS CLARIFICATION: "expired" as a status (Q1)]
- **Invitation:** existing; e-mail, role, organization, department, inviter, status, expiry.
- **Membership:** existing; subject, role, organization, department. A role change alters memberships; deactivation must make them grant nothing.
- **Deactivation record:** who deactivated whom, when, and the outcome of the identity-provider step (needed for the admin to see a pending IdP step and for audit). Proposed in the plan.
- **Booking / trip (consumed, not owned):** future bookings and active trips of a person, owned by WW-30/WW-31/WW-87.

### Out of scope / owned by other stories

- Registration by e-mail domain, sign-in, the generic 401/403/CSRF/tenant matrix and the sign-in side of "a deactivated account can't sign in": **WW-85** (In Progress, Afonso). See Q6 for the split.
- Departments, placing employees and setting employee roles by client managers: **WW-22**. See Q8.
- Booking creation, quota counting and locking: **WW-30**. Booking cancellation semantics (free cancellation, quota released once): **WW-31**. Trip start and the active-trip state: **WW-87**. This story consumes them.
- Technical metrics panel, its queries and "unavailable" logic: **WW-117**. Business KPIs: WW-90. Dashboards and alerts: WW-84.
- Reactivation of a deactivated account: not in any AC (Q5).
- Notifications about cancelled bookings: not in any AC (Q11).
- Upgrading Authentik: PR #96 (interaction noted in the plan).

### Dependencies

| Direction | Contract | Owner | State |
| --- | --- | --- | --- |
| Provided | Admin account API: list accounts and invitations with status; deactivate; change role (see `contracts/admin-accounts.md`) | WW-86 | Proposed here |
| Consumed | `booking.api` operation: cancel all future bookings of a person, free of charge, releasing quota once, in the caller's transaction | WW-30 / WW-31 (Afonso) | **To agree**; booking module does not exist yet |
| Consumed | Active-trip query for a person, consistent with trip start under concurrency | WW-87 (Afonso), booking/trip module | **To agree**; trip module does not exist yet |
| Consumed | Technical metrics panel (API p95, error rate, telemetry lag p95, "unavailable") | WW-117 | Per WW-117 plan; AC6 pending confirmation |
| Consumed | Sign-in refusal for a disabled identity, 401/403 base matrix | WW-85 | Exists in part (login.spec.ts A2) |
| Consumed | Authentik admin API: disable a user, change group membership | Authentik (PR #96 moves it to 2026.11) | Service-account permission missing |

## Success criteria

- **SC-001:** After an admin invites a user, the admin's account list shows that user as pending within the same page visit, without any database or Authentik console access. *(AC1)*
- **SC-002:** For a deactivated account, 100 % of sign-in attempts are refused and 100 % of requests from a session or token opened before the deactivation get no business or admin authority from the next request. *(AC2, FR-011)*
- **SC-003:** For a deactivated account with N future bookings (test with N = 0, 1 and several), exactly N bookings are cancelled with no charge entry, and department quota usage drops by exactly the cancelled amount, even when the deactivation is retried. *(AC2, D-10)*
- **SC-004:** In a concurrent run of deactivation against trip start for the same person, every run ends with either an active trip and an active account, or a deactivated account and no active trip; never both. *(AC2, D-10)*
- **SC-005:** After a role change, the very next request of that user is authorized according to the new role on both the cookie and bearer paths. *(AC3)*
- **SC-006:** Each new account operation returns 403 for each of the four non-admin roles and 401 without credentials; an admin-only identity gets 403 on every fleet and business endpoint. *(AC4)*
- **SC-007:** A duplicate invitation is refused with a stable code and a message the admin understands, and no Authentik invitation or e-mail is created. *(AC5)*
- **SC-008 (if AC6 is confirmed):** The admin sees health status and the WW-117 panel; an unavailable source reads "unavailable", never healthy. *(AC6)*

## Assumptions

- Authentik remains the identity provider and owns credentials (ADR 0004, 0014). Work Wheels never stores passwords.
- All test data is synthetic.
- No assumption is made about product behaviour where the sources are silent; those points are marked above and listed in `review-questions.md`.
