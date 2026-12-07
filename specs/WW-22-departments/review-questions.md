> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-15 (D-WW22-02, DEC-09 ADR amendment, WW86-D04), XD-08 wording fix, Q14.

# Review questions: WW-22

Recommendations below are recommendations, not decisions. Nothing here is approved.

*(2026-12-07: the sentence above is the original introduction of the first draft, restored as history after the independent review. It no longer describes the current state: see the paragraph below and the Outcome blocks.)*

This file is history. The original questions and recommendations are kept as written. Each has an "Outcome (2026-12-07)" block from the review consolidation (review report of 2026-12-07 and the cross-cutting register, which wins for cross-cutting items). "Decided by reviewer" is not PO approval.

## Q1. Who may grant which role: WW-22 (client manager) versus WW-86 (platform admin)

**Context and source.** WW-22 AC2: the client manager sets an employee's "department and roles". WW-86 AC3: the platform admin changes roles; AC4: "Admin rights don't grant any fleet or business permission". ADR 0014: roles are separate, admin is never implied, and (Spec §3.2.7) cross-organization access is "never inherited from technical admin". Today only invitations have a grant policy (`InvitationService.java:194-229`): ADMIN invites FLEET_MANAGER and CLIENT_MANAGER; FLEET_MANAGER invites CLIENT_MANAGER and TECHNICIAN; CLIENT_MANAGER invites EMPLOYEE in his organization; nobody invites ADMIN (Authentik group only, `MembershipService.provisionAdmin`).

**Why it matters.** Blocks FR-006 and the AC2 test table; decides what WW-86 builds. Also: `ADMIN` has no tenant scope (`TenantContextFilter.java:61-93`), so if the admin changes client roles, the admin's membership queries need an explicit cross-organization path, which BR17 says only operator roles have.

**Alternatives.**
- **A. Mirror the invitation matrix.** Client manager grants and revokes `EMPLOYEE` in his organization only. Admin grants `CLIENT_MANAGER` (any client org) and `FLEET_MANAGER`; fleet manager grants `CLIENT_MANAGER` and `TECHNICIAN`. `ADMIN` is never granted in the app. One policy for invitations and changes. Downside: a client manager cannot name a co-manager.
- **B. Client manager manages all client roles of his organization** (`EMPLOYEE`, `CLIENT_MANAGER`). Admin handles operator roles and the first client manager. Downside: a manager can create managers; last-manager rule (Q7) becomes necessary.
- **C. All role changes by the admin (WW-86); WW-22 only sets the department.** Downside: contradicts WW-22 AC2 "and roles"; the admin must act inside client organizations, against "admin implies no business authority".

**Recommendation.** A, because it reuses the policy the PO already accepted for invitations, keeps one table to test, and keeps the admin out of client data apart from naming client managers. In all options: nobody may change their own roles, and `ADMIN` is never grantable through the app.

**Blocking?** Blocks implementation (AC2); the spec can proceed with the marker. **Who decides:** PO (who grants what), team (shared `RoleGrantPolicy` between WW-22 and WW-86).

**Outcome (2026-12-07).** Decision: alternative A. A client manager manages only `EMPLOYEE`, only in his own organization (D-WW22-01). Shared matrix with WW-86 (WW86-D02): ADMIN → FLEET_MANAGER, CLIENT_MANAGER; FLEET_MANAGER → CLIENT_MANAGER, TECHNICIAN; CLIENT_MANAGER → EMPLOYEE in own org; nobody assigns ADMIN through the product; no self-assignment; a role change never changes the tenant; roles outside the actor's authority stay untouched; ADMIN has no business permissions. One shared membership policy and service. Endpoints stay separate (see C5b outcome). Provenance: Reviewer decision (XD-15), confirmed by the story author. Evidence: FR-C3, FR-M2, ADR 0014, `InvitationService.authorize()`. Status: Decided by reviewer; it extends the PO-accepted invitation matrix to role changes, so it is listed for PO confirmation in the consolidated PO document, not blocking implementation.

## Q2. What "duplicate active membership" means, and DB constraint versus service check

**Context.** Jira AC4. The schema has no active/inactive state; PK `(subject, role)` already prevents duplicates (`V6`). "Active" will exist only after WW-86 deactivation (D-10, tier b).

**Why it matters.** FR-012 and the AC4 test oracle.

**Alternatives.**
- **A. DB constraint as the guard, declarative PUT (idempotent).** Duplicates impossible; a repeat returns 200. When WW-86 adds deactivation, it turns the PK into a partial unique index over active rows.
- **B. Service check plus 409 `MEMBERSHIP_EXISTS`.** Clear message, but a check-then-insert is racy unless backed by the constraint anyway.
- **C. Both: constraint plus a 409 when the request adds nothing.** Most explicit, more code, retries after a lost response become errors.

**Recommendation.** A. Engineering choice; the product question is only whether a repeat must be reported as an error (recommend no).

**Blocking?** Non-blocking for the spec; blocks the AC4 oracle wording. **Who decides:** team; PO only if a repeat must be an error.

**Outcome (2026-12-07).** Decision: alternative A. Keep PK `(subject, role)` as the guard; the `PUT` is declarative and idempotent (repeat → `200` with current state). The earlier note that WW-86 "turns the PK into a partial unique index over active rows" is withdrawn: WW-86 puts active/inactive on an `account` entity and keeps the PK. Provenance: Engineering recommendation. Evidence: V6; WW-86 review §3. Status: Engineering decision. Difference recorded: this file's original text assumed a future PK change; the review report says it is not needed.

## Q4. Which department is "the employee's department" when a person holds several roles

**Context.** Spec §3.1: "The Department–Membership association describes employee affiliation; other roles need not belong to an employee department." As built, every role row has its own `department_id`; nothing keeps them equal.

**Why it matters.** FR-010 and `bookingDepartmentOf` (WW-30 consumes it); WW-24 groups by it.

**Alternatives.** A: one department per person in the organization, written to all role rows (proposal, research R2). B: department only meaningful on the `EMPLOYEE` row; other rows keep whatever invitation set. C: separate `member` table (structural, touches WW-85 code).

**Recommendation.** A now, C later if more person-level fields appear. Product sub-question: may a person book without the `EMPLOYEE` role (for example a client manager)? If not, `bookingDepartmentOf` is empty for non-employees.

**Blocking?** Blocks the WW-30 contract and implementation. **Who decides:** PO (who may book), team (storage).

**Outcome (2026-12-07).** Decision: alternative A. One employee affiliation per person per organization, written to all of that person's membership rows in the organization; no `member` table. Only explicitly assigned roles grant permissions; booking is an `EMPLOYEE` permission (ADR 0014, no implied roles), so `bookingDepartmentOf` is empty for a subject without `EMPLOYEE`. Roles without employee activity need no artificial department. Provenance: Engineering recommendation (storage), meaning from Product Specification §3.1 and ADR 0014. Status: Resolved by source (who may book) and Engineering decision (storage).

## Q5. Ordering of a move and a concurrent booking

**Context.** BR19 says bookings made after the move use the new department; ADR 0003 locks the department row in booking.

**Alternatives.** A: booking reads membership `FOR SHARE`, placement `FOR UPDATE` (serialized, small cost). B: no extra lock, accept that a booking racing a move may use the old department.

**Recommendation.** A; agree with the WW-30 owner (Afonso). **Blocking?** Blocks implementation of the WW-30 side only. **Who decides:** engineering (WW-22 and WW-30 owners).

**Outcome (2026-12-07).** Decision: serialize through one stable lock per person, not through the membership rows alone (rows can be added or removed by a role change). Global order XD-17: transfer and role change lock `account → membership`; WW-30 booking creation takes `account` FOR SHARE, then `department`, then `vehicle`. A booking racing a transfer is attributed wholly to the old or the new department in commit order. No distributed lock. Provenance: Developer contract with WW-30 (Afonso Amorim as WW-30 developer) and WW-86 (owner of the `account` row), XD-17. Difference recorded: the original recommendation (booking reads membership FOR SHARE) is replaced by the `account` row lock from the register. Status: Open, blocking for implementation of the transfer lock until WW-86's `account` table exists and WW-30 accepts the order.

## Q6. BR19 transfer test before booking exists

**Context.** Jira asks for "BR19 transfer test with a booking fixture". `main` has no booking module or table. WW-30 is To Do and blocked by WW-105, WW-23, WW-29.

**Alternatives.**
- **A. Wait for WW-30 and test against its real table** (fixture rows written through WW-30's repository, like the RESERVED fixture precedent). Real, but AC3 cannot be accepted until WW-30 merges.
- **B. Test-only booking table** in a test migration location mirroring the contract. Runs now, but tests a copy of the contract, not WW-30; risk of false confidence.
- **C. Move the AC3 integration test into WW-30** (tagged `@REQ_WW-22`) and keep only the rule test here.

**Recommendation.** A, with the rule-level unit test now; record WW-22 as dependent on WW-30 for AC3 acceptance. Add a Jira link WW-22 "is blocked by" WW-30 for AC3 (missing today).

**Blocking?** Blocks AC3 acceptance, not the spec. **Who decides:** PO (can WW-22 close with AC3 pending?), QA.

**Outcome (2026-12-07).** Decision: alternative A. WW-22 tests the affiliation rule (unit, TDD) and that a placement touches no booking; the BR19 integration test runs against the real WW-30 implementation. No test-only booking table. WW-22 may be implemented before WW-30 but AC3 is not declared verified before that integration evidence exists. Provenance: Reviewer decision (XD-08 for the rule). Status: Decided; AC3 acceptance blocked by WW-30 (owner: WW-30 developer). Whether WW-22 may close with AC3 pending is a PO acceptance question (PO role of Afonso Amorim).

## Q7. Removing or demoting the last client manager

**Context.** Not covered by any source. With Q1-B, or a manager editing his own roles, an organization can lose its only manager.

**Alternatives.** A: refuse (409 `LAST_CLIENT_MANAGER`). B: allow; the fleet manager or admin re-invites. C: forbid any change to one's own roles (covers the common case only).

**Recommendation.** C plus A. **Blocking?** Non-blocking for the ACs; blocks the edge case. **Who decides:** PO.

**Outcome (2026-12-07).** Decision: D-WW22-02. An organization that has an active client manager can never lose its last one, by role change (WW-22, WW-86) or deactivation (WW-86); `409 LAST_CLIENT_MANAGER`, no partial effect, serialized (`account → organization`, XD-17). An admin or fleet manager names another client manager first. Self-change is already excluded by D-WW22-01. Provenance: Reviewer decision, new rule not in the Product Specification → Pending PO approval (XD-15). Status: Decided by reviewer, pending PO approval; not an open question.

## Q8. Which identity fields the member list shows

**Context.** `membership` holds only the subject; e-mail is in `invitation.accepted_subject` rows for invited users; names are only in Authentik. Seed personas have no invitation row.

**Alternatives.** A: subject plus e-mail from the accepted invitation, else null. B: look up Authentik per member (network call per list, couples to `AuthentikClient`, touched by PR #96). C: store name and e-mail on the membership at sign-in (changes WW-85 code).

**Recommendation.** A for now (data minimization; no change to WW-85). **Blocking?** Blocks the UI list usability, not the API. **Who decides:** team; PO if names are required.

**Outcome (2026-12-07).** Decision: show name and e-mail; the OIDC subject is the identifier, never the main visible label. Reuse the profile data that WW-86/WW-85 keep on the local account (captured at provisioning), not a per-member Authentik call and not a copy per membership row. Provenance: Developer contract with WW-86 (account/profile) and WW-85 (capture at sign-in). Difference recorded: original recommendation A (e-mail from the invitation only) is replaced. Status: Open, non-blocking for the API; blocks the members list UI until the profile source exists.

## Q9. 404 or 403 for another organization's id

**Context.** ADR 0016 does not state a status; its addendum only records a no-existence-leak test with 404 bodies. The vehicle contract (H14) and WW-30's description say 404; WW-85 AC says "refused without revealing that they exist". The provisioning path answers 403 for another organization's department (`InvitationService.java:221-224`).

**Recommendation.** 404 with a not-found code, same body as a missing id; 403 only for a missing role. Consider aligning the invitation path later (not in this story). **Blocking?** Non-blocking. **Who decides:** team.

**Outcome (2026-12-07).** Decision: `404` for unknown or other-organization resources (same body), `403` only for a missing role. Provenance: Engineering recommendation (XD-14). Status: Engineering decision. Aligning the invitation path (403 today) is not part of this story.

## Q10. Row-level security on `department` and `membership`

**Context.** BR17 and ADR 0016 require the safety net on tenant-owned tables; V7 covers only vehicles. Enabling it on `department` breaks scope-less reads (research R6). Membership is read during authentication, before a scope exists, and `ADMIN` rows have no organization.

**Alternatives.** A: RLS on `department` now, identity lookups under system scope; membership later. B: both now, with all identity lookups under system scope. C: none; rely on explicit filters (contradicts ADR 0016 "relying only on the explicit filter" rejected).

**Recommendation.** B if the team accepts the system-scope wrapping in the identity path; else A. **Blocking?** Blocks implementation. **Who decides:** engineering, with the WW-85 owner (shared code).

**Outcome (2026-12-07).** Decision: alternative B, extended. RLS (ENABLE + FORCE + tenant policy, as V7) on `organization`, `department`, `membership` and `invitation`, coordinated by WW-22; WW-23 and WW-24 consume it. Reuse `TenantContext` and `TenantTransactionManager`; the scope is set before the transaction starts. `TenantContext.system(...)` is never a substitute for authorization; identity lookups that run before the tenant is known are bounded, justified one by one and transactional. A person with an operator role and `CLIENT_MANAGER` stays limited to his client organization for client-manager operations (explicit filter). Tests use real PostgreSQL with an app user without BYPASSRLS. Provenance: Official requirement (BR17, ADR 0016) for the safety net; Engineering recommendation for the shape (XD-16). Status: Engineering decision; Developer contract with WW-85 (shared identity code), not blocking the spec.

## Q11. Department name rules

Existing constraint is case-sensitive, 120 characters. Recommend case-insensitive uniqueness, trimmed. Non-blocking. PO/team.

**Outcome (2026-12-07).** Decision: trim, 1–120 characters, unique per organization ignoring case. Provenance: Engineering recommendation. Status: Engineering decision.

## Q12. Operator read access to client departments

BR17 allows operator roles to cross organizations; no AC asks for it. WW-13 (organization creation) may want it. Recommend: not in WW-22. Non-blocking. PO.

**Outcome (2026-12-07).** Decision: no operator query or management of client departments in this story. Provenance: Reviewer decision. Status: Decided; can be added by a later story if WW-13 needs it.

## Q13. Validation error status for the new routes

ADR 0016 addendum: validation failures are `422 VALIDATION_FAILED`; the provisioning handler returns `400 INVALID_REQUEST` (`ProvisioningExceptionHandler.java:41-49`). Recommend 422 for new routes, per the ADR. Non-blocking. Team.

**Outcome (2026-12-07).** Decision: `422 VALIDATION_FAILED` for the new routes. Provenance: Official requirement (ADR 0016 addendum), XD-14. Status: Resolved by source.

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

**Outcome (2026-12-07) for the inconsistencies.**

1. and 2. Old US02 / WW-37 text ("one current role", "a single role", "quota usage is recalculated"): keep the Jira AC and BR19 as written; propose a wording fix of WW-37 and the repo US02 to the PO, together with Appendix B historical item 7 ("Quota transfer on a department change per BR19"), which contradicts the BR19 catalogue and §3.1. Provenance: Pending PO approval (XD-08). Status: Decided by reviewer, pending PO approval; not blocking.
3. Jira comment about API paths: informational; no action in the spec.
4. ADR 0007/0009 "the user's department": read as the booking's stored department (BR19 prevails). Provenance: Official requirement (BR19). Status: Resolved by source; an ADR wording note is for the team, not this story.
5. WW-86 lists BR19: BR19 transfer semantics stay with WW-22 (rule) and WW-30 (storage); WW-86 only must not break them. Status: Resolved (XD-08).
6. Missing RLS on organization tables: WW-22 coordinates the extension (Q10 outcome, XD-16). Status: Engineering decision.
7. 404 vs 403: Q9 outcome (XD-14). Status: Engineering decision.
8. "Active" membership: active/inactive is on WW-86's `account`; the PK stays (Q2 outcome).
9. One client organization per account not enforced in the database: unchanged; placement never changes the organization (DEC-07). Residual risk stays recorded in ADR 0016.
10. Missing Jira links (WW-85, WW-86, WW-30): to be added by the story author; never edited by agents. Status: Open, non-blocking, owner story author.
11. 422 vs 400: Q13 outcome.
12. Department on every role row: one affiliation per person, written to all rows; non-employee roles need no artificial department (Q4 outcome).
13. CONTRIBUTING.md ADR count: outside this story.
14. (new) Role resolution: `ProvisionedJwtConverter.authorities` intersects the Authentik claims with local memberships, and `ProvisionedSessionFilter` reuses the session's original claims. Removing a role takes effect on the next request; adding one does not. FR-008 therefore depends on XD-15 (local memberships as the role authority), which needs an ADR 0014/0018 amendment or a new ADR and coordination with WW-85 and WW-86. Status: Decided by reviewer (WW86-D01 = XD-15); ADR change pending team approval; blocking for the "added role works on the next request" part of AC2.
15. (new) WW-22 and WW-86 drafts proposed incompatible role policies and WW-86 accepted `departmentId` on its role endpoint: resolved by the shared policy (Q1 outcome) and by WW-86 not changing departments (C5b outcome).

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

**Outcome (2026-12-07) for the cross-story notes.**

- C3: replaced by the register's global lock order XD-17: `account → membership → organization → department → ticket → booking → trip → vehicle → hub`. WW-22: transfer and role change `account → membership`; last-Client-Manager check `account → organization`. Provenance: Engineering recommendation; Developer contract with WW-30/31/87/88 owners and WW-86. Status: Open as a contract, blocking the transfer-lock implementation until WW-86's `account` table exists. No spec claims deadlock freedom.
- C5: resolved by D-WW22-01 = WW86-D02 (Q1 outcome). Provenance: Reviewer decision (XD-15).
- C5b: decision changed from the original recommendation. Two external endpoints, one shared policy and service: `PUT /api/v1/memberships/{subject}` (WW-22, organization management: `EMPLOYEE` and department) and `PUT /api/v1/admin/accounts/{subject}/roles` (WW-86, platform administration: roles only, no `departmentId`), plus the existing `POST /api/v1/invitations`. Each modifies only the roles the actor may manage. Provenance: Reviewer decision (review report §7). Status: Developer contract with WW-86.
- C6: WW-22 owns the RLS extension to `organization`, `department`, `membership`, `invitation` (XD-16). Status: Engineering decision; WW-23 and WW-24 consume.
- C7: WW-22's item (booking stores `department_id` at acceptance, never changes it) stays, with the lock changed: booking takes `account` FOR SHARE, not membership (XD-17). Snapshot contents are XD-09 (WW-30 owner). Status: Developer contract with WW-30 (Afonso Amorim as WW-30 developer).
- C9: resolved by XD-14 (Q9 and Q13 outcomes).

## Q14. Removing an employee's only role (new, 2026-12-07)

**Context.** With D-WW22-01 a client manager can remove `EMPLOYEE`. If that is the person's only role in the organization, no membership row remains: the person loses all access and their organization link, which looks like deactivation but without WW-86's rules (D-10 cancellation, preserved history). The review report asks not to confuse role removal, transfer and deactivation.

**Alternatives.** A: refuse (`409`, code to be agreed with WW-86) and point to WW-86 deactivation. B: allow; the person becomes an identity without organization and can be re-invited; future bookings follow WW86-D04.

**Recommendation.** A, so leaving an organization always goes through one audited path (WW-86).

**Outcome (2026-12-07).** Provenance: Pending PO approval (new behaviour). Until decided, the contract refuses it (alternative A) and records it as provisional. Status: Open, non-blocking for the other ACs; owner PO (Afonso Amorim, PO role), with WW-86.

## Differences between the review report and the register (2026-12-07)

- Lock order: the report recommends "a common, stable lock on the account or affiliation"; the register fixes it as `account → membership` and `account → organization` (XD-17). The register is followed.
- Last Client Manager: the report calls it "confirmed by the user"; the register labels it Pending PO approval (XD-15). The spec uses Pending PO approval.
- Role-removal effects on bookings (WW86-D04, XD-10) are not in the WW-22 report; they apply here because the role-change service is shared. Recorded as Pending PO approval (DEC-10).

## Independent review fixes (2026-12-07)

Coordinator decisions applied after the independent review of the consolidated specs. Text above is kept as history; where it differs, this section and `spec.md` are current.

- **Q1, C5b (fleet managers).** Fleet managers and admins change roles only through WW-86's `PUT /api/v1/admin/accounts/{subject}/roles`, which has its own route rule (ADMIN, FLEET_MANAGER); `MembershipPolicy` enforces the matrix. FR-017 and plan updated.
- **Ownership (Q1, Q7, C5).** WW-22 builds `MembershipPolicy` and owns its full matrix test, the shared role-change service, the last-Client-Manager guard and the booking effects of removing `EMPLOYEE`. WW-86 builds the `account` table, the role gate and deactivation (which calls the guard). WW-22 depends on the `account` table. The same paragraph is in both specs. Provenance: Developer contract with WW-86 (coordinator decision).
- **Shared refusal codes.** Written once in `contracts/departments-api.md`: `403 TARGET_NOT_ALLOWED` for any policy refusal including self-target (was `403 ACCESS_DENIED` in this file's earlier text), `404 MEMBER_NOT_FOUND`, `409 LAST_ROLE`, `409 LAST_CLIENT_MANAGER`, `409 ACCOUNT_DEACTIVATED`. WW-86 cites it.
- **Q7 (DEC-08).** "Operational organization" = an organization with at least one active `CLIENT_MANAGER`; PO to confirm this reading.
- **DEC-10 (role removal and bookings).** Owned by WW-22 only. Removing `EMPLOYEE` cancels bookings not yet started, future and in the open start window (same set as deactivation); a trip in progress gives `409 ACTIVE_TRIP`. Provenance: Pending PO approval (XD-15c).
- **Q8 (deactivated members).** Shown in the member list as "Deactivated", read-only, memberships kept (DEC-19); changes refused with `409 ACCOUNT_DEACTIVATED`.
- **Q9 (XD-14).** An unknown or foreign id is `404` whether in the path or the body; `departmentId` → `404 DEPARTMENT_NOT_FOUND` stays.
- **Q10 (RLS).** Three bounded, read-only system-scope admin reads (WW-86 account list, ADMIN/FLEET_MANAGER role-change target lookup, ADMIN `GET /api/v1/organizations`), listed in research R6 identically to WW-86 research R4 and added to the T006 regression IT. Any backfilling migration sets `SET LOCAL app.cross_organization = 'on'` and asserts non-zero results.
- **Department quota (new).** A new department gets quota = F through WW-23's initial-quota rule, under an organization `FOR SHARE` lock (DEC-20, FR-022, T013a). Department creation depends on WW-23's migration. Provenance: Developer contract with WW-23.
- **Integration order.** WW-86 account migration → WW-22 (policy, service, guard, department quota after WW-23) → WW-86 endpoints and deactivation (plan.md).
