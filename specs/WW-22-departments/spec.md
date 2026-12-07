> Status: Draft for review, not approved. Prepared 2026-12-07.

# Feature Specification: WW-22 — Manage departments and employees

**Feature Branch**: `WW-22-departments`

**Created**: 2026-12-07

**Status**: Draft for review, not approved

**Input**: Jira [WW-22](https://work-wheels-tqs.atlassian.net/browse/WW-22) (US02, read 2026-12-07, last updated 2026-11-29), umbrella Xray Test [WW-37](https://work-wheels-tqs.atlassian.net/browse/WW-37), Product Specification (Google Doc, revision 2026-11-30) §2.4 FR-C3/FR-M2, §2.6 UC9/UC11, §3.1 (Figure 3.1b text), §3.2.3 BR19, §3.2.7 BR17; ADR 0002, 0003, 0007, 0009, 0014, 0016.

## Summary

Client managers create departments in their own organization and place each employee in a department with explicitly assigned roles. Moving an employee between departments never rewrites history: bookings made before the move keep the department they were made under, for quota and for charges; bookings made after the move use the new department (BR19). Memberships stay keyed by the immutable OIDC subject (`sub`). Another organization's managers can neither see nor change any of this, even when they know the ids.

What exists today (checked in code, `origin/main` @ cf86b0f): departments, memberships with several roles per subject, invitations and a default department per organization. There is no way to create a department or to change a membership after provisioning. See [plan.md](plan.md) for the code references.

## Clarifications

Only approved decisions are recorded here, with their tier (see the shared decision tiers: (a) on main, (b) decided by the PO in Jira WW-107 and recorded only in unmerged PR #80).

- Membership is keyed by the immutable OIDC subject; credentials stay at the identity provider. Tier (a): Product Specification §3.1; ADR 0014.
- Roles are explicitly assigned and separate; one person may hold several roles; admin rights are never implied by another role, and admin implies no business authority. Tier (a): ADR 0014 decision; Product Specification §3.1, §3.2.7, US17 row.
- An account belongs to at most one client organization; several roles on that account stay allowed. Tier (a): ADR 0016 amendment 2026-11-27 (PR #67), PO decision.
- A booking keeps its original department for quota and charge attribution; new bookings count against the new department. Tier (a): BR19, Product Specification §3.1 and §3.2.3.
- Only operator roles may cross organizations; tenant-owned data is read and written only within the caller's organization. Tier (a): BR17, ADR 0002/0016.
- Account deactivation cancels future bookings and releases quota (D-10). Tier (b). Relevant here only because it introduces the notion of an inactive account; deactivation itself is WW-86.

No other product decision has been approved for this story. Every open point is marked `[NEEDS CLARIFICATION]` below and explained in [review-questions.md](review-questions.md).

## User Scenarios & Testing *(mandatory)*

One acceptance scenario per Jira acceptance criterion, keeping its meaning. Persona: Rui (client manager, Hospital da Ria). All data synthetic.

### User Story 1 — Create and list departments (Priority: P1)

Rui creates the departments of his organization so that quotas (WW-23) and usage (WW-24) can follow the real structure.

**Why this priority**: every other scenario, and WW-23/WW-24, needs departments to exist.

**Independent Test**: a client manager creates a department through the API or UI and finds it in the department list of his organization.

**Acceptance Scenarios**:

1. *(Jira AC1)* **Given** a signed-in client manager of organization A, **When** he creates a department named "Cardiology" in his organization, **Then** "Cardiology" appears in organization A's department list.

### User Story 2 — Place an employee with explicit roles (Priority: P1)

Rui sets an employee's department and roles. The employee then has exactly the permissions of those roles, no more and no less.

**Why this priority**: permissions and quota attribution depend on it (FR-C3, FR-M2).

**Independent Test**: set the department and roles of a synthetic employee, then check that each role-gated endpoint answers according to the roles set, and nothing else.

**Acceptance Scenarios**:

1. *(Jira AC2)* **Given** an employee of organization A, **When** the client manager sets the employee's department to "Cardiology" and the roles to a given set, **Then** the employee has exactly the permissions of that set of roles and no permission implied by any other role (no implied hierarchy).

The set of roles a client manager may grant is `[NEEDS CLARIFICATION: which roles a client manager may grant versus the platform admin (WW-86); see review-questions.md Q1]`.

### User Story 3 — Move an employee without rewriting bookings (Priority: P1)

Rui moves an employee from one department to another. What was already booked stays with the old department; what is booked afterwards goes to the new one.

**Why this priority**: BR19 is a quota rule (critical rule under the QA Manual's selective TDD) and feeds WW-24 and billing.

**Independent Test**: with a booking fixture (see [test-strategy.md](test-strategy.md) and review-questions.md Q6), move the employee and compare the department of the existing booking and of a new booking.

**Acceptance Scenarios**:

1. *(Jira AC3)* **Given** an employee of department "Cardiology" with an existing booking, **When** the client manager moves the employee to "Radiology", **Then** the existing booking still counts against "Cardiology" for quota and charges, and a booking made after the move counts against "Radiology".

### User Story 4 — No duplicate active membership (Priority: P2)

**Independent Test**: submit the same membership twice, sequentially and concurrently; the store holds one active membership per subject and role.

**Acceptance Scenarios**:

1. *(Jira AC4)* **Given** an employee who already holds an active membership with a role, **When** the same membership is submitted again, **Then** no duplicate active membership is created.

### User Story 5 — Another organization cannot see or change them (Priority: P1)

**Independent Test**: two organizations, two client managers; every department and employee operation of one manager on the other organization's ids is refused without revealing that the target exists.

**Acceptance Scenarios**:

1. *(Jira AC5)* **Given** client managers of organizations A and B, **When** the manager of B lists, reads or changes organization A's departments or employees, including by id, **Then** the request is refused and nothing of organization A is revealed or changed.

### Edge Cases

- Department name already used in the same organization: refused with a conflict; the same name in another organization is allowed (existing constraint `uq_department_name (organization_id, name)`). Case-insensitive duplicates ("cardiology" vs "Cardiology"): `[NEEDS CLARIFICATION: case-insensitive uniqueness and name limits; Q11]`.
- Blank name or name over the existing 120-character column limit: refused as invalid.
- Placement in a department of another organization: refused without revealing that department (AC5).
- Placement of a subject that is not a member of the caller's organization (or does not exist): refused the same way as another organization's subject (AC5).
- Moving an employee to the department they are already in: no change, no error.
- Moving an employee who has no bookings, or whose bookings are all in the past: allowed; nothing to preserve.
- Moving an employee while one of their bookings is being created: the booking is attributed to exactly one department, either the old or the new, never neither and never both. Ordering contract with WW-30 in [contracts/organization-api.md](contracts/organization-api.md).
- Two managers placing the same employee at the same time: one consistent final state; no duplicate rows.
- A client manager removes his own client-manager role, or the last client manager of the organization loses the role: `[NEEDS CLARIFICATION: whether the last client manager may be removed or demoted; Q7]`.
- Granting `ADMIN`, or any operator role, from the client manager screen: refused (ADR 0014; BR17). The exact grantable set depends on Q1.
- The default department (V8) stays the default; creating a department never changes the default. Changing the default is not in this story.
- An inactive account (after WW-86 deactivation) is not an "active membership"; how it interacts with re-placement depends on WW-86: `[NEEDS CLARIFICATION: definition of "active" membership before WW-86 adds deactivation; Q2]`.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: A client manager MUST be able to create a department in his own organization; the organization is taken from the caller's membership, never from the request. Source: Jira AC1; FR-C3; UC9; BR17.
- **FR-002**: A client manager MUST be able to list the departments of his own organization, and only those. Source: Jira AC1, AC5; FR-C3; BR17.
- **FR-003**: Department names MUST be unique within an organization. Source: existing schema `V3__identity.sql:16` (approved as built); case rules `[NEEDS CLARIFICATION: Q11]`.
- **FR-004**: A client manager MUST be able to see the employees (memberships) of his own organization with their department and roles. Source: Jira AC2 and AC5 ("see ... employees"); FR-C3.
- **FR-005**: A client manager MUST be able to set an employee's department to any department of the same organization. Source: Jira AC2; FR-C3.
- **FR-006**: A client manager MUST be able to set an employee's roles explicitly, within the set of roles he is allowed to grant `[NEEDS CLARIFICATION: grantable roles per actor, Q1]`. Source: Jira AC2; FR-C3, FR-M2; ADR 0014.
- **FR-007**: The permissions of a member MUST be exactly those of the roles held; no role implies another (in particular no role implies `ADMIN`, and `ADMIN` implies no business role). Source: Jira AC2; ADR 0014; Product Specification §3.2.7.
- **FR-008**: A role or department change MUST take effect from the member's next request, without a new sign-in. Source: Jira AC2 ("gives them exactly those permissions"); consistent with WW-86 AC3 and the existing per-request membership refresh (`ProvisionedSessionFilter.java:16-19`).
- **FR-009**: Moving an employee to another department MUST NOT delete, cancel or re-attribute any existing booking; existing bookings keep counting against their original department for quota and charges until they end. Source: Jira AC3; BR19; Product Specification §3.1, §3.2.3.
- **FR-010**: After a move, the department used for any new booking of that employee MUST be the new department. Source: Jira AC3; BR19. Which membership's department is "the employee's department" when the person holds several roles: `[NEEDS CLARIFICATION: Q4]`.
- **FR-011**: The organization module MUST publish, to the booking module, the department a new booking is attributed to, and booking MUST store it at booking time (contract note for WW-30; the booking design is WW-30's). Source: BR19; ownership matrix (WW-22 producer, WW-30 consumer).
- **FR-012**: The system MUST NOT create a duplicate active membership for the same subject and role, including under concurrent submissions. Source: Jira AC4. Meaning of "active": `[NEEDS CLARIFICATION: Q2]`.
- **FR-013**: Every department and membership operation MUST be limited to the caller's organization; another organization's department or employee MUST be refused without revealing whether it exists, also when addressed by id. Source: Jira AC5; BR17; ADR 0016; HTTP status convention `[NEEDS CLARIFICATION: 404 versus 403 for another organization's id, Q9]`.
- **FR-014**: The department table (tenant-owned) MUST be covered by the automatic tenant-isolation safety net. Source: BR17 ("an automatic safety net ... returns nothing when a filter is forgotten"); ADR 0016 addendum ("future tenant-owned tables need their own ENABLE + FORCE + policy"). Whether membership is covered too, and how identity lookups keep working: engineering decision, Q10.
- **FR-015**: A membership MUST remain keyed by the OIDC subject; no operation of this story reads or changes credentials, e-mail or username at the identity provider. Source: Product Specification §3.1; ADR 0014.
- **FR-016**: Refusals MUST use RFC 9457 Problem Details with a stable `code`. Source: ADR 0016.
- **FR-017**: Only a client manager MAY use these operations for his organization; employees, technicians and admins get 403 on them. Operator read access to client departments: `[NEEDS CLARIFICATION: Q12]`. Source: FR-M2; BR17; ADR 0014.

### Key Entities

- **Department**: an organisational unit of one organization, with a name unique in that organization and a flag marking the organization's default department (where invited users land). Carries the concurrent-use quota later (owned by WW-23, not here).
- **Membership**: the link between one identity (OIDC subject), one organization, one department and one explicitly assigned role. A person holding several roles has one membership per role (as built, V6).
- **Employee placement**: the department and the set of roles a client manager sets for one subject in his organization.
- **Booking department attribution** (owned by WW-30, described here as a contract only): the department a booking counts against, fixed when the booking is accepted.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: A client manager can create a department and see it in his list in one step each; 100% of created departments appear only in their own organization's list.
- **SC-002**: For every role combination the client manager may set, the member's access to each role-gated operation matches the role set exactly (0 extra, 0 missing permissions) from the next request.
- **SC-003**: After a move, 0 existing bookings change department, are deleted or are cancelled; 100% of bookings made after the move use the new department.
- **SC-004**: Repeated or concurrent submission of the same membership leaves exactly one active membership per subject and role.
- **SC-005**: In a two-organization test, 100% of cross-organization department and employee operations are refused and return no data of the other organization; the refusal for an existing foreign id is indistinguishable from a missing id (subject to Q9).

## Out of scope / owned by other stories

- Department quotas, rules of use and the lockable quota row: WW-23.
- Department usage against quota: WW-24.
- Booking creation, quota counting and the booking table: WW-30 (and WW-29 for search). This story only states what booking must store.
- Platform account administration (invite with role and organization, deactivation per D-10, role changes by the admin, duplicate-invite refusal): WW-86.
- Sign-in, registration by domain, invitations flow, 401/403/CSRF matrix: WW-85 (In Progress by another developer; consumed, not changed).
- Organization creation and vehicle allocation: WW-13.
- Renaming or deleting a department, changing the default department, moving people between organizations: no source in Jira; not specified here.
- Charges and billing ledger: billing stories (WW-88, WW-118); this story only states the attribution rule they consume.

## Dependencies

**Provided (this story is the producer, per the ownership matrix):**

- REST API for departments and memberships of the caller's organization: [contracts/departments-api.md](contracts/departments-api.md).
- `organization.api` in-process contract for consumers (department lookup, the department a new booking is attributed to, the BR19 snapshot rule): [contracts/organization-api.md](contracts/organization-api.md). Consumers: WW-23 (quota per department), WW-24 (usage per department), WW-30 (booking attribution), billing (charge attribution).

**Consumed:**

- Identity, sessions, per-request membership refresh, invitations: existing code from WW-25 and WW-85 (WW-85 In Progress; not modified here).
- Booking table with a stored department (needed by the BR19 integration test): WW-30. Until it exists, AC3 can be verified only with a fixture; see Q6.
- Account deactivation (defines an inactive membership): WW-86.

## Assumptions

- Employees reach the organization through the existing invitation flow (or the development seed); this story places existing members and does not create identities.
- The existing default department per organization (V8) is kept as built.
