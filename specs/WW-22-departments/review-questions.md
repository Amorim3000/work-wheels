> Status: Draft for review, not approved. Prepared 2026-12-07.

# Review questions: WW-22

Recommendations below are recommendations, not decisions. Nothing here is approved.

## Q1. Who may grant which role: WW-22 (client manager) versus WW-86 (platform admin)

**Context and source.** WW-22 AC2: the client manager sets an employee's "department and roles". WW-86 AC3: the platform admin changes roles; AC4: "Admin rights don't grant any fleet or business permission". ADR 0014: roles are separate, admin is never implied, and (Spec §3.2.7) cross-organization access is "never inherited from technical admin". Today only invitations have a grant policy (`InvitationService.java:194-229`): ADMIN invites FLEET_MANAGER and CLIENT_MANAGER; FLEET_MANAGER invites CLIENT_MANAGER and TECHNICIAN; CLIENT_MANAGER invites EMPLOYEE in his organization; nobody invites ADMIN (Authentik group only, `MembershipService.provisionAdmin`).

**Why it matters.** Blocks FR-006 and the AC2 test table; decides what WW-86 builds. Also: `ADMIN` has no tenant scope (`TenantContextFilter.java:61-93`), so if the admin changes client roles, the admin's membership queries need an explicit cross-organization path, which BR17 says only operator roles have.

**Alternatives.**
- **A. Mirror the invitation matrix.** Client manager grants and revokes `EMPLOYEE` in his organization only. Admin grants `CLIENT_MANAGER` (any client org) and `FLEET_MANAGER`; fleet manager grants `CLIENT_MANAGER` and `TECHNICIAN`. `ADMIN` is never granted in the app. One policy for invitations and changes. Downside: a client manager cannot name a co-manager.
- **B. Client manager manages all client roles of his organization** (`EMPLOYEE`, `CLIENT_MANAGER`). Admin handles operator roles and the first client manager. Downside: a manager can create managers; last-manager rule (Q7) becomes necessary.
- **C. All role changes by the admin (WW-86); WW-22 only sets the department.** Downside: contradicts WW-22 AC2 "and roles"; the admin must act inside client organizations, against "admin implies no business authority".

**Recommendation.** A, because it reuses the policy the PO already accepted for invitations, keeps one table to test, and keeps the admin out of client data apart from naming client managers. In all options: nobody may change their own roles, and `ADMIN` is never grantable through the app.

**Blocking?** Blocks implementation (AC2); the spec can proceed with the marker. **Who decides:** PO (who grants what), team (shared `RoleGrantPolicy` between WW-22 and WW-86).

## Q2. What "duplicate active membership" means, and DB constraint versus service check

**Context.** Jira AC4. The schema has no active/inactive state; PK `(subject, role)` already prevents duplicates (`V6`). "Active" will exist only after WW-86 deactivation (D-10, tier b).

**Why it matters.** FR-012 and the AC4 test oracle.

**Alternatives.**
- **A. DB constraint as the guard, declarative PUT (idempotent).** Duplicates impossible; a repeat returns 200. When WW-86 adds deactivation, it turns the PK into a partial unique index over active rows.
- **B. Service check plus 409 `MEMBERSHIP_EXISTS`.** Clear message, but a check-then-insert is racy unless backed by the constraint anyway.
- **C. Both: constraint plus a 409 when the request adds nothing.** Most explicit, more code, retries after a lost response become errors.

**Recommendation.** A. Engineering choice; the product question is only whether a repeat must be reported as an error (recommend no).

**Blocking?** Non-blocking for the spec; blocks the AC4 oracle wording. **Who decides:** team; PO only if a repeat must be an error.

## Q4. Which department is "the employee's department" when a person holds several roles

**Context.** Spec §3.1: "The Department–Membership association describes employee affiliation; other roles need not belong to an employee department." As built, every role row has its own `department_id`; nothing keeps them equal.

**Why it matters.** FR-010 and `bookingDepartmentOf` (WW-30 consumes it); WW-24 groups by it.

**Alternatives.** A: one department per person in the organization, written to all role rows (proposal, research R2). B: department only meaningful on the `EMPLOYEE` row; other rows keep whatever invitation set. C: separate `member` table (structural, touches WW-85 code).

**Recommendation.** A now, C later if more person-level fields appear. Product sub-question: may a person book without the `EMPLOYEE` role (for example a client manager)? If not, `bookingDepartmentOf` is empty for non-employees.

**Blocking?** Blocks the WW-30 contract and implementation. **Who decides:** PO (who may book), team (storage).

## Q5. Ordering of a move and a concurrent booking

**Context.** BR19 says bookings made after the move use the new department; ADR 0003 locks the department row in booking.

**Alternatives.** A: booking reads membership `FOR SHARE`, placement `FOR UPDATE` (serialized, small cost). B: no extra lock, accept that a booking racing a move may use the old department.

**Recommendation.** A; agree with the WW-30 owner (Afonso). **Blocking?** Blocks implementation of the WW-30 side only. **Who decides:** engineering (WW-22 and WW-30 owners).

## Q6. BR19 transfer test before booking exists

**Context.** Jira asks for "BR19 transfer test with a booking fixture". `main` has no booking module or table. WW-30 is To Do and blocked by WW-105, WW-23, WW-29.

**Alternatives.**
- **A. Wait for WW-30 and test against its real table** (fixture rows written through WW-30's repository, like the RESERVED fixture precedent). Real, but AC3 cannot be accepted until WW-30 merges.
- **B. Test-only booking table** in a test migration location mirroring the contract. Runs now, but tests a copy of the contract, not WW-30; risk of false confidence.
- **C. Move the AC3 integration test into WW-30** (tagged `@REQ_WW-22`) and keep only the rule test here.

**Recommendation.** A, with the rule-level unit test now; record WW-22 as dependent on WW-30 for AC3 acceptance. Add a Jira link WW-22 "is blocked by" WW-30 for AC3 (missing today).

**Blocking?** Blocks AC3 acceptance, not the spec. **Who decides:** PO (can WW-22 close with AC3 pending?), QA.

## Q7. Removing or demoting the last client manager

**Context.** Not covered by any source. With Q1-B, or a manager editing his own roles, an organization can lose its only manager.

**Alternatives.** A: refuse (409 `LAST_CLIENT_MANAGER`). B: allow; the fleet manager or admin re-invites. C: forbid any change to one's own roles (covers the common case only).

**Recommendation.** C plus A. **Blocking?** Non-blocking for the ACs; blocks the edge case. **Who decides:** PO.

## Q8. Which identity fields the member list shows

**Context.** `membership` holds only the subject; e-mail is in `invitation.accepted_subject` rows for invited users; names are only in Authentik. Seed personas have no invitation row.

**Alternatives.** A: subject plus e-mail from the accepted invitation, else null. B: look up Authentik per member (network call per list, couples to `AuthentikClient`, touched by PR #96). C: store name and e-mail on the membership at sign-in (changes WW-85 code).

**Recommendation.** A for now (data minimization; no change to WW-85). **Blocking?** Blocks the UI list usability, not the API. **Who decides:** team; PO if names are required.

## Q9. 404 or 403 for another organization's id

**Context.** ADR 0016 does not state a status; its addendum only records a no-existence-leak test with 404 bodies. The vehicle contract (H14) and WW-30's description say 404; WW-85 AC says "refused without revealing that they exist". The provisioning path answers 403 for another organization's department (`InvitationService.java:221-224`).

**Recommendation.** 404 with a not-found code, same body as a missing id; 403 only for a missing role. Consider aligning the invitation path later (not in this story). **Blocking?** Non-blocking. **Who decides:** team.

## Q10. Row-level security on `department` and `membership`

**Context.** BR17 and ADR 0016 require the safety net on tenant-owned tables; V7 covers only vehicles. Enabling it on `department` breaks scope-less reads (research R6). Membership is read during authentication, before a scope exists, and `ADMIN` rows have no organization.

**Alternatives.** A: RLS on `department` now, identity lookups under system scope; membership later. B: both now, with all identity lookups under system scope. C: none; rely on explicit filters (contradicts ADR 0016 "relying only on the explicit filter" rejected).

**Recommendation.** B if the team accepts the system-scope wrapping in the identity path; else A. **Blocking?** Blocks implementation. **Who decides:** engineering, with the WW-85 owner (shared code).

## Q11. Department name rules

Existing constraint is case-sensitive, 120 characters. Recommend case-insensitive uniqueness, trimmed. Non-blocking. PO/team.

## Q12. Operator read access to client departments

BR17 allows operator roles to cross organizations; no AC asks for it. WW-13 (organization creation) may want it. Recommend: not in WW-22. Non-blocking. PO.

## Q13. Validation error status for the new routes

ADR 0016 addendum: validation failures are `422 VALIDATION_FAILED`; the provisioning handler returns `400 INVALID_REQUEST` (`ProvisioningExceptionHandler.java:41-49`). Recommend 422 for new routes, per the ADR. Non-blocking. Team.

## Inconsistencies found (reported, not resolved)

1. Repo `doc/content/requirements/user-stories/us02.md` AC2 "one current role" and WW-37 case 1 "a single role" versus Jira AC2 "roles", V6 multi-role and ADR 0014.
2. Repo US02 AC3 "quota usage is recalculated for the old and new departments" versus BR19 and Jira AC3 (existing bookings stay with the old department). WW-37 case 2 "updated consistently" is ambiguous.
3. WW-22's only Jira comment (29 Nov) says the membership API paths in the description were corrected, but the description has no API paths.
4. ADR 0007/0009 attribute charges to "the user's department"; BR19 and Spec §3.1 attribute to the booking's original department. Read together, the booking department wins; ADR text should say so.
5. WW-86 lists BR19 among its requirements, while the ownership matrix gives BR19 transfer semantics to WW-22.
6. BR17 requires a safety net on tenant-owned data, but `department`, `membership`, `invitation` and `organization` have no row-level security (V7 covers vehicles only).
7. ADR 0016 does not define 404 versus 403; code is inconsistent (vehicles 404, invitations 403 for a foreign department).
8. "Duplicate active membership" assumes an active state that the schema does not have (comes with WW-86).
9. ADR 0016 amendment: one client organization per account is not enforced in the database (residual risk recorded there; WW-22 placement must keep it).
10. WW-22 has no Jira links to WW-85/WW-86 ("builds on") nor to WW-30 (needed for the BR19 test).
11. Validation status: ADR 0016 addendum (422 `VALIDATION_FAILED`) versus provisioning handler (400 `INVALID_REQUEST`).
12. Spec §3.1 says other roles need not belong to an employee department, but every membership row carries a department and invitations always set one (`InvitationService` targets).
13. CONTRIBUTING.md says "the seven approved ADRs"; the index has ADR 0001-0018.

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
- C6: **Row-level security for `organization`, `department` and `membership`.** WW-22 Q10, WW-23 RQ-15 and WW-24 I-5 each found that these tables have no RLS (V7 covers only vehicle tables). Recommendation: WW-22 owns it, together with the system-scope refactor of identity lookups (WW-22 research R6), so that WW-23 and WW-24 consume it and do not each add policies.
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
- C5b: **Two endpoints for one function.** WW-22 proposes `PUT /api/v1/memberships/{subject}` with `roles[]`, and WW-86 proposes `PUT /api/v1/admin/accounts/{subject}/roles`. Besides the policy in C5, decide whether there is one endpoint with role-based authorization or two, and which story owns it. Recommendation: one membership endpoint owned by WW-22, with WW-86 adding the admin's authorization rules to it.
