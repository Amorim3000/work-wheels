> Status: Draft — review consolidated 2026-12-07; not approved. Pending: see `spec.md` status line.
>
> This file is history. The original questions and texts are kept unchanged; each has an "Outcome (2026-12-07)" block added after the review. New questions Q12–Q19 come from the review report §9.

# Review questions: WW-86 — Account administration

Each section is one open decision. The recommendations are only recommendations. Nothing here is decided.

*(2026-12-07: the sentence above described the first draft. The outcomes below record what the review decided and with which provenance; see `spec.md` → Decisions.)*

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


### Status after the review (2026-12-07)

| # | Status | Blocking | Owner |
| --- | --- | --- | --- |
| Q1 | Decided by reviewer (WW86-E05) | No | — |
| Q2 | Decided by reviewer (WW86-D02) | No | — |
| Q3 | Decided by reviewer (WW86-D01); ADR 0014 amendment pending | Role-gate change only | Team |
| Q4 | Decided by reviewer, pending PO approval (WW86-D03, XD-15) | FR-017 only | PO |
| Q5 | Engineering decision (WW86-E06) | No | — |
| Q6 | Engineering decision; contract with WW-85 not agreed | Xray split | Afonso + Francisco |
| Q7 | Engineering decision; contracts not agreed (XD-17) | Bookings part of AC2 | Afonso (WW-30 developer) + Francisco |
| Q8 | Decided by reviewer (WW86-D02); endpoint contract with WW-22 | Role change endpoint | WW-22 + WW-86 |
| Q9 | Decided by reviewer (WW86-D05); AC6 refinement note for PO | No | PO |
| Q10 | Decided by reviewer; AC4 wording to PO | No | PO |
| Q11 | Decided by reviewer (WW86-E08) | No | — |
| Q12 | Open | Role-gate change | Team (architecture) |
| Q13 | Open | Authentik call only | Francisco, after PR #96 |
| Q14 | Closed by register: Pending PO approval (D-WW22-02, XD-15) | FR-018/FR-024 only | PO |
| Q15 | Open | No | PO |
| Q16 | Open | US1 list only | Afonso (WW-85) + Francisco |
| Q17 | Open (developer contracts) | Bookings part of AC2, WW86-D04 | Afonso + Francisco |
| Q18 | Closed by register (XD-18, WW-117 RQ7/RQ10) | No | — |
| Q19 | Open (approvals list) | Spec approval | PO, team |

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

**Outcome (2026-12-07).** Decision: one list of invitations and accounts (option 2), statuses Active, Pending, Expired, Deactivated, Deactivated — synchronization pending; a pending invitation is never shown as an account; identity, organization, roles and status only; search; no per-row Authentik call (WW86-E05, FR-001–003). Provenance: Reviewer decision. Evidence: report §7. Status: **Decided by reviewer.** The origin of name and e-mail is split out as Q16.

## Q2. Which accounts the admin may deactivate or change

**Context.** Today the admin may only invite Fleet Managers and Client Managers (`InvitationService.java:307-310`); employees are invited by client managers, technicians by fleet managers. AC2/AC3 do not say whose account the admin administers. Not covered: own account, last admin, other admins, pending invitations.
**Why it matters.** Defines FR-018, the 403/409 cases, and the list scope.
**Alternatives.**
1. Any non-ADMIN account in any organization; admins only through Authentik.
2. Only roles the admin provisions (Fleet/Client Manager); employees by client managers (WW-22).
3. Any account, including admins, with "not self" and "not the last admin" guards.
**Recommendation.** Option 1 plus "not self". ADMIN accounts stay managed in Authentik, matching ADR 0014 (ADMIN only through the Authentik group). Withdrawing a pending invitation is a separate small action (revoke), not deactivation.
**Blocking.** The spec (AC2, AC3). **Who.** PO.

**Outcome (2026-12-07).** Decision: only ADMIN deactivates, and only non-ADMIN accounts other than their own; ADMIN accounts are administered in Authentik by the platform operator; no invitation-revocation action in this story (WW86-D02, WW86-E08, FR-010). Provenance: Reviewer decision (XD-15). Evidence: report §2 WW86-D02, §7. Status: **Decided by reviewer.** The last-Client-Manager guard is D-WW22-02 (see Q14).

## Q3. Role change "applies from the next request"

**Context.** Research R2. Authorities = Authentik claims ∩ local memberships (`ProvisionedJwtConverter.java:102-109`). The browser path re-checks memberships every request but uses the ID token from sign-in (`ProvisionedSessionFilter.java:18-45`); there is no refresh (authentication.md:137). So **removing** a role applies from the next request already; **adding** a role does not, until a new sign-in or a new access token whose claims include it. ADR 0018 (superseded, but its membership details are kept "where consistent") says a role is granted when a local membership exists; the intersection rule is in `authentication.md`, not in an accepted ADR. Also open: replace vs add/remove (several roles per person since V6), and whether ADMIN can be changed here.
**Why it matters.** AC3 as written is not implementable without one of these choices.
**Alternatives.**
1. Local memberships authoritative for business roles; Authentik claim still required for ADMIN. AC3 holds on both paths. Trade-off: a security-rule change; Authentik groups no longer a second check for business roles; needs review and a doc update.
2. Keep the intersection; sync Authentik groups and invalidate the person's backend sessions (session registry). Trade-off: the "next request" becomes a 401 and a silent re-sign-in; bearer clients wait up to the token lifetime; more moving parts.
3. Keep the code; reword AC3 ("removals from the next request, additions from the next sign-in"). Trade-off: changes an AC; least work.
**Recommendation.** Option 1, limited to non-ADMIN roles, with the admin route the only writer of memberships besides invitation binding, and Authentik groups synced for consistency. It meets the AC literally and matches the ADR 0018 wording. Role change = replace the role set for one organization; ADMIN not changeable here (Authentik group only).
**Blocking.** The spec. **Who.** Team (engineering + security review) for the rule; PO for the semantics.

**Outcome (2026-12-07).** Decision: option 1, as WW86-D01: local memberships are the authority for business roles on every request and both paths; ADMIN stays separate (Authentik group plus local membership), never changed by the product; a role change sets the actor-manageable roles and leaves others untouched. Options 2 and 3 are superseded. Provenance: Reviewer decision (XD-15). Evidence: report §2 WW86-D01; `ProvisionedJwtConverter.java:44-67`; ADR 0018 §5 wording. Status: **Decided by reviewer; ADR 0014 amendment pending team approval** (text in `research.md` R2), blocking the role-gate change only. ADMIN revocation is split out as Q12.

## Q4. A booking inside its start window when the account is deactivated

**Context.** D-10 (tier b): cancel "future bookings"; block on "active trip". D-15 (tier b): a trip can start from booking start until start + 15 min; the vehicle is reserved when the window opens. A booking in that window is neither clearly future nor an active trip.
**Alternatives.**
1. Treat it as future: cancel free, release vehicle and quota.
2. Treat it like an active trip: block until it starts and ends or becomes a no-show.
3. Block only until the no-show release (start + 15 min), then cancel.
**Recommendation.** Option 1: the person will not be able to start the trip once deactivated (no authority), so blocking would only delay; cancelling frees the vehicle sooner. Requires the trip-start lock (Q7) so a start in the same instant cannot slip through.
**Blocking.** Implementation of AC2. **Who.** PO.

**Outcome (2026-12-07).** Decision: option 1, as WW86-D03: a booking in its open start window without a trip is cancelled immediately, free, releasing vehicle and quota; the system does not wait for the no-show (example: 14:00 booking, deactivation 14:07, no-show 14:15). Provenance: Pending PO approval (extends D-10; XD-15). Evidence: report §2 WW86-D03. Status: **Decided by reviewer, pending PO approval**; blocks merging FR-017 tests, not the rest of AC2. PO question: "When an account is deactivated during a booking's 15-minute start window and no trip has started, may the booking be cancelled immediately and free of charge, like a future booking?"

## Q5. Duplicate invitations and deactivated e-mails

**Context.** AC5: refuse an e-mail that "already has an active account in the organization". Code refuses more: any Authentik user with that e-mail or username, active or not, any organization (`IDENTITY_EXISTS`), and a pending invitation (`INVITATION_PENDING`) (`InvitationService.java:173-175, 195-197`). Reactivation is in no AC.
**Alternatives.**
1. Keep the existing rule (it satisfies AC5 and more). Deactivated people cannot be re-invited.
2. Narrow to AC5 literally. Impossible in practice: one Authentik user per e-mail, so a second account for the same e-mail cannot be created anyway.
3. Keep the rule and add a distinct `ACCOUNT_DEACTIVATED` reason, plus a reactivate action (new scope).
**Recommendation.** Option 1 now; record reactivation as a possible later story. The reason codes already exist and the UI shows them.
**Blocking.** Non-blocking. **Who.** PO.

**Outcome (2026-12-07).** Decision: option 1, keep `IDENTITY_EXISTS` / `INVITATION_PENDING` (WW86-E06); reactivation out of scope (WW86-E08). Provenance: Engineering recommendation. Evidence: `InvitationService.java:173-175, 195-197`. Status: **Engineering decision.** AC5 wording is narrower than the code (inconsistency 3, non-blocking). Whether a deactivated person's e-mail may ever be reused is Q15.

## Q6. Split with WW-85 (In Progress, Afonso)

**Context.** WW-85 AC "A deactivated account can't sign in" and the 401/403/CSRF/tenant matrix. WW-86 AC2 repeats the first; AC4 is a 403 matrix. The login check already exists for a user disabled in Authentik (`login.spec.ts:35-39`). No Jira link WW-86 → WW-85 although the text says "Depends on: WW-85".
**Alternatives.**
1. WW-85 owns sign-in refusal for any disabled identity and the generic matrix; WW-86 owns the deactivation operation and proves its outcome end to end (deactivate → sign-in refused), plus the 403 matrix of its own routes.
2. WW-86 owns everything about deactivated accounts; WW-85 drops its AC.
3. Shared Xray Test linked to both stories.
**Recommendation.** Option 1. Clear owner per behaviour; no duplicated test; WW-85 keeps the seeded-inactive check. Add the missing Jira link.
**Blocking.** Non-blocking for the spec; needed before QA splits WW-93/WW-92. **Who.** Team.

**Outcome (2026-12-07).** Decision: option 1: WW-85 owns sign-in refusal for any disabled identity and the generic matrix; WW-86 owns the deactivation operation and its end-to-end proof (deactivate → sign-in refused, old session and token get nothing). Account creation at provisioning and profile data are a developer contract with WW-85. Provenance: Engineering recommendation; Developer contract with WW-85 (Afonso). Status: **Engineering decision; contract not agreed yet** (non-blocking for the spec; needed before the Xray split). The missing Jira link is reported, not edited.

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

**Outcome (2026-12-07).** Decision: option 1, refined as WW86-E02 (local transaction; Authentik after commit; persistent, automatic, idempotent reconciliation; never reactivate to compensate) and WW86-E03 (lock order account → membership → organization → booking, XD-17). Tenant scope set before the transaction, narrowed to the target's organization (WW86-E04, XD-16). Provenance: Engineering recommendation; Developer contract with the WW-30/31/87/88 owner. Evidence: report §4, §6; XD-17; ADR 0020 / P-4 for pending deposits. Status: **Engineering decision; developer contracts not agreed — blocking the bookings part of AC2.** Owner: Afonso (as WW-30 developer) and Francisco. See Q17.

## Q8. Split with WW-22 (client managers set employee roles)

**Context.** WW-22 AC2: "Setting an employee's department and roles gives them exactly those permissions (no implied hierarchy)"; WW-22 is out of scope for "platform account administration (WW-86)". WW-86 AC3: admin changes roles. ADR 0014: roles are separate; admin grants no business authority.
**Alternatives.**
1. WW-22: client managers set employee/department and organization roles inside their own organization (tenant-scoped). WW-86: admin changes operator and manager roles (Fleet Manager, Technician, Client Manager) across organizations; admin never edits departments. Both use one shared membership-change operation in `organization` (built once, by whichever story lands first).
2. Admin may change any role, including employees; WW-22 only departments.
3. Only WW-22 changes roles; WW-86 AC3 reduced to deactivation.
**Recommendation.** Option 1. It follows who provisions whom today (`InvitationService.authorize`), keeps the admin away from business structure (ADR 0014) and avoids two implementations of the same rule.
**Blocking.** Implementation of AC3. **Who.** PO + team.

**Outcome (2026-12-07).** Decision: the WW86-D02 matrix (= WW-22 D-WW22-01): ADMIN → FLEET_MANAGER, CLIENT_MANAGER; FLEET_MANAGER → CLIENT_MANAGER, TECHNICIAN; CLIENT_MANAGER → EMPLOYEE in own organization; one shared membership policy and operation. This differs from the first-draft recommendation (option 1 gave client managers wider powers); the register prevails. Provenance: Reviewer decision (XD-15); endpoint ownership is a Developer contract with WW-22. Status: **Decided by reviewer.** Endpoints (coordinator update): two endpoints, `PUT /api/v1/memberships/{subject}` (WW-22) and `PUT /api/v1/admin/accounts/{subject}/roles` (WW-86), over the one shared operation, as decided in the WW-22 review.

## Q9. AC6 platform health: confirmation pending

**Context.** Jira comment 29 Nov: "added a platform-health criterion to cover FR-M3 (to be confirmed at refinement)". FR-M3 is Should. WW-117 already says "Admins use the same panel to watch platform health" and lists admins among its viewers. "Health status" is undefined (actuator health is public and status-only).
**Alternatives.**
1. Confirm AC6 in WW-86: admin page with health status + WW-117 panel.
2. Drop AC6 from WW-86; FR-M3 health is covered by WW-117 (admins can already see the panel).
3. Confirm, but define "health status" as the component list (database, broker, Authentik) shown only to admins.
**Recommendation.** Option 2: WW-117 already covers it; WW-86 stays focused. If kept, option 1 with status only.
**Blocking.** AC6 only. **Who.** PO.

**Outcome (2026-12-07).** Decision: keep AC6; WW-86 integrates the WW-117 health and metrics panel in the admin area without duplicating queries, endpoints or components (WW86-D05). The first-draft recommendation (drop AC6) is superseded. Provenance: Reviewer decision (XD-18; WW-117 RQ7/RQ10). Status: **Decided by reviewer; AC6's own "to be confirmed at refinement" note is still for the PO** (non-blocking for other ACs). The integration contract is not open (see Q18).

## Q10. AC4 "every account operation" and manager invitations

**Context.** AC4: "Non-admins get 403 on every account operation". Fleet and client managers may invite today, as ADR 0014 requires ("by invitation from the client manager").
**Alternatives.** 1) "Account operations" = this story's admin routes (list, deactivate, role change); invitations keep their matrix. 2) Invitations become admin-only (contradicts ADR 0014).
**Recommendation.** Option 1; reword AC4 slightly at refinement.
**Blocking.** Non-blocking. **Who.** PO.

**Outcome (2026-12-07).** Decision: option 1: "every account operation" = the platform-administration operations (list, deactivation, health page); manager invitation and employee-management flows keep their permissions (WW86-D02, FR-032). Provenance: Reviewer decision (XD-15). Status: **Decided by reviewer; AC4 wording clarification to propose to the PO** (non-blocking).

## Q11. Notifications

**Context.** D-10 and the ACs say nothing about telling the person or their client manager that bookings were cancelled.
**Alternatives.** None in MVP; e-mail to the person; notice to the client manager.
**Recommendation.** None in MVP; the admin response shows the number cancelled.
**Blocking.** Non-blocking. **Who.** PO.

**Outcome (2026-12-07).** Decision: no notifications in this story; the admin sees the number of cancelled bookings (WW86-E08). Provenance: Reviewer decision. Evidence: report §7. Status: **Decided by reviewer.**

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

**Outcome (2026-12-07) for the inconsistencies above.**
1. Still true; the ADR 0014 amendment proposal (research R2) includes fixing `authentication.md:3`. Reported, not edited.
2. Addressed by WW86-D01 and the amendment proposal (pending team approval).
3. Kept as a non-blocking wording difference (Q5 outcome).
4. Resolved by WW86-D02 (Q10 outcome); AC4 wording to the PO.
5. Still true; consistent with the WW86-D02 matrix. Reported only.
6. Still true; recorded in `traceability.md`; QA owns WW-93.
7. Still true; Jira not edited.
8. Still true; priority is a PO/backlog matter. Reported only.
9. Resolved: WW-30, WW-31, WW-87 and WW-88 are all consumed (contracts table in `spec.md`).
10. Resolved by Q6 outcome.
11. Resolved by WW86-D02 and the shared policy (Q8 outcome).
12. Still true; Q13 tracks the minimal permission.
13. Out of scope; unchanged.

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

**Outcome (2026-12-07) for the cross-story notes.**
- C3: superseded by the register's global lock order XD-17 (`account → membership → organization → department → ticket → booking → trip → vehicle → hub`). Engineering recommendation; developer contract with WW-30/31/87/88. The relocation row is now "ticket".
- C5: resolved by WW86-D02 = D-WW22-01 (XD-15): the client manager grants only EMPLOYEE; FLEET_MANAGER grants CLIENT_MANAGER and TECHNICIAN; ADMIN grants FLEET_MANAGER and CLIENT_MANAGER. Reviewer decision.
- C7: WW-86's items in the package are now listed in `contracts/admin-accounts.md` → Consumed. Still to agree (Q17).
- C9: resolved by XD-14 (422 only for `VALIDATION_FAILED`; 404 for other tenants; 409 for state-dependent refusals). Applied in the contracts.
- C11: WW-117 scope is handled in WW-117 (XD-18: ADR 0008 amendment and AC5 rewording pending there). WW-86 shows the platform view only.
- C5b: one shared policy and operation; endpoint ownership is a developer contract with WW-22 (recommendation: one endpoint). See Q8 outcome.
  - **Coordinator update (2026-12-07):** superseded. The WW-22 review decided two external endpoints (`/api/v1/memberships/{subject}` and `/api/v1/admin/accounts/{subject}/roles`) over one shared policy and operation; WW-86 follows it so the two specs agree. Engineering decision.

---

## Questions added by the review (2026-12-07, from report §9)

## Q12. Effective revocation of an externally assigned ADMIN

**Context.** ADMIN comes from the Authentik `work-wheels-admin` group. `ProvisionedJwtConverter.java:59-65` re-creates the local ADMIN membership on every request where the token claims the group and the membership is missing. A browser session keeps its sign-in ID token (no refresh), so after the operator removes the group in Authentik, an open session still claims it; deleting the local membership is undone on that session's next request.
**Why it matters.** WW86-D01 asks that no stale claim or automatic provisioning restore revoked privileges.
**Alternatives.** (A) Auto-provision ADMIN only when the subject has no account yet (first provisioning); afterwards ADMIN changes are a documented operator procedure (remove group **and** local membership); ADMIN requires both. (B) Keep auto-provisioning but only from tokens issued after the last revocation (store a revocation time). (C) Keep today's behaviour and require sign-out of all sessions on revocation (no session registry exists).
**Recommendation.** A: smallest change, no new state, and deletion sticks. The account-status check runs first in every case.
**Outcome (2026-12-07).** Status: **Open, blocking only the role-gate change** (Phase 2). Owner: team (architecture), with the ADR 0014 amendment. Provenance of the recommendation: Engineering recommendation.

## Q13. Minimal permissions of the Authentik service account

**Context.** Disabling a user needs a permission the `ww-backend` role does not have (`app/authentik/blueprints/work-wheels.yaml:38-50`). Documentation points to `authentik_core.change_user`; whether it can be narrowed (object-level) and whether names changed in 2026.11 is **not empirically validated**. PR #96 (2026.11) is open.
**Recommendation.** Add only the permission needed to set `is_active`, verified on the Authentik version on `main` when implementing; no group-management permission (WW86-D01 makes groups informational for business roles).
**Outcome (2026-12-07).** Status: **Open, blocking only the Authentik call (T043).** Owner: Francisco, after PR #96 is merged or closed. Engineering recommendation.

## Q14. Last Client Manager protection

**Context.** Listed as open in report §9.
**Outcome (2026-12-07).** **Closed by the register, not re-asked.** Decision D-WW22-02, taken by the story author in WW-22: an operational organization (one that currently has at least one active CLIENT_MANAGER) never loses its last active CLIENT_MANAGER, by role change or deactivation: `409 LAST_CLIENT_MANAGER`, serialized per organization. Provenance: **Pending PO approval** (new rule, not in the Product Specification; XD-15). Applied in FR-018, FR-024. The report and the register differ here (open vs decided); the register prevails.

## Q15. Reuse of a deactivated person's e-mail

**Context.** `IDENTITY_EXISTS` refuses any e-mail that has an Authentik user, active or not, so a deactivated person cannot be re-invited with the same e-mail. Reactivation is out of scope (WW86-E08).
**Alternatives.** (A) Keep: no reuse; a returning person needs a new e-mail or a future reactivation story. (B) Allow re-invitation, creating a new identity (needs deleting or renaming the old Authentik user; loses the link to history).
**Recommendation.** A for the MVP.
**Outcome (2026-12-07).** Status: **Open, non-blocking.** Owner: PO (only if a real case appears). Engineering recommendation.

## Q16. Origin and update of profile data (name, e-mail) for the admin list

**Context.** No local table holds a person's name or e-mail; only invitations store an e-mail. Calling Authentik per row would be N+1 (report §7).
**Alternatives.** (A) Store `email` and `display_name` on the `account` row at provisioning from token claims, updated at sign-in when they differ; backfill e-mail from accepted invitations; seeded identities fill on their next sign-in. (B) One bulk Authentik user list per page, matched by UUID.
**Recommendation.** A: one query per page, no Authentik dependency for listing.
**Outcome (2026-12-07).** Status: **Open, blocking only the US1 list (T031).** Owner: Afonso (WW-85, provisioning and profile) with Francisco. Developer contract with WW-85.

## Q17. Concrete contracts and the shared lock order

**Context.** WW-86 needs operations from WW-30, WW-31, WW-87 and WW-88 (listed in `contracts/admin-accounts.md`) and the account row `FOR SHARE` in booking creation and trip start. XD-17 proposes the global order; no spec may claim it deadlock-free.
**Outcome (2026-12-07).** Lock order: **Engineering recommendation (XD-17)**, adopted here. Operation shapes: **Developer contract with the WW-30/31/87/88 owner, not agreed.** Status: **Open, blocking the bookings part of AC2 and WW86-D04.** Owner: Afonso (as WW-30 developer) and Francisco. WW-86 states needs, not signatures.

## Q18. WW-117 integration contract

**Context.** Listed as open in report §9.
**Outcome (2026-12-07).** **Closed by the register (XD-18), not open.** WW-117 RQ7/RQ10 define the panel and its permissions; WW-86 embeds it for ADMIN (platform view) without duplicating queries, endpoints or components (WW86-D05). The ADR 0008 amendment and AC5 rewording are WW-117's pending items, not WW-86's. The report and the register differ here; the register prevails.

## Q19. Approvals still needed before implementation

**Outcome (2026-12-07).** Status: **Open, blocking spec approval.**
- PO: WW86-D03, WW86-D04 (XD-15, XD-10), D-WW22-02 and its "operational organization" reading (XD-15), only-role refusal (WW-22 Q14), AC6 confirmation at refinement, AC4 wording; D-10 itself becomes official when PR #80 merges.
- Team (architecture): ADR 0014 amendment for WW86-D01 (text in `research.md` R2) and Q12.
- Developer contracts: WW-30/31/87/88 (Q17), WW-22 (shared policy and endpoint), WW-85 (provisioning, Q16).

## Independent review fixes (2026-12-07)

Coordinator decisions applied after the independent review of the consolidated specs. Earlier text above is kept as history; where it differs, this section and `spec.md` are current.

- **Q8 (WW-22 / WW-86 split).** Ownership is now fixed: WW-22 builds `MembershipPolicy` (with its full matrix test), the shared role-change service, the last-Client-Manager guard and the booking effects of removing `EMPLOYEE`; WW-86 builds the `account` table, the role gate and deactivation (which calls the guard), and `PUT /api/v1/admin/accounts/{subject}/roles`. That endpoint has its own route rule (ADMIN, FLEET_MANAGER); fleet managers use it. Body `{ "roles": [...] }`, response `{ subject, roles }`; refusal codes are the shared set defined in WW-22 `contracts/departments-api.md` (`403 TARGET_NOT_ALLOWED`, `404 MEMBER_NOT_FOUND`, `409 LAST_ROLE`, `409 LAST_CLIENT_MANAGER`, `409 ACCOUNT_DEACTIVATED`). The phrase "built once, by whichever story lands first" in the original Q8 text is superseded. Provenance: Developer contract with WW-22 (coordinator decision). Status: Decided; contract to confirm with the WW-22 owner.
- **WW86-D04 / FR-023 / T061.** Moved to WW-22 (DEC-10, Pending PO approval, XD-15c): only a client manager can remove `EMPLOYEE`, so no WW-86 role change cancels bookings or returns `ACTIVE_TRIP`.
- **Q9 and Q18 (platform health).** The browser cannot reach `/actuator/health` (`app/frontend/nginx.conf:16,29`; `app/compose.deploy.yml:27-28`). The health page shows the `platformHealth` field (`UP` / `DOWN` / `UNKNOWN`) that WW-117 adds to its metrics response for FLEET_MANAGER and ADMIN (WW86-D06). WW-86 alone places the panel in the admin area and owns that E2E check. Provenance: Developer contract with WW-117 (same author). Status: Decided; AC6 refinement note still for the PO.
- **Q10 (AC4 wording, FR-032).** Label: Reviewer decision, listed for PO confirmation (WW-153).
- **Q12 (ADMIN).** Automatic ADMIN provisioning from the group claim happens only on first provisioning (no `account` row yet). Revoking an ADMIN stays open as written in Q12.
- **Q7 (deactivation order).** The active-trip check is a plain read with no lock; safe because deactivation holds the account row `FOR UPDATE` and trip start takes it `FOR SHARE` (XD-17). research R3, plan.
- **RLS reads.** Three bounded, read-only system-scope reads for ADMIN/FLEET_MANAGER (account list, role-change target lookup, ADMIN `GET /api/v1/organizations`), listed identically in research R4 and WW-22 research R6. Open for the coordinator: the deactivation target's organization read (research R4 note).
- **Deactivated members.** `findBySubject` stays the authority lookup and returns nothing for them; management reads include them with their status (data-model).
- **Migration.** The `account` backfill runs with `SET LOCAL app.cross_organization = 'on'` and its FlywayUpgradeIT asserts non-zero rows.
- **Code citations** in spec and research re-checked against `origin/main` cf86b0f (`InvitationService.java` is 267 lines; earlier line numbers were wrong).
