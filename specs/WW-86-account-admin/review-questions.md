> Status: Draft for review, not approved. Prepared 2026-12-07.

# Review questions: WW-86 — Account administration

Each section is one open decision. The recommendations are only recommendations. Nothing here is decided.

| # | Topic | Blocking | Who decides |
| --- | --- | --- | --- |
| Q1 | What the admin list shows (statuses, fields, expired) | Blocks implementation (AC1) | PO |
| Q2 | Which accounts the admin may deactivate or change | Blocks the spec (AC2, AC3) | PO |
| Q3 | Role change "from the next request": feasibility and semantics | Blocks the spec (AC3) | Team + PO |
| Q4 | Booking inside its start window on deactivation | Blocks implementation (AC2) | PO |
| Q5 | Duplicate invite rule and deactivated e-mails | Non-blocking (existing rule satisfies AC5) | PO |
| Q6 | WW-85 / WW-86 split | Non-blocking for the spec; blocks Xray split | Team |
| Q7 | Consumed booking/trip contract and ordering with the IdP | Blocks implementation (AC2 bookings part) | Team (Afonso + Francisco) |
| Q8 | WW-22 / WW-86 split for role changes | Blocks implementation (AC3) | PO + team |
| Q9 | AC6 platform health confirmation | Blocks implementation of AC6 only | PO |
| Q10 | AC4 "every account operation" vs manager invitations | Non-blocking | PO |
| Q11 | Notifying people about cancelled bookings | Non-blocking | PO |

---

## Q1. What the admin list shows

**Context and source.** Jira AC1: "the account shows as pending". There is no read endpoint today; the `invitation` table has `PENDING`, `ACCEPTED`, `REVOKED`, and an expired invitation stays `PENDING` until the same e-mail is invited again (`InvitationService.java:236-254`).
**Why it matters.** AC1 cannot be tested without knowing what "shows" means; the list exposes personal data (BR17, minimisation).
**Alternatives.**
1. Only invitations (pending / accepted / expired). Smallest; does not help deactivation.
2. One list of people: invitations and accounts with status pending / expired / active / deactivated. Serves AC1–AC3 from one page.
3. Two lists (invitations, accounts).
**Recommendation.** Option 2, with e-mail, name, role(s), organization and status only; expired shown as "expired" so the admin can re-invite. Justification: one place to act, no extra data.
**Blocking.** Implementation of AC1. **Who.** PO.

## Q2. Which accounts the admin may deactivate or change

**Context.** Today the admin may only invite Fleet Managers and Client Managers (`InvitationService.java:307-310`); employees are invited by client managers, technicians by fleet managers. AC2/AC3 do not say whose account the admin administers. Not covered: own account, last admin, other admins, pending invitations.
**Why it matters.** Defines FR-018, the 403/409 cases, and the list scope.
**Alternatives.**
1. Any non-ADMIN account in any organization; admins only through Authentik.
2. Only roles the admin provisions (Fleet/Client Manager); employees by client managers (WW-22).
3. Any account, including admins, with "not self" and "not the last admin" guards.
**Recommendation.** Option 1 plus "not self". ADMIN accounts stay managed in Authentik, matching ADR 0014 (ADMIN only through the Authentik group). Withdrawing a pending invitation is a separate small action (revoke), not deactivation.
**Blocking.** The spec (AC2, AC3). **Who.** PO.

## Q3. Role change "applies from the next request"

**Context.** Research R2. Authorities = Authentik claims ∩ local memberships (`ProvisionedJwtConverter.java:102-109`). The browser path re-checks memberships every request but uses the ID token from sign-in (`ProvisionedSessionFilter.java:18-45`); there is no refresh (authentication.md:137). So **removing** a role applies from the next request already; **adding** a role does not, until a new sign-in or a new access token whose claims include it. ADR 0018 (superseded, but its membership details are kept "where consistent") says a role is granted when a local membership exists; the intersection rule is in `authentication.md`, not in an accepted ADR. Also open: replace vs add/remove (several roles per person since V6), and whether ADMIN can be changed here.
**Why it matters.** AC3 as written is not implementable without one of these choices.
**Alternatives.**
1. Local memberships authoritative for business roles; Authentik claim still required for ADMIN. AC3 holds on both paths. Trade-off: a security-rule change; Authentik groups no longer a second check for business roles; needs review and a doc update.
2. Keep the intersection; sync Authentik groups and invalidate the person's backend sessions (session registry). Trade-off: the "next request" becomes a 401 and a silent re-sign-in; bearer clients wait up to the token lifetime; more moving parts.
3. Keep the code; reword AC3 ("removals from the next request, additions from the next sign-in"). Trade-off: changes an AC; least work.
**Recommendation.** Option 1, limited to non-ADMIN roles, with the admin route the only writer of memberships besides invitation binding, and Authentik groups synced for consistency. It meets the AC literally and matches the ADR 0018 wording. Role change = replace the role set for one organization; ADMIN not changeable here (Authentik group only).
**Blocking.** The spec. **Who.** Team (engineering + security review) for the rule; PO for the semantics.

## Q4. A booking inside its start window when the account is deactivated

**Context.** D-10 (tier b): cancel "future bookings"; block on "active trip". D-15 (tier b): a trip can start from booking start until start + 15 min; the vehicle is reserved when the window opens. A booking in that window is neither clearly future nor an active trip.
**Alternatives.**
1. Treat it as future: cancel free, release vehicle and quota.
2. Treat it like an active trip: block until it starts and ends or becomes a no-show.
3. Block only until the no-show release (start + 15 min), then cancel.
**Recommendation.** Option 1: the person will not be able to start the trip once deactivated (no authority), so blocking would only delay; cancelling frees the vehicle sooner. Requires the trip-start lock (Q7) so a start in the same instant cannot slip through.
**Blocking.** Implementation of AC2. **Who.** PO.

## Q5. Duplicate invitations and deactivated e-mails

**Context.** AC5: refuse an e-mail that "already has an active account in the organization". Code refuses more: any Authentik user with that e-mail or username, active or not, any organization (`IDENTITY_EXISTS`), and a pending invitation (`INVITATION_PENDING`) (`InvitationService.java:173-175, 195-197`). Reactivation is in no AC.
**Alternatives.**
1. Keep the existing rule (it satisfies AC5 and more). Deactivated people cannot be re-invited.
2. Narrow to AC5 literally. Impossible in practice: one Authentik user per e-mail, so a second account for the same e-mail cannot be created anyway.
3. Keep the rule and add a distinct `ACCOUNT_DEACTIVATED` reason, plus a reactivate action (new scope).
**Recommendation.** Option 1 now; record reactivation as a possible later story. The reason codes already exist and the UI shows them.
**Blocking.** Non-blocking. **Who.** PO.

## Q6. Split with WW-85 (In Progress, Afonso)

**Context.** WW-85 AC "A deactivated account can't sign in" and the 401/403/CSRF/tenant matrix. WW-86 AC2 repeats the first; AC4 is a 403 matrix. The login check already exists for a user disabled in Authentik (`login.spec.ts:35-39`). No Jira link WW-86 → WW-85 although the text says "Depends on: WW-85".
**Alternatives.**
1. WW-85 owns sign-in refusal for any disabled identity and the generic matrix; WW-86 owns the deactivation operation and proves its outcome end to end (deactivate → sign-in refused), plus the 403 matrix of its own routes.
2. WW-86 owns everything about deactivated accounts; WW-85 drops its AC.
3. Shared Xray Test linked to both stories.
**Recommendation.** Option 1. Clear owner per behaviour; no duplicated test; WW-85 keeps the seeded-inactive check. Add the missing Jira link.
**Blocking.** Non-blocking for the spec; needed before QA splits WW-93/WW-92. **Who.** Team.

## Q7. Consumed booking/trip contract; ordering with the identity provider

**Context.** Booking and trip modules do not exist. The cancellation needs a `booking.api` operation owned by WW-30/WW-31 (Afonso); the active-trip check needs WW-87. Authentik cannot share the database transaction. The admin has no tenant scope, so RLS would hide bookings unless the operation runs in system scope.
**Why it matters.** AC2's second and third sentences; SC-003, SC-004.
**Risk (ordering/atomicity).**
- Authentik first, then local: if the local part fails or is refused (active trip), the person is locked out of sign-in while bookings still hold vehicles and quota; compensation means re-enabling in Authentik.
- Local first, then Authentik: if Authentik fails, the person can authenticate at Authentik but has no authority in Work Wheels; bookings and quota are already consistent. Retry is idempotent.
- Without a shared lock, a trip can start between the active-trip check and the commit.
**Alternatives.**
1. Local transaction (lock account row, active-trip check, cancel, mark deactivated) then Authentik after commit with retry and visible pending state; booking creation and trip start take a shared lock on the same row. (Proposed in plan.)
2. Asynchronous: mark deactivated, cancel bookings in a job. Simpler coupling, but quota released late and harder to test.
3. Authentik first with compensation.
**Recommendation.** Option 1. The exact operation shape is for the booking owner to define; WW-86 only states its needs (contracts/admin-accounts.md).
**Blocking.** Implementation of AC2 (bookings part). **Who.** Team (Afonso as booking owner, Francisco).

## Q8. Split with WW-22 (client managers set employee roles)

**Context.** WW-22 AC2: "Setting an employee's department and roles gives them exactly those permissions (no implied hierarchy)"; WW-22 is out of scope for "platform account administration (WW-86)". WW-86 AC3: admin changes roles. ADR 0014: roles are separate; admin grants no business authority.
**Alternatives.**
1. WW-22: client managers set employee/department and organization roles inside their own organization (tenant-scoped). WW-86: admin changes operator and manager roles (Fleet Manager, Technician, Client Manager) across organizations; admin never edits departments. Both use one shared membership-change operation in `organization` (built once, by whichever story lands first).
2. Admin may change any role, including employees; WW-22 only departments.
3. Only WW-22 changes roles; WW-86 AC3 reduced to deactivation.
**Recommendation.** Option 1. It follows who provisions whom today (`InvitationService.authorize`), keeps the admin away from business structure (ADR 0014) and avoids two implementations of the same rule.
**Blocking.** Implementation of AC3. **Who.** PO + team.

## Q9. AC6 platform health: confirmation pending

**Context.** Jira comment 29 Nov: "added a platform-health criterion to cover FR-M3 (to be confirmed at refinement)". FR-M3 is Should. WW-117 already says "Admins use the same panel to watch platform health" and lists admins among its viewers. "Health status" is undefined (actuator health is public and status-only).
**Alternatives.**
1. Confirm AC6 in WW-86: admin page with health status + WW-117 panel.
2. Drop AC6 from WW-86; FR-M3 health is covered by WW-117 (admins can already see the panel).
3. Confirm, but define "health status" as the component list (database, broker, Authentik) shown only to admins.
**Recommendation.** Option 2: WW-117 already covers it; WW-86 stays focused. If kept, option 1 with status only.
**Blocking.** AC6 only. **Who.** PO.

## Q10. AC4 "every account operation" and manager invitations

**Context.** AC4: "Non-admins get 403 on every account operation". Fleet and client managers may invite today, as ADR 0014 requires ("by invitation from the client manager").
**Alternatives.** 1) "Account operations" = this story's admin routes (list, deactivate, role change); invitations keep their matrix. 2) Invitations become admin-only (contradicts ADR 0014).
**Recommendation.** Option 1; reword AC4 slightly at refinement.
**Blocking.** Non-blocking. **Who.** PO.

## Q11. Notifications

**Context.** D-10 and the ACs say nothing about telling the person or their client manager that bookings were cancelled.
**Alternatives.** None in MVP; e-mail to the person; notice to the client manager.
**Recommendation.** None in MVP; the admin response shows the number cancelled.
**Blocking.** Non-blocking. **Who.** PO.

---

## Inconsistencies found (reported, not resolved)

1. **ADR 0018 status.** The task framing refers to "ADR 0018 session topology". ADR 0018 is Superseded by ADR 0014 (`decisions/index.md:24`); `doc/content/architecture/authentication.md:3` still calls it "Proposed".
2. **Role rule documented outside ADRs.** The claims ∩ memberships rule (authentication.md:14, 21) is not in ADR 0014; ADR 0018 §5 words it as "local membership exists".
3. **AC5 vs code.** Code refuses any existing Authentik identity, active or not, in any organization; AC5 says "active account in the organization".
4. **AC4 vs ADR 0014.** "Every account operation" would include manager invitations that ADR 0014 requires.
5. **AC1 "with a role and organization" vs code.** The admin can only invite Fleet Managers (organization fixed to the operator) and Client Managers.
6. **WW-93 umbrella** lacks AC1, AC5, AC6 and AC4's second sentence; calls D-10 "approved coverage" although PR #80 is unmerged with changes requested.
7. **Jira links.** WW-86 says "Depends on: WW-85" and consumes WW-117 (AC6) but links neither.
8. **Priority.** WW-86 has label `mvp-must`; FR-M3 (account management and platform health) is Should in the Product Specification; FR-M2 is Must.
9. **Consumers of D-10.** The brief's matrix lists WW-30/WW-31 for the cancellation; the neighbours digest also lists WW-87 (trip state). Both are needed.
10. **Overlap WW-85 / WW-86** on "a deactivated account can't sign in" (Q6).
11. **Overlap WW-22 / WW-86** on role changes (Q8).
12. **Service-account permissions.** ADR 0018 consequences and the blueprint give `ww-backend` no permission to change users; WW-86 implementation details require disabling the Authentik user.
13. **Code comment.** `ProvisioningController` calls itself "Minimal provisioning surface for WW-25"; `InvitationService` imports `organization.web.Conflict` (application depends on web). Minor, not WW-86 scope.

## Cross-story review (2026-12-07)

Recorded after all nine I4 specs were drafted. These are coherence notes. None is a decision; each needs review with the stories named.

- C3: **One global lock order.** WW-105 proposes organization → department → vehicles (id asc) → hubs (id asc). Rows from other stories must be placed in it before implementation:
  - the `account` row (WW-86, `FOR UPDATE` on deactivation, `FOR SHARE` in booking and trip start);
  - the `membership` rows (WW-22, `FOR SHARE` in booking, `FOR UPDATE` on placement);
  - the `vehicle_relocation` row (WW-33, before vehicle).
  Proposal: account/membership → organization → department → relocation → vehicles → hubs. WW-33's plan was corrected: a capacity change locks organization then hub, not the hub only.
- C5: **Who grants which role (one joint decision for WW-22 and WW-86).**
  - WW-22 Q1 recommends: the client manager grants only `EMPLOYEE`, nobody changes their own roles, `ADMIN` is never grantable in the app.
  - WW-86 Q8 recommends: client managers set roles inside their organization; the admin sets operator and manager roles.
  The two differ on whether a client manager can grant `CLIENT_MANAGER`. Decide once (ADR 0014), and record it in both specs.
- C7: **Requests to the booking owner (WW-30/WW-31/WW-87, another developer), to agree as one package:**
  - `reassignFutureBookings(vehicleId, reason, requestedAt)` (WW-91 C4);
  - cancel a person's future bookings free of charge with quota released, plus a `FOR SHARE` on the account row in booking and trip start (WW-86);
  - simultaneous use per department with the same predicate as quota enforcement (WW-24 Q9);
  - booking stores `department_id` at acceptance and never changes it, and reads membership `FOR SHARE` (WW-22, BR19);
  - which rule values a booking snapshots and when (WW-23 RQ-10);
  - booking calls `UseRulesApi.lockQuota` (WW-23);
  - trip start calls `VehicleHubs.leaveHub` (WW-105, D-05).
- C9: **API error conventions differ between drafts.**
  - Existing provisioning code uses `INVALID_REQUEST`; other code and most drafts use `VALIDATION_FAILED`.
  - 422 vs 400 for validation.
  - 404 vs 403 for another organization's id.
  WW-22 Q9/Q13 raise this. Recommendation: one team decision recorded against ADR 0016 before the first of these stories merges.
- C11: **WW-117 scope.** The panel is platform-wide (no tenant labels, AC5 and ADR 0008), while UC10, US21 and N6 call technical metrics tenant-scoped (WW-117 RQ1). WW-86 AC6 reuses the same response.
- C5b: **Two endpoints for one function.** WW-22 proposes `PUT /api/v1/memberships/{subject}` with `roles[]`, and WW-86 proposes `PUT /api/v1/admin/accounts/{subject}/roles`. Besides the policy in C5, decide whether there is one endpoint with role-based authorization or two, and which story owns it. Recommendation: one membership endpoint owned by WW-22, with WW-86 adding the admin's authorization rules to it.
