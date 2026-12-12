> Status: Draft — review consolidated 2026-12-07, team answers incorporated 2026-12-11; not approved. Pending: human approval of this spec and its plan (QA Manual §2.3), XD-15 (D-WW22-02 last Client Manager; local memberships as role authority, ADR amendment), XD-15c (role-removal effects on bookings, DEC-10), XD-08 (Appendix B item 7 / WW-37 wording fix), Q14 (removing an employee's only role), XD-16 and XD-17 developer contracts (WW-85, WW-86, WW-30), developer contract with WW-23 (initial department quota).

# Feature Specification: WW-22 — Manage departments and employees

**Feature Branch**: `WW-22-departments`

**Created**: 2026-12-07

**Status**: Draft — review consolidated 2026-12-07; not approved

**Input**: Jira [WW-22](https://work-wheels-tqs.atlassian.net/browse/WW-22) (US02, read 2026-12-07, last updated 2026-11-29), umbrella Xray Test [WW-37](https://work-wheels-tqs.atlassian.net/browse/WW-37), Product Specification (Google Doc, revision 2026-11-30) §2.4 FR-C3/FR-M2, §2.6 UC9/UC11, §3.1 (Figure 3.1b text), §3.2.3 BR19, §3.2.7 BR17, Appendix B; ADR 0002, 0003, 0007, 0009, 0014, 0016; review report of 2026-12-07 and the cross-cutting decision register (XD-08, XD-10, XD-14, XD-15, XD-16, XD-17, XD-20).

## Summary

Client managers create departments in their own organization, place each employee in a department and manage the employee role. Moving an employee between departments never rewrites history: bookings made before the move keep the department they were made under, for quota and for charges; bookings made after the move use the new department (BR19). Memberships stay keyed by the immutable OIDC subject (`sub`). Another organization's managers can neither see nor change any of this, even when they know the ids.

What exists today (checked in code, `origin/main` @ cf86b0f): departments, memberships with several roles per subject, invitations and a default department per organization (V8 `default_department`). There is no way to create a department or to change a membership after provisioning. See [plan.md](plan.md) for the code references.

## Decisions

Each decision carries exactly one provenance label (see the cross-cutting register): Official requirement, PO decision, Reviewer decision, Engineering recommendation, Pending PO approval, or Developer contract with a named story. Questions and their full history are in [review-questions.md](review-questions.md).

| Id | Decision | Provenance | Source |
| --- | --- | --- | --- |
| DEC-01 | Membership is keyed by the immutable OIDC subject; credentials stay at the identity provider. | Official requirement | Product Specification §3.1; ADR 0014 |
| DEC-02 | Roles are explicitly assigned and separate; one person may hold several roles; no role implies another; `ADMIN` implies no business authority. | Official requirement | ADR 0014; Product Specification §3.1, §3.2.7 |
| DEC-03 | An account belongs to at most one client organization; several roles on that account stay allowed. | Official requirement | ADR 0016 amendment 2026-11-27 (PR #67) |
| DEC-04 | BR19: a booking keeps the department stored at its acceptance, for quota and charges; a transfer never deletes, cancels or re-attributes existing bookings; new bookings use the current affiliation. No transfer-history table. | Official requirement (XD-08) | BR19; Product Specification §3.1 |
| DEC-05 | Appendix B historical item 7 ("Quota transfer on a department change per BR19") and the old US02 / WW-37 text ("quota usage is recalculated") contradict the BR19 catalogue. The catalogue prevails; a wording fix of the Google Doc and WW-37 is proposed. | Pending PO approval (XD-08) | BR19 vs Appendix B item 7, repo `us02.md` AC3, WW-37 case 2 |
| DEC-06 | Only operator roles cross organizations; tenant data is read and written only within the caller's organization; three layers: role check, explicit `organization_id` filter, PostgreSQL RLS. | Official requirement (XD-16) | BR17; ADR 0002, 0016 |
| DEC-07 | **D-WW22-01**: a client manager manages only the `EMPLOYEE` role, only in his own organization. He never assigns or removes `CLIENT_MANAGER`, `FLEET_MANAGER`, `TECHNICIAN` or `ADMIN`. Roles outside the actor's authority stay untouched. No self-assignment. A role change never changes the identity's organization. One shared membership policy and service with WW-86 (same matrix as invitations: ADMIN → FLEET_MANAGER, CLIENT_MANAGER; FLEET_MANAGER → CLIENT_MANAGER, TECHNICIAN; CLIENT_MANAGER → EMPLOYEE in own org; nobody assigns ADMIN through the product). | Reviewer decision (XD-15, = WW86-D02) | FR-C3, FR-M2; ADR 0014; `InvitationService.authorize()` matrix |
| DEC-08 | **D-WW22-02**: an organization that has an active `CLIENT_MANAGER` can never lose its last one, whether by a role change (WW-22, WW-86) or by account deactivation (WW-86). Refused with `409 LAST_CLIENT_MANAGER`, no partial change, serialized against concurrent operations. A new rule not in the Product Specification. "Operational organization" = an organization that has at least one active `CLIENT_MANAGER` (a new organization with none stays valid); PO to confirm this reading. | Pending PO approval (XD-15) | Decided by the story author in review; not in the Product Specification |
| DEC-09 | Local memberships are the authority for business roles, evaluated on every request for BFF sessions and bearer tokens; Authentik keeps identity, credentials and tokens; `ADMIN` keeps its separate assignment through the Authentik group plus the local account state. Needs an ADR 0014/0018 amendment or a new ADR, coordinated with WW-85 and WW-86. | Reviewer decision (XD-15, = WW86-D01); the ADR amendment itself needs team approval | Code today: `ProvisionedJwtConverter.authorities` returns claimed roles ∩ local memberships, so a role added locally has no effect until the claims also carry it |
| DEC-10 | Removing `EMPLOYEE` cancels the person's bookings not yet started, both future ones and those in their open start window without a trip (the same set as deactivation), free of charge, releasing quota; if a trip is in progress the removal is refused with `409 ACTIVE_TRIP` and nothing changes. Owned by WW-22 only: `EMPLOYEE` is the only role whose removal touches bookings, and under the matrix only a client manager can remove it (ADMIN and FLEET_MANAGER never can). | Pending PO approval (XD-15c) | Coordinator decision 2026-12-07 (moved from WW86-D04); D-10, WW86-D03 for the cancelled set |
| DEC-11 | One employee affiliation (department) per person per organization: every membership row of that subject in the organization carries the same `department_id`. Only explicitly assigned roles grant permissions; booking is an `EMPLOYEE` permission, so the department for a new booking is the affiliation of a subject holding `EMPLOYEE`. Roles without employee activity need no artificial department. | Engineering recommendation (meaning taken from Product Specification §3.1 and ADR 0014) | §3.1 "Department–Membership association describes employee affiliation" |
| DEC-12 | Keep PK `(subject, role)` as the duplicate guard; placement is idempotent (a repeat returns `200` with the current state). WW-86's `account` entity carries active/inactive and does not require replacing the PK by a partial index. | Engineering recommendation | V6; WW-86 review §3 |
| DEC-13 | HTTP: 401 unauthenticated; 403 role lacks permission; 404 unknown **or** outside the caller's organization (same body), whether the id is in the path or in the body (e.g. `departmentId` → `404 DEPARTMENT_NOT_FOUND`); 409 state-dependent refusal (`DEPARTMENT_EXISTS`, `LAST_CLIENT_MANAGER`); 422 `VALIDATION_FAILED` only; idempotent repeat 200. RFC 9457 Problem Details with stable `code`. | Engineering recommendation (XD-14), on top of ADR 0016 (422 `VALIDATION_FAILED`, Problem Details) | ADR 0016; register XD-14 |
| DEC-14 | Department names: trimmed, 1–120 characters, unique per organization ignoring case. | Engineering recommendation | V3 column limit; review Q11 |
| DEC-15 | No operator (fleet manager, technician) query or management of client departments in this story. | Reviewer decision | Review Q12; no AC asks for it |
| DEC-16 | Member list shows name and e-mail, not the OIDC subject, as the visible identifier; the profile data come from the account/profile data shared with WW-86, not from a per-member call to Authentik. | Developer contract with WW-86 (and WW-85 for profile capture) | Review Q8; WW-86 review §3 |
| DEC-17 | Lock order (proposal, XD-17): transfer / role change: `account → membership`; last-Client-Manager check: `account → organization` (serializes the check per organization). Booking creation (WW-30) takes `account` FOR SHARE first, so a booking racing a transfer is attributed wholly to the old or wholly to the new department. Deadlock freedom is not proven; concurrency tests prove it per operation. | Developer contract with WW-30 (Afonso Amorim, in his WW-30 developer role) and WW-86 (XD-17) | ADR 0003; register XD-17 |
| DEC-19 | Deactivated members (WW-86) stay in the member list, marked "Deactivated", read-only; their memberships are kept. The shared role-change service refuses any change to them with `409 ACCOUNT_DEACTIVATED`. | Developer contract with WW-86 (coordinator decision 2026-12-07) | WW-86 data-model (`findBySubject` is the authority lookup only) |
| DEC-20 | A new department gets quota = F (the organization's allocated vehicles) through WW-23's initial-quota rule, in the creation transaction: lock the organization row `FOR SHARE`, read F under it, insert. Department creation therefore depends on WW-23's migration (`department.quota NOT NULL`). | Developer contract with WW-23 (coordinator decision 2026-12-07; rule owned by WW-23, XD-07) | WW-23 plan (initial-quota rule), XD-17 |
| DEC-18 | Account deactivation cancels future bookings free of charge and releases quota; blocked by an active trip. Deactivation belongs only to WW-86; memberships and history are preserved. | PO decision (D-10, recorded in WW-107, PR #80 not merged yet) | D-10 |
| DEC-21 | One account belongs to one organization; a person who works for several organizations has several accounts. Several roles inside that organization stay allowed, so multi-role tests apply and multi-organization tests do not. Reconfirms DEC-03. | Official requirement (ADR 0016), reconfirmed by the PO | [PR #108](https://github.com/Amorim3000/work-wheels/pull/108#issuecomment-7556479346), 2026-12-09 |
| DEC-22 | The backend stays the authority for roles. After a placement or role change, the frontend re-reads `/me` through a shared `refreshProfile()` in `SessionProvider` (on entering the Account page and on window focus), built by the WW-116/108 developer once this story's membership changes exist. The `/me` shape for a multi-role account (roles, organization, department) is revisited with that change. | Developer contract with the #108 developer | [PR #108](https://github.com/Amorim3000/work-wheels/pull/108#discussion_r4874725361), [PR #108](https://github.com/Amorim3000/work-wheels/pull/108#discussion_r4874726019) |
| DEC-23 | The Departments and Members pages use the shared `SectionedArea`/`SectionLink` navigation (introduced by WW-25, PR #79) and the keyboard and responsive conventions agreed in PR #108 (focus after navigation, axe scan, widths 320 to 520 px). | Developer contract with the WW-25 and #108 developers | [PR #108](https://github.com/Amorim3000/work-wheels/pull/108#discussion_r4874727167), [PR #108](https://github.com/Amorim3000/work-wheels/pull/108#discussion_r4874726411) |

## User Scenarios & Testing *(mandatory)*

One acceptance scenario per Jira acceptance criterion, keeping its meaning. Persona: Rui (client manager, Hospital da Ria). All data synthetic.

### User Story 1 — Create and list departments (Priority: P1)

Rui creates the departments of his organization so that quotas (WW-23) and usage (WW-24) can follow the real structure.

**Why this priority**: every other scenario, and WW-23/WW-24, needs departments to exist.

**Independent Test**: a client manager creates a department through the API or UI and finds it in the department list of his organization.

**Acceptance Scenarios**:

1. *(Jira AC1)* **Given** a signed-in client manager of organization A, **When** he creates a department named "Cardiology" in his organization, **Then** "Cardiology" appears in organization A's department list.

### User Story 2 — Place an employee with explicit roles (Priority: P1)

Rui sets an employee's department and whether the person holds the employee role. The employee then has exactly the permissions of the roles held, no more and no less.

**Why this priority**: permissions and quota attribution depend on it (FR-C3, FR-M2).

**Independent Test**: set the department and the employee role of a synthetic member, then check that each role-gated endpoint answers according to the roles held, and nothing else.

**Acceptance Scenarios**:

1. *(Jira AC2)* **Given** an employee of organization A, **When** the client manager sets the employee's department to "Cardiology" and the roles to a given set, **Then** the employee has exactly the permissions of that set of roles and no permission implied by any other role (no implied hierarchy).

The roles a client manager may set are limited to `EMPLOYEE` (DEC-07, Reviewer decision). Other roles of the same person (for example `CLIENT_MANAGER` given by a fleet manager) stay as they are.

### User Story 3 — Move an employee without rewriting bookings (Priority: P1)

Rui moves an employee from one department to another. What was already booked stays with the old department; what is booked afterwards goes to the new one.

Example: João belongs to Cardiology and has a future booking from 10:00 to 11:00. He is moved to Radiology. The existing booking stays with Cardiology and uses Cardiology's quota during 10:00–11:00. A booking accepted after the move is attributed to Radiology. If the first booking's trip produces an overtime charge, the charge is attributed to Cardiology.

**Why this priority**: BR19 is a quota rule (critical rule under the QA Manual's selective TDD) and feeds WW-24 and billing.

**Independent Test**: with real bookings from WW-30 (see [test-strategy.md](test-strategy.md)), move the employee and compare the stored department of the existing booking and of a new booking. AC3 is not declared verified before this integration test runs against the real WW-30 implementation.

**Acceptance Scenarios**:

1. *(Jira AC3)* **Given** an employee of department "Cardiology" with an existing booking, **When** the client manager moves the employee to "Radiology", **Then** the existing booking still counts against "Cardiology" for quota and charges, and a booking made after the move counts against "Radiology".

### User Story 4 — No duplicate active membership (Priority: P2)

**Independent Test**: submit the same placement twice, sequentially and concurrently; the store holds one membership per subject and role.

**Acceptance Scenarios**:

1. *(Jira AC4)* **Given** an employee who already holds an active membership with a role, **When** the same membership is submitted again, **Then** no duplicate active membership is created.

### User Story 5 — Another organization cannot see or change them (Priority: P1)

**Independent Test**: two organizations, two client managers; every department and employee operation of one manager on the other organization's ids is refused without revealing that the target exists.

**Acceptance Scenarios**:

1. *(Jira AC5)* **Given** client managers of organizations A and B, **When** the manager of B lists, reads or changes organization A's departments or employees, including by id, **Then** the request is refused and nothing of organization A is revealed or changed.

### Edge Cases

- Department name already used in the same organization, also with different case or surrounding spaces ("cardiology ", "Cardiology"): `409 DEPARTMENT_EXISTS`; the same name in another organization is allowed (DEC-14).
- Blank name or name over 120 characters after trimming: `422 VALIDATION_FAILED`.
- Placement in a department of another organization: `404 DEPARTMENT_NOT_FOUND`, same body as an unknown id (DEC-13).
- Placement of a subject that is not a member of the caller's organization (or does not exist): `404 MEMBER_NOT_FOUND`, same body either way.
- Moving an employee to the department they are already in: no change, `200`.
- Moving an employee who has no bookings, or whose bookings are all in the past: allowed; nothing to preserve.
- Moving an employee while one of their bookings is being created: the booking is attributed wholly to the old or wholly to the new department, never neither and never both (DEC-17).
- Two managers placing the same employee at the same time: one consistent final state, all rows of the subject on one department; no duplicate rows.
- A request that would leave the organization without an active client manager (by role change here or in WW-86, or by WW-86 deactivation): `409 LAST_CLIENT_MANAGER`, nothing changed (DEC-08, Pending PO approval). With D-WW22-01 a client manager cannot remove `CLIENT_MANAGER` through this story, so here the rule is reached only through the shared service used by WW-86; it is still tested here because the service is shared.
- Two concurrent operations that would each remove one of the last two client managers: exactly one succeeds (serialized on the organization row, DEC-17).
- A client manager trying to set `CLIENT_MANAGER`, `FLEET_MANAGER`, `TECHNICIAN` or `ADMIN`, or to change his own roles: `403 TARGET_NOT_ALLOWED` (shared code set), nothing changed (DEC-07).
- A person who would hold both an operator role and `CLIENT_MANAGER`: not possible, because one account belongs to one organization (ADR 0016, DEC-21) and operator roles belong to the operator organization; such a role change is refused like any change that would move the account to another organization. The explicit organization filter (DEC-06) stays as defence in depth. *Corrected 2026-12-11 after the test design found the contradiction with DEC-21.*
- Removing `EMPLOYEE` from a person with bookings not yet started (future or in the open start window): they are cancelled free of charge; with a trip in progress: `409 ACTIVE_TRIP`, nothing changed (DEC-10, Pending PO approval); depends on the WW-30/WW-31/WW-87 contracts.
- Removing the only role a person holds in the organization (this would remove them from the organization): open, Q14 (Pending PO approval; proposal: refuse and use WW-86 deactivation instead).
- The default department (V8) stays the default; creating a department never changes the default. Changing the default is not in this story.
- A deactivated account (WW-86) keeps its memberships; deactivation is not a role removal and not a transfer. The member is listed as "Deactivated", read-only; any placement or role change on them: `409 ACCOUNT_DEACTIVATED` (DEC-19).

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: A client manager MUST be able to create a department in his own organization; the organization is taken from the caller's client-manager membership, never from the request. Source: Jira AC1; FR-C3; UC9; BR17.
- **FR-002**: A client manager MUST be able to list the departments of his own organization, and only those. Source: Jira AC1, AC5; FR-C3; BR17.
- **FR-003**: Department names MUST be unique within an organization, compared after trimming and ignoring case; 1–120 characters. Source: existing schema `V3__identity.sql:16` (case-sensitive today); DEC-14 (Engineering recommendation).
- **FR-004**: A client manager MUST be able to see the employees (members) of his own organization with name, e-mail, department and roles. Source: Jira AC2 and AC5 ("see ... employees"); FR-C3; DEC-16.
- **FR-005**: A client manager MUST be able to set an employee's department to any department of the same organization. Source: Jira AC2; FR-C3.
- **FR-006**: A client manager MUST be able to grant or remove the `EMPLOYEE` role of a member of his organization, and no other role; roles outside his authority MUST stay unchanged. Source: Jira AC2; FR-C3, FR-M2; ADR 0014; DEC-07 (Reviewer decision).
- **FR-007**: The permissions of a member MUST be exactly those of the roles held; no role implies another (in particular no role implies `ADMIN`, and `ADMIN` implies no business role). Source: Jira AC2; ADR 0014; Product Specification §3.2.7.
- **FR-008**: A role or department change MUST take effect from the member's next request, without a new sign-in, for browser sessions and bearer tokens. Source: Jira AC2 ("gives them exactly those permissions"); WW-86 AC3; DEC-09. Today this holds for removals only: adding a role locally has no effect until the identity provider's claims carry it. Meeting FR-008 for additions depends on DEC-09 (ADR amendment, WW-85/WW-86 coordination).
- **FR-009**: Moving an employee to another department MUST NOT delete, cancel or re-attribute any existing booking; existing bookings keep counting against their original department for quota and charges until they end. Source: Jira AC3; BR19; Product Specification §3.1, §3.2.3.
- **FR-010**: After a move, the department used for any new booking of that employee MUST be the new department. Source: Jira AC3; BR19; DEC-11.
- **FR-011**: The organization module MUST expose, to the booking module, the department a new booking is attributed to; booking (WW-30) stores it at acceptance and never changes it. Source: BR19; XD-08; Developer contract with WW-30 ([contracts/organization-api.md](contracts/organization-api.md)).
- **FR-012**: The system MUST NOT create a duplicate membership for the same subject and role, including under concurrent submissions; a repeat returns the current state. Source: Jira AC4; DEC-12.
- **FR-013**: Every department and membership operation MUST be limited to the caller's organization; another organization's department or member MUST answer `404` with the same body as an unknown id. Source: Jira AC5; BR17; ADR 0016; DEC-13.
- **FR-014**: `organization`, `department`, `membership` and `invitation` MUST be covered by PostgreSQL row-level security (ENABLE + FORCE + tenant policy, as V7), without breaking sign-in, provisioning, invitations or `/api/v1/me`. Source: BR17; ADR 0016 addendum; XD-16 (WW-22 coordinates; other stories consume).
- **FR-015**: A membership MUST remain keyed by the OIDC subject; no operation of this story reads or changes credentials at the identity provider. Source: Product Specification §3.1; ADR 0014.
- **FR-016**: Refusals MUST use RFC 9457 Problem Details with a stable `code`. Source: ADR 0016; XD-14.
- **FR-017**: Only a client manager MAY use these operations, for his own organization; employees, technicians, fleet managers and admins get `403`. Fleet managers and admins change roles through WW-86's `PUT /api/v1/admin/accounts/{subject}/roles` (own route rule ADMIN, FLEET_MANAGER; same shared service), not through these routes. Source: FR-M2; BR17; ADR 0014; DEC-15; coordinator decision 2026-12-07.
- **FR-018**: A role change or account deactivation that would leave an organization without an active client manager MUST be refused with `409 LAST_CLIENT_MANAGER`, atomically and serialized. Source: DEC-08 (Pending PO approval); shared with WW-86.
- **FR-019**: Role changes MUST go through the one membership policy and service shared with WW-86 (invitations, WW-22 placement, WW-86 role administration). Source: DEC-07; XD-15.
- **FR-020**: Removing `EMPLOYEE` MUST cancel the person's bookings not yet started (future and in the open start window, no trip) free of charge, and MUST be refused with `409 ACTIVE_TRIP` while a trip is in progress. Source: DEC-10 (Pending PO approval, XD-15c).
- **FR-021**: A deactivated member MUST stay visible in the member list, marked "Deactivated" and read-only; placement and role changes on them MUST be refused with `409 ACCOUNT_DEACTIVATED`. Source: DEC-19.
- **FR-022**: A new department MUST get quota = F through WW-23's initial-quota rule, read under a `FOR SHARE` lock on the organization row in the creation transaction. Source: DEC-20 (Developer contract with WW-23); XD-07.

### Key Entities

- **Department**: an organisational unit of one organization, with a name unique in that organization (ignoring case) and a flag marking the organization's default department (where invited users land). Carries the quota (column and rule owned by WW-23); a department created here starts at quota = F (DEC-20).
- **Membership**: the link between one identity (OIDC subject), one organization, one department and one explicitly assigned role. A person holding several roles has one membership per role (as built, V6); all rows of one person in one organization carry the same department (DEC-11).
- **Employee placement**: the department and the `EMPLOYEE` role a client manager sets for one subject in his organization.
- **Account** (owned by WW-86, consumed here): the per-subject record that carries active/inactive and is the lock target for transfers and role changes (DEC-17).
- **Booking department attribution** (owned by WW-30, described here as a contract only): the department a booking counts against, fixed when the booking is accepted.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: A client manager can create a department and see it in his list in one step each; 100% of created departments appear only in their own organization's list.
- **SC-002**: For every role combination, the member's access to each role-gated operation matches the roles held exactly (0 extra, 0 missing permissions) from the next request.
- **SC-003**: After a move, 0 existing bookings change department, are deleted or are cancelled; 100% of bookings accepted after the move use the new department.
- **SC-004**: Repeated or concurrent submission of the same placement leaves exactly one membership per subject and role.
- **SC-005**: In a two-organization test, 100% of cross-organization department and employee operations are refused and return no data of the other organization; the refusal for an existing foreign id is indistinguishable from a missing id.
- **SC-006**: No sequence of concurrent role changes or deactivations leaves an organization that had a client manager with none (subject to DEC-08 approval).

## Out of scope / owned by other stories

- Department quotas, rules of use and the lockable quota row: WW-23.
- Department usage against quota, current and historical, by the booking's stored department: WW-24.
- Booking creation, quota counting, the booking table and its stored department: WW-30 (WW-29 for search); cancellation and quota release: WW-31.
- Platform account administration (account entity, deactivation per D-10, admin role changes, duplicate-invite refusal): WW-86.
- Sign-in, registration by domain, invitations flow, 401/403/CSRF matrix, profile capture at sign-in: WW-85 (In Progress by another developer; consumed, not changed except as coordinated for DEC-09 and RLS).
- Organization creation and vehicle allocation: WW-13.
- Renaming or deleting a department, changing the default department, moving people between organizations: no source in Jira; not specified here.
- Charges and billing ledger: billing stories (WW-88, WW-118); this story only states the attribution rule they consume.
- Operator views of client departments (DEC-15).

## Dependencies

**Provided (this story is the producer):**

- REST API for departments and memberships of the caller's organization: [contracts/departments-api.md](contracts/departments-api.md).
- `organization.api` in-process contract (department lookup, the department a new booking is attributed to, the BR19 rule): [contracts/organization-api.md](contracts/organization-api.md). Consumers: WW-23, WW-24, WW-30, billing.
- RLS on `organization`, `department`, `membership`, `invitation` (XD-16); WW-23 and WW-24 consume it.
- The shared membership policy and service (with WW-86, XD-15), its refusal code set ([contracts/departments-api.md](contracts/departments-api.md)) and the last-Client-Manager guard.

**Ownership of the shared role-change work (coordinator decision 2026-12-07; Developer contract between WW-22 and WW-86; the same text is in both specs).** WW-22 builds `MembershipPolicy` (and owns its full matrix test), the shared role-change service, the last-Client-Manager guard and the booking effects of removing `EMPLOYEE` (the only role whose removal touches bookings; only a client manager can remove it under the matrix). WW-86 builds the `account` table, the role-gate change (local memberships as the authority for business roles; automatic ADMIN provisioning only on first provisioning, when the subject has no `account` row yet) and account deactivation, which calls the WW-22 guard. WW-22 depends on WW-86's `account` table: it is the first lock of placement, role changes and the guard (XD-17). Fleet managers and admins change roles through WW-86's `PUT /api/v1/admin/accounts/{subject}/roles`, which has its own route rule (ADMIN, FLEET_MANAGER) and calls the shared service. The refusal codes of the shared operation are written once in WW-22 `contracts/departments-api.md`. Each story tests only what it builds: WW-22 the policy matrix (every row), the service, the guard and the `EMPLOYEE`-removal effects; WW-86 its endpoint (route rule ADMIN + FLEET_MANAGER, body, codes passed through), the role gate and deactivation, including its call to the guard.

**Consumed:**

- Identity, sessions, per-request role resolution, invitations: WW-25/WW-85 code (WW-85 In Progress). DEC-09 needs a coordinated change there.
- `account` entity and deactivation: WW-86 (lock target, DEC-17; profile data, DEC-16; deactivated status, DEC-19).
- `department.quota` column (migration) and the initial-quota rule: WW-23 (DEC-20). Department creation cannot be built before WW-23's migration.
- Booking table with a stored department, and the cancellation operation for DEC-10: WW-30, WW-31. Until WW-30 exists, AC3 is not verified.

## Assumptions

- Employees reach the organization through the existing invitation flow (or the development seed); this story places existing members and does not create identities.
- The existing default department per organization (V8 `default_department`, on origin/main) is kept as built.
