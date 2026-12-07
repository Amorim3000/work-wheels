> Status: Draft for review, not approved. Prepared 2026-12-07.

# Feature Specification: WW-13 — Create client organizations and allocate vehicles

**Feature branch / folder:** `WW-13-client-organizations` (`specs/WW-13-client-organizations/`)
**Created:** 2026-12-07 | **Status:** Draft for review, not approved | **Jira:** [WW-13](https://work-wheels-tqs.atlassian.net/browse/WW-13) (US01, parent WW-12, sprint I4, priority Low, MoSCoW Should)
**Input:** Jira WW-13 description as of 2026-12-01 (read 2026-12-07); [Product Specification](https://docs.google.com/document/d/18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk/edit) (Drive revision 2026-11-30) FR-O7, BR11, BR17, BR23, UC8, persona Inês scenario S6, Appendix B; ADR 0001, 0002, 0003, 0011, 0014, 0016, 0017 on `origin/main`; WW-107 decisions recorded in unmerged PR #80 (tier b); Xray WW-15 and WW-36.

## Decision tiers used in this document

- **(a)** approved on `main`: ADR 0001–0018, product-baseline.md, the Product Specification.
- **(b)** decided by the PO in Jira WW-107, recorded only in unmerged PR #80 (D-05, D-14; D-07 discarded as "covered by BR23").
- **(c)** still open: PR #80 review point 3 (capacity invariant under concurrency across allocation, relocation, capacity changes and returns), "Appendix B Q10", F12 (WW-105 plan), and the questions raised in [review-questions.md](review-questions.md).

## What this story changes, in one paragraph

Today an operator can create a client organization with a name only (`POST /api/v1/organizations`, `Organizations.createClient`), and the only way a vehicle gets an organization is the synthetic seed (`SyntheticDataLoader` → `FleetApi.registerIfAbsent`). WW-13 adds the missing piece: the operator asks for a number of vehicles and the system allocates that many **unallocated** vehicles to the organization, all or nothing, never the same vehicle twice, and within the organization's hub capacity (BR23, check owned by WW-105). It also makes sure the first client administrator of the new organization can be set up, reusing the existing invitation flow rather than building a second one.

## User Scenarios & Testing *(mandatory)*

### User Story 1 — Create a client organization with its vehicles (Priority: P1)

As an operator (persona Inês, role `FLEET_MANAGER`), I create a new client organization and give it a number of vehicles, so a new client can start without manual database work (Jira intro; FR-O7; UC8; scenario S6).

**Why this priority:** it is the story's purpose and its only path to value. It is P1 inside the story; the story itself is the lowest-priority Should (ADR 0017) and stays in I4 per D-14 (tier b).

**Independent test:** with N synthetic unallocated vehicles and an organization able to hold them, create an organization asking for k ≤ N vehicles; exactly k previously unallocated vehicles now belong to it and N − k remain unallocated.

**Acceptance scenarios** (one per Jira AC, meaning kept):

1. **(AC1)** **Given** an operator and at least k unallocated vehicles, **When** they create an organization with a valid name and a vehicle count k, **Then** the organization exists and exactly k vehicles that were unallocated are now allocated to it.
   [NEEDS CLARIFICATION: RQ-1 — under BR23 a brand-new organization has no hubs, so its capacity is 0 and any k > 0 would be refused. Whether creation and allocation are one step, which order applies (hubs first, or allocation in a later step), is a product decision.]
   [NEEDS CLARIFICATION: RQ-2 — whether k may be 0 ("Q10 optional allocation semantics" cited by Jira cannot be found).]
   [NEEDS CLARIFICATION: RQ-3 — which vehicles count as "unallocated" and eligible (state, active flag).]
2. **(AC2)** **Given** an operator and fewer unallocated vehicles than requested, **When** they create an organization asking for more vehicles than are available, **Then** nothing is allocated and the response shows the number of vehicles that are available.
   [NEEDS CLARIFICATION: RQ-5 — Xray WW-15 also expects "no organization … or administrator is persisted"; Jira AC2 only says "nothing is allocated". Whether the organization itself is also rolled back depends on RQ-1.]

### User Story 2 — Set up the first client administrator (Priority: P2)

As an operator, after creating the organization, I can set up its first client administrator, so the client can manage itself from then on (Jira AC3; FR-O7; UC8; ADR 0014).

**Why this priority:** the organization is usable by the client only once someone in it can sign in, but the mechanism (invitations, WW-85/WW-86) already exists on main.

**Independent test:** after creating an organization, the operator invites one person as that organization's client administrator; the invitation targets the new organization and its default department.

**Acceptance scenarios:**

3. **(AC3)** **Given** a newly created client organization, **When** the operator sets up its first client administrator, **Then** an invitation for that person, scoped to the new organization, is issued through the existing provisioning flow.
   [NEEDS CLARIFICATION: RQ-4 — "client administrator" has no role of that name; the nearest existing role is `CLIENT_MANAGER`. Also whether the administrator is part of the same creation request (Xray WW-15 implies so) or a separate step after creation.]

### User Story 3 — Refuse bad input, races and unauthorised callers (Priority: P1)

As the platform, I keep allocation correct under invalid input, concurrent requests and callers without operator rights (Jira AC4–AC6; BR17; ADR 0003, 0016).

**Independent test:** run the negative and concurrency scenarios below against two synthetic tenants.

**Acceptance scenarios:**

4. **(AC4)** **Given** an operator, **When** they submit invalid input (missing or blank name, name too long, a name already used, a vehicle count that is not an allowed whole number), **Then** the request is refused with field errors or a reason code and nothing is saved.
   [NEEDS CLARIFICATION: RQ-2 — lower and upper bound of the vehicle count.]
5. **(AC5)** **Given** two or more allocation requests running at the same time that together ask for more vehicles than are unallocated, **When** they complete, **Then** no vehicle is allocated to more than one organization and the total allocated never exceeds what was unallocated; each request either gets all its vehicles or none.
6. **(AC6)** **Given** a user without operator rights, **When** they try to create an organization or inspect an organization other than their own, **Then** the request is refused (403 for the wrong role; another tenant's data is not revealed).
   [NEEDS CLARIFICATION: RQ-6 — the technical `ADMIN` role can today list all client organizations (ProvisioningController.java:82-83) to invite client managers. Is that "inspecting other organizations"?]

### Edge Cases

- **Exactly enough vehicles:** requested k equals the available count → succeeds and leaves 0 unallocated (boundary for AC1/AC2).
- **One short:** k = available + 1 → refused, available count shown (WW-15 uses 2 available, 3 requested).
- **Zero available:** any k > 0 refused with available = 0.
- **k = 0:** depends on RQ-2.
- **Hub capacity (BR23):** allocation that would leave the organization's total effective hub capacity below its allocated vehicles is refused (WW-105 AC3; ADR 0011). For a new organization this is the RQ-1 problem.
- **Duplicate name:** the database enforces case-sensitive unique names (V3__identity.sql:8); "Acme" and "acme" are currently different. Whether names are unique ignoring case is not stated anywhere (RQ-7, non-blocking).
- **Concurrent allocation and vehicle edit:** a vehicle edit (WW-25) that read the vehicle before allocation must not silently undo the allocation (see plan, risk R2).
- **Vehicle in use, in maintenance, retired or inactive while unallocated:** eligibility depends on RQ-3.
- **Organization creation succeeds but identity provider (Authentik) is down:** only relevant if the administrator is set up in the same request (RQ-4).
- **Operator organization:** the operator ("Work Wheels", V4) is not a client and is never a target of allocation; vehicles of the operator pool have no organization (`organization_id` NULL), they are not "allocated to the operator".

## Requirements *(mandatory)*

### Functional Requirements

| ID | Requirement | Source |
| --- | --- | --- |
| FR-001 | An operator MUST be able to create a client organization with a name and a vehicle count. | Jira AC1; FR-O7; UC8 (a) |
| FR-002 | On success the system MUST allocate exactly the requested number of vehicles, each of which was unallocated immediately before, to the new organization. [NEEDS CLARIFICATION: RQ-1 ordering with hubs; RQ-3 eligibility] | Jira AC1; FR-O7 (a) |
| FR-003 | If fewer eligible unallocated vehicles exist than requested, the system MUST allocate none and MUST return the number available. [NEEDS CLARIFICATION: RQ-5 whether the organization is also not created] | Jira AC2; WW-15 |
| FR-004 | Allocation MUST be refused if, afterwards, the sum of the organization's hubs' effective capacities would be less than the number of vehicles allocated to it, and the check MUST be atomic with the allocation. The check itself is owned by WW-105 and is consumed, not reimplemented. [NEEDS CLARIFICATION: RQ-1] | BR23; ADR 0011 "validation happens on vehicle allocation"; WW-105 AC3; D-05/D-07 (b); PR #80 review point 3 (c) |
| FR-005 | When an allocation leaves less than the BR23 margin (A = 0.75 by default), the system MUST still allocate and MUST return the warning produced by the WW-105 check. | BR23 warning part; WW-105 AC3; product-baseline Table 3.1 |
| FR-006 | Allocating a vehicle MUST NOT change its lifecycle state, its active flag or its current hub; a newly allocated vehicle has no current hub until it is placed (placement is WW-105). | D-05 (b): "Vehicles not yet placed at a hub may stay at the operator's location"; "A vehicle's current hub … is distinct from the organization it is allocated to"; ADR 0013 (independent active flag) |
| FR-007 | The operator MUST be able to set up the first client administrator of the new organization, through the existing invitation flow. [NEEDS CLARIFICATION: RQ-4 role and timing] | Jira AC3; ADR 0014; existing `InvitationService` (WW-85) |
| FR-008 | Invalid input MUST be refused with field errors or a reason code, and MUST leave no organization, department, allocation or invitation behind. [NEEDS CLARIFICATION: RQ-2 count bounds] | Jira AC4; ADR 0016 (Problem Details) |
| FR-009 | Concurrent allocation requests MUST never allocate the same vehicle to two organizations, never allocate more vehicles than were unallocated, and each request MUST be all-or-nothing. | Jira AC5; ADR 0003 (correctness from the database) |
| FR-010 | Only operator roles MAY create organizations, allocate vehicles or read organizations other than the caller's own. Other roles get 403; another tenant's data is not revealed. [NEEDS CLARIFICATION: RQ-6 ADMIN listing] | Jira AC6; BR17; ADR 0002, 0014, 0016 |
| FR-011 | Refusals MUST use Problem Details with a stable `code` (existing: `INVALID_REQUEST`, `ORGANIZATION_EXISTS`; new for shortage, see contracts). | ADR 0016; `api/Problems.java` |
| FR-012 | An unallocated vehicle remains visible only in operator scope (RLS); once allocated it becomes visible to the organization's roles. | BR17; V7__tenant_row_level_security.sql:7 |

### Key Entities

- **Organization (client):** id, unique name, kind `CLIENT`; created with a default department "General" (existing behaviour, Organizations.java:22-38). Owned by the `organization` module.
- **Vehicle allocation:** the vehicle's organization (`vehicle.organization_id`). NULL means unallocated (V1__vehicle.sql:1,7; V7:7). Owned by the `fleet` module. Independent of state, active flag and current hub.
- **Hub and effective capacity:** owned by WW-105 (not yet on main). Consumed for the BR23 check.
- **Invitation:** existing entity (V3__identity.sql:28-42), owned by the WW-85/WW-86 provisioning flow. Consumed for the first client administrator.

## Success Criteria *(mandatory)*

- **SC-001:** For every accepted request, the number of vehicles that moved from unallocated to the new organization equals the requested count, verified by counting before and after (AC1).
- **SC-002:** For every refused request (shortage, invalid input, BR23, wrong role), the count of unallocated vehicles and of organizations is unchanged afterwards (AC2, AC4, AC6).
- **SC-003:** In a repeated concurrency test with more demand than supply, zero vehicles end up in two organizations and total allocated ≤ initially unallocated, in every run (AC5).
- **SC-004:** The available number shown on a shortage equals the number of eligible unallocated vehicles at the time of the check (AC2).
- **SC-005:** A user of client A gets no data about client B through any organization or allocation endpoint (AC6, BR17).
- **SC-006:** The operator can create an organization, get its vehicles and send the first administrator invitation without any manual database step (Jira intro).

## Out of scope / owned by other stories

- Hub registration, physical capacity, placing vehicles at hubs, the BR23 check and its 25 % margin warning, the hub query in `organization.api`, F12 locking: **WW-105**.
- Client rule capacity per hub and rules of use: **WW-23**.
- Relocation between hubs or organizations (FR-O7 second half, FR-O8): **WW-33**; cross-organization relocation is a later increment (ADR 0017).
- Vehicle activation, deactivation, retirement: **WW-91**. Allocated vehicles keep their active flag.
- Invitation mechanics, account administration, deactivation, duplicate-invite refusal: **WW-85** (on main) and **WW-86**.
- Departments and memberships beyond the default department already created: **WW-22**.
- Returning vehicles at hubs: **WW-88**.
- Deallocating vehicles or changing an existing organization's allocation (not in the Jira ACs). Becomes needed if RQ-1 option A is chosen; see review-questions.md.
- Editing or deleting organizations.

## Dependencies

**Provided by this story (WW-13 is the producer):**
- Organization creation with allocation of unallocated vehicles (REST contract, [contracts/organization-allocation-api.md](contracts/organization-allocation-api.md)).
- `fleet.api` allocation operation used by the organization module ([contracts/fleet-allocation-port.md](contracts/fleet-allocation-port.md)). Proposed, pending review; must be agreed with the fleet owner and merged with PR #84 (which also changes `FleetApi`).

**Consumed (owner defines the shape; cited, not redefined):**
- BR23 aggregate-capacity and margin check, hub query, F12 locking decision — **WW-105** ("per WW-105 plan"). Not on main yet; WW-105 is not linked to WW-13 in Jira (inconsistency, see review-questions.md).
- Vehicle `currentHub` (allocation leaves it untouched) — **WW-105** (D-05).
- Invitation flow `POST /api/v1/invitations` (`FLEET_MANAGER` may invite `CLIENT_MANAGER` into a client organization, InvitationService.java:203) — **WW-85** (on main), remaining administration **WW-86**.
- Vehicle active flag and lifecycle — **WW-91** (only if RQ-3 makes eligibility depend on them).

## Clarifications

Only decisions that are actually approved:

- **D-14 (tier b):** WW-13 (US01) stays in I4.
- **D-05 (tier b):** each vehicle has an optional current hub; "Vehicles not yet placed at a hub may stay at the operator's location"; "A vehicle's current hub (where it is) is distinct from the organization it is allocated to". (The earlier proposal said "Unallocated vehicles have no organization and may sit at an operator hub"; the decided text no longer mentions an operator hub. Analysis in review-questions.md RQ-1.)
- **D-07 (tier b, discarded as a product question):** "no hub with a free place" is prevented by BR23 being checked on allocation and relocation as well as capacity changes.
- **ADR 0011 (tier a):** "Hub capacity validation happens on vehicle allocation, relocation, capacity changes and trip end."

## Assumptions

- "Operator" means the `FLEET_MANAGER` role, the only role the current route gate allows to create organizations (SecurityConfiguration.java:134-135). Persona Inês holds operator and platform-admin roles separately (Spec §2.2; ADR 0014).
- Test data is synthetic only.
