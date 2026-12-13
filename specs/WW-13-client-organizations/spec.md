> Status: Draft — review consolidated 2026-12-07, team answers incorporated 2026-12-11; not approved. Pending: human approval of this spec and its plan (QA Manual §2.3), XD-06 (AC1, AC2, AC3, AC6 rewording, PO), XD-07 (General quota after allocation, PO), XD-04 (organizations already below BR23, PO via WW-105), XD-01/XD-02/XD-17 (WW-105 capacity contract, developer contract), WW-15/WW-36 Xray correction (QA).
>
> **Implemented on 2026-12-12 before this approval (process deviation from QA Manual §2.3)**, on the explicit instruction of the person responsible for the implementation. Nothing here is approved by that: see handoff.md.

# Feature Specification: WW-13 — Create client organizations and allocate vehicles

**Feature branch / folder:** `WW-13-client-organizations` (`specs/WW-13-client-organizations/`)
**Created:** 2026-12-07 | **Review consolidated:** 2026-12-07 | **Status:** Draft, not approved | **Jira:** [WW-13](https://work-wheels-tqs.atlassian.net/browse/WW-13) (US01, parent WW-12, sprint I4, priority Low, MoSCoW Should)
**Input:** Jira WW-13 description as of 2026-12-01 (read 2026-12-07); [Product Specification](https://docs.google.com/document/d/18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk/edit) (Drive revision 2026-11-30) FR-O7, BR11, BR17, BR23, UC8, persona Inês scenario S6, Table 4.4, Appendix B; ADR 0001, 0002, 0003, 0011, 0013, 0014, 0016, 0017 on `origin/main`; PO decisions D-05, D-07, D-14 recorded in WW-107 (PR #80 not merged yet); WW-105 capacity contract (draft); cross-cutting decisions XD-01, XD-02, XD-04, XD-06, XD-07, XD-14, XD-15, XD-16, XD-17, XD-20 (coordinator register, 2026-12-07); Xray WW-15 and WW-36.

## How decisions are labelled

Every decision carries exactly one provenance:

- **Official requirement**: Product Specification, accepted ADRs, Jira AC.
- **PO decision**: recorded in WW-107 (PR #80 not merged yet).
- **Reviewer decision**: taken by the story author during the 2026-12-07 review; not PO-approved.
- **Engineering recommendation**: technical choice; needs developer agreement only.
- **Pending PO approval**: changes or adds product behaviour; not an approved requirement.
- **Developer contract with <story>**: needs agreement with the owner of another story.

The full list of review decisions, with evidence, is in [review-questions.md](review-questions.md) (Outcome blocks) and [research.md](research.md).

## What this story changes, in one paragraph

Today an operator can create a client organization with a name only (`POST /api/v1/organizations`, `Organizations.createClient`, which also creates the default department "General"), and the only way a vehicle gets an organization is the synthetic seed. WW-13 adds the missing operation: **allocate N vehicles to an existing client organization**. The operator gives a whole number; the system picks that many eligible unallocated vehicles and allocates all of them or none, never the same vehicle twice, and only if the organization's hubs can hold the resulting fleet (BR23, checked through WW-105's capacity contract). Creating the organization, registering its hubs, allocating vehicles, placing them at hubs and activating them are separate steps (XD-06). The first client administrator is a `CLIENT_MANAGER` invited through the existing invitation flow, as its own step.

## The staged setup flow (XD-06, Reviewer decision; AC sync Pending PO approval)

| Step | Who | Story | What it does |
| --- | --- | --- | --- |
| 1. Create organization | Fleet Manager | existing (WW-13 reuses it) | name only; creates the "General" department |
| 2. Register hubs | Fleet Manager | WW-105 | hubs and physical capacity |
| 3. Allocate N vehicles | Fleet Manager | **WW-13** | all or nothing; BR23 via WW-105 |
| 4. Place vehicles at hubs | Fleet Manager | WW-105 | sets `currentHub` |
| 5. Activate vehicles | Fleet Manager | WW-91 | `active` flag |
| 6. Invite first client administrator | Fleet Manager | existing invitation flow (WW-85/WW-86) | `CLIENT_MANAGER` in the new organization; any time after step 1 |

An organization with no hubs and no vehicles is valid. A positive allocation that would break BR23 is refused, so a new organization can receive vehicles only after step 2.

## User Scenarios & Testing *(mandatory)*

### Jira acceptance criteria (Official requirement, verbatim, 2026-12-01)

- AC1: "Creating an organization with a name and a vehicle count allocates that many unallocated vehicles."
- AC2: "If there aren't enough unallocated vehicles, nothing is allocated and the available number is shown."
- AC3: "The first client administrator can be set up for the new organization."
- AC4: "Invalid input saves nothing."
- AC5: "Concurrent allocations never assign the same vehicle twice."
- AC6: "Users without operator rights can't create or inspect other organizations."

AC1 as written assumes one-step creation with vehicles. Under BR23 a new organization has no hubs (capacity 0), so any positive count at creation is refused: AC1 cannot pass while BR23 holds (review-questions RQ-1). The scenarios below follow the staged flow. The proposed rewording of AC1, AC2, AC3 and AC6 is **Pending PO approval** (XD-06); the Jira text stays as above until the PO approves it.

| AC | Proposed rewording (Pending PO approval, XD-06) |
| --- | --- |
| AC1 | "Allocating a vehicle count to an existing client organization allocates that many eligible unallocated vehicles, if its hubs can hold them (BR23)." |
| AC2 | "If there aren't enough eligible unallocated vehicles, nothing is allocated and the available number is shown; the organization and its hubs are unchanged." |
| AC3 | "The first client administrator (a `CLIENT_MANAGER`) can be invited to the new organization through the existing invitation flow." |
| AC6 | "Users without operator rights can't create organizations, allocate vehicles, or read organizations other than their own. The platform `ADMIN` sees only the organization names needed to invite client managers." |

AC4 and AC5 keep their wording.

### User Story 1 — Allocate vehicles to a client organization (Priority: P1)

As an operator (persona Inês, role `FLEET_MANAGER`), I allocate a number of vehicles to a client organization that already exists and has hubs, so a new client can start without manual database work (Jira intro; FR-O7; UC8; scenario S6: "allocates suitable vehicles within the institution's capacity").

**Why this priority:** it is the story's purpose. The story itself is the lowest-priority Should (ADR 0017) and stays in I4 (D-14, PO decision recorded in WW-107, PR #80 not merged yet).

**Independent test:** with S eligible unallocated vehicles and an organization whose hubs can hold F + k vehicles, allocate k ≤ S; exactly k previously unallocated vehicles now belong to it and S − k remain eligible and unallocated.

**Acceptance scenarios:**

1. **(AC1, staged)** **Given** a client organization "Acme" with hubs of total effective capacity 80 and 50 allocated vehicles, and 20 eligible unallocated vehicles, **When** the operator allocates 10 vehicles, **Then** exactly 10 previously unallocated vehicles belong to "Acme" (F = 60), no warning is returned (0.75 × 80 = 60 ≥ 60), and the vehicles keep their state, `active` flag and `currentHub`.
2. **(AC1, margin warning)** Same organization (C = 80, F = 50), **When** the operator allocates 11, **Then** the allocation succeeds (F = 61 ≤ 80) and the response carries the warning `HUB_MARGIN_LOW` (0.75 × 80 = 60 < 61).
3. **(BR23 refusal)** Same organization, **When** the operator allocates 31, **Then** the request is refused with `409 HUB_CAPACITY_BELOW_FLEET` (81 > 80) and no vehicle changes.
4. **(BR23, new organization)** **Given** an organization just created with no hubs (C = 0, F = 0), **When** the operator allocates 1 vehicle, **Then** the request is refused with `409 HUB_CAPACITY_BELOW_FLEET` and the organization stays as it was.
5. **(AC2)** **Given** an organization able to hold the vehicles and exactly 2 eligible unallocated vehicles, **When** the operator allocates 3, **Then** nothing is allocated and the response is `409 INSUFFICIENT_VEHICLES` with `available: 2`; the organization, its hubs and the 2 vehicles are unchanged.
6. **(Eligibility)** **Given** unallocated vehicles V1 (`AVAILABLE`, inactive), V2 (`AVAILABLE`, active) and V3 (`MAINTENANCE`), **When** the operator allocates 2, **Then** V1 and V2 are allocated, V1 stays inactive, and V3 is neither picked nor counted as available.

### User Story 2 — Invite the first client administrator (Priority: P2)

As an operator, after creating the organization, I invite its first `CLIENT_MANAGER`, so the client can manage itself from then on (Jira AC3; FR-O7; UC8; ADR 0014).

**Independent test:** after creating an organization, the operator invites one person as `CLIENT_MANAGER` of that organization; the invitation targets the new organization and its "General" department.

7. **(AC3, staged)** **Given** a newly created client organization, **When** the operator invites a person as `CLIENT_MANAGER` of it through the existing invitation flow, **Then** an invitation scoped to that organization is issued; no vehicle allocation is needed before or after.
8. **(AC3, provider down)** **Given** an organization with 10 allocated vehicles, **When** the operator invites the first `CLIENT_MANAGER` and the identity provider is unavailable, **Then** the invitation fails with the existing `502 IDENTITY_PROVIDER_UNAVAILABLE` and the organization and its 10 vehicles are unchanged.

### User Story 3 — Refuse bad input, races and unauthorised callers (Priority: P1)

As the platform, I keep allocation correct under invalid input, concurrent requests and callers without operator rights (Jira AC4–AC6; BR17; ADR 0003, 0016).

9. **(AC4)** **Given** an operator, **When** the vehicle count is missing, not a whole number, 0 or negative, **Then** the request is refused with `422 VALIDATION_FAILED` and field errors, and nothing changes. Organization creation keeps today's validation (blank name, longer than 120 characters, exact duplicate name).
10. **(AC5, different organizations)** **Given** 10 eligible unallocated vehicles, **When** allocations of 6 to "Acme" and 6 to "Beta" run at the same time, **Then** exactly one succeeds with 6 vehicles and the other is refused with `available: 4`; no vehicle belongs to both, and 12 are never allocated.
11. **(AC5, same organization)** **Given** "Acme" with C = 80 and F = 50, **When** two allocations of 20 run at the same time, **Then** the second waits for the first; it sees F = 70 and is refused with `409 HUB_CAPACITY_BELOW_FLEET` (90 > 80).
12. **(Concurrency with a capacity reduction)** **Given** "Acme" with C = 80 and F = 60, **When** an allocation of 10 and a reduction of one hub's effective capacity by 20 (WW-23 or WW-105) run at the same time, **Then** they serialize on the organization; whichever runs second is refused with `409 HUB_CAPACITY_BELOW_FLEET`, and BR23 holds afterwards.
13. **(AC6)** **Given** a `CLIENT_MANAGER`, `EMPLOYEE`, `TECHNICIAN` or `ADMIN`, **When** they try to create an organization or allocate vehicles, **Then** they get 403 and nothing changes. **Given** a `CLIENT_MANAGER` of "Acme", **When** they list organizations, **Then** "Beta" and unallocated vehicles are not visible.

### Edge Cases

- **Exactly enough vehicles:** k equals the eligible count → succeeds and leaves 0 eligible.
- **Zero eligible:** any k ≥ 1 refused with `available: 0`.
- **BR23 and shortage both fail:** BR23 is checked first (the organization is locked before vehicles, XD-17), so the response is `HUB_CAPACITY_BELOW_FLEET`. Engineering recommendation.
- **Exact margin arithmetic:** done by WW-105's `CapacityDecision` (`admitAllocation`), with A from `organization.hub_margin`; WW-13 only maps the outcome (XD-01).
- **Organizations that already have vehicles and no hubs** (seed or demo data): F > C = 0, so every further allocation is refused until hubs exist and C ≥ F + k. How those organizations are brought back above BR23 is XD-04, Pending PO approval through WW-105; WW-13 adds no exception.
- **Quota of the "General" department after allocation (XD-07, known consequence):** "General" is created when F = 0, so its quota is 0. Example: the operator creates "Acme", registers hubs, allocates 20 vehicles → F = 20, but General's configured quota stays 0 and its effective quota is min(0, 20) = 0; nobody in Acme can book until the Client Manager raises the quota (WW-23). Alternatives for the PO: (a) keep this, the quota is an explicit configuration step (reviewer recommendation, KISS); (b) allocation raises General's configured quota to the new F when it still equals the old F (a deliberately set value is never overwritten). **Pending PO approval; not decided by WW-13.** Until the PO decides, WW-13 does not touch department quotas (option (a) needs no code); (b) would add a developer contract with WW-23 (quota column, lock order organization → department).
- **Duplicate name:** names stay unique case-sensitively, as today (`uq_organization_name`, V3); "Acme" and "acme" are different (Reviewer decision, RQ-7).
- **Concurrent allocation and vehicle edit (WW-25):** an edit that read the vehicle before allocation must fail with its existing 409 instead of writing back `organization_id = NULL` (allocation bumps `version`, plan R2).
- **Accidental double submit:** "allocate 10" sent twice allocates 20 if BR23 and supply allow it. A simple guard is proposed (plan, "Retries"), Engineering recommendation pending developer agreement.
- **Operator organization:** the operator ("Work Wheels", V4) is not a client and never receives an allocation (404). Unallocated vehicles have `organization_id` NULL and no hub (XD-13).

## Requirements *(mandatory)*

### Functional Requirements

| ID | Requirement | Provenance and source |
| --- | --- | --- |
| FR-001 | Organization creation, including the "General" department, is reused unchanged: a name only. An organization with no hubs and no vehicles is valid. | Reviewer decision (XD-06); existing `Organizations.createClient`, V8 |
| FR-002 | An operator MUST be able to allocate a positive whole number k of vehicles to an existing client organization. | Reviewer decision (XD-06). Source: Jira AC1, FR-O7, UC8; the staged AC wording is Pending PO approval (AC table above) |
| FR-003 | Allocation MUST be all or nothing: either exactly k vehicles are allocated, or none. | Official requirement. Source: Jira AC2, AC5 |
| FR-004 | Eligible vehicles are those with no organization (`organization_id IS NULL`) **and** state `AVAILABLE`, whatever their `active` flag, **and** no unresolved maintenance ticket (FR-014). | Reviewer decision. Source: RQ-3; `active` independent per ADR 0013 |
| FR-005 | If fewer than k eligible vehicles exist, nothing is allocated and the response shows the number of eligible vehicles (`409 INSUFFICIENT_VEHICLES`, `available`). The organization and its hubs are unchanged. | Official requirement. Source: Jira AC2; HTTP per XD-14 |
| FR-006 | The system picks the vehicles itself, deterministically: ascending key of their maintenance advisory lock, the vehicle id breaking a tie between two vehicles that share a key. No manual choice, no per-type quotas, no optimisation. A vehicle that enters the pool after the operation read it is not taken. | Reviewer decision (RQ-8) for determinism and no manual choice. **Technical direction by the person responsible for the implementation (2026-12-13):** the lock-key order replaces "ascending vehicle id". The operator asks for a number, not for vehicles, so id order has no demonstrated value, and keeping it would need the whole pool locked. Not approved by an independent reviewer or by the PO. |
| FR-006a | One operation allocates at most 1 000 vehicles; a larger number is made of several operations. | Engineering recommendation from local measurements (2026-12-13, see contract); not approved. |
| FR-007 | Before allocating, the system MUST call WW-105's BR23 check for the organization with the additional count k, in the same transaction and act on its `CapacityDecision` outcome: `BELOW_ALLOCATED_FLEET` → refuse `409 HUB_CAPACITY_BELOW_FLEET`; `ACCEPTED_WITH_MARGIN_WARNING` → allocate and return warning `HUB_MARGIN_LOW`; `ACCEPTED` → allocate silently. The rule and margin A (`organization.hub_margin`) are WW-105's; WW-13 never re-implements BR23 or counts F itself. | Developer contract with WW-105. Source: BR23, ADR 0011, Jira design note; XD-01, XD-02 |
| FR-008 | Allocation changes only the vehicle's organization (and its version). State, `active` flag and `currentHub` are unchanged; placement is WW-105, activation WW-91. | Reviewer decision, consistent with D-05 (recorded in WW-107, PR #80 not merged yet) and ADR 0013; XD-13 |
| FR-009 | Concurrent allocations MUST never allocate the same vehicle twice, never allocate more vehicles than were eligible, and never break BR23 together with a concurrent capacity change. | Official requirement. Source: Jira AC5, BR23, ADR 0003; lock order XD-17 is an Engineering recommendation |
| FR-010 | The first client administrator is a `CLIENT_MANAGER`, invited through the existing invitation flow (`POST /api/v1/invitations`) as a separate step. WW-13 adds no provisioning path and no identity-provider or mail call inside the allocation transaction. | Reviewer decision (RQ-4). Source: Jira AC3, XD-15 matrix (`FLEET_MANAGER` → `CLIENT_MANAGER`); AC3 wording is in the AC table |
| FR-011 | Only `FLEET_MANAGER` may create organizations and allocate vehicles. Other roles get 403. A client role never sees another organization or unallocated vehicles. `ADMIN` keeps today's read-only list of organization metadata (id, name, kind, default department) needed to invite client managers, and gets no allocation data and no business permission. | Official requirement. Source: Jira AC6, BR17, ADR 0014, 0016. The `ADMIN` list part is a Reviewer decision (RQ-6); AC6 wording is in the AC table |
| FR-012 | Invalid input saves nothing. The new allocation operation answers `422 VALIDATION_FAILED` with field errors; organization creation keeps its current validation and codes. | Official requirement. Source: Jira AC4, ADR 0016; codes per XD-14 |
| FR-013 | Organization name rules are unchanged: required, at most 120 characters, unique case-sensitively. | Reviewer decision (RQ-7); V3 |
| FR-014 | A vehicle with an unresolved maintenance ticket (any kind, blocking or not) MUST NOT be allocated: it is not eligible, so it is skipped by the pick and not counted in `available`. A ticket keeps the `organization_id` it was opened with; allocation never rewrites tickets. | PO decision ([PR #84](https://github.com/Amorim3000/work-wheels/pull/84#issuecomment-7556476102), 2026-12-09: "a vehicle must not be transferred to another organization while it has unresolved tickets"; the ticket organization is historical). *Engineering recommendation (Francisco Correia, 2026-12-11), proposal for PO confirmation:* apply it also to a vehicle allocated from the unallocated pool (the PO's text speaks of a transfer between organizations), so that no client receives a vehicle with open maintenance work; the same rule guards WW-91's removal confirmation (Q16). Until the PO answers, the pool case is tested under `@pending_po`. Check mechanism: *Engineering decision (Francisco Correia, 2026-12-11)*, the `fleet.api.VehicleTicketGuard` port; its `maintenance` implementation is a Developer contract still to be agreed with the WW-116 developer (plan.md, "Unresolved tickets") |

### Key Entities

- **Organization (client):** id, unique name, kind `CLIENT`; created with the "General" department (V8). Owned by `organization`.
- **Vehicle allocation:** `vehicle.organization_id`; NULL means unallocated (V1, V7). Owned by `fleet`. Independent of state, `active` and `currentHub`.
- **Allocated count F:** every vehicle with `organization_id` = the organization, whatever its state or `active` flag, RETIRED included while still allocated. One shared count owned by Fleet behind WW-105's port (XD-02). WW-13 has no count of its own.
- **Hub and effective capacity C:** owned by WW-105 (physical) and WW-23 (rule capacity); consumed only through the BR23 check (XD-01, XD-03).
- **Invitation:** existing, owned by WW-85/WW-86.

## Success Criteria *(mandatory)*

- **SC-001:** For every accepted allocation, the number of vehicles that moved from eligible-unallocated to the organization equals k, counted before and after.
- **SC-002:** For every refused request (shortage, BR23, invalid input, wrong role), the set of unallocated vehicles, the organization and its hubs are unchanged.
- **SC-003:** In a repeated concurrency test with more demand than supply, zero vehicles end up in two organizations, total allocated ≤ initially eligible, and each request got k or 0 vehicles, in every run.
- **SC-004:** The available number shown on a shortage equals the number of eligible vehicles at the time of the refusal.
- **SC-005:** After every test that mixes allocations and capacity reductions, F ≤ C for the organization (BR23).
- **SC-006:** A client user gets no data about another organization or about unallocated vehicles through any organization or allocation endpoint.
- **SC-007:** The operator can create an organization, register hubs (WW-105), allocate vehicles and invite the first `CLIENT_MANAGER` without any manual database step.

## Out of scope / owned by other stories

- Hub registration, physical capacity, placing vehicles at hubs, the BR23 check, its margin warning and the allocated count: **WW-105** (XD-01, XD-02).
- Client rule capacity per hub, rules of use, department quotas: **WW-23** (XD-03, XD-07).
- Bringing organizations that are already below BR23 back above it: **WW-105**, XD-04 (Pending PO approval).
- Relocation between hubs or organizations: **WW-33**; cross-organization relocation is a later increment (ADR 0017).
- Activation, deactivation, retirement: **WW-91** (XD-12).
- Invitations and account administration: **WW-85** (on main), **WW-86**. Departments and memberships beyond "General": **WW-22**.
- Deallocating vehicles, editing or deleting organizations, a setup wizard, organization states.

## Dependencies

**Provided by this story:** the allocation operation and its REST contract ([contracts/organization-allocation-api.md](contracts/organization-allocation-api.md)). It lives in the `fleet` module, which owns vehicles and may depend on `organization.api` (Table 4.4); see [contracts/fleet-allocation-port.md](contracts/fleet-allocation-port.md).

**Consumed (owner defines the shape):**
- `organization.api.HubCapacity.admitAllocation(organizationId, additionalVehicles)` and the allocated count `HubOccupancy.vehiclesAllocatedTo` — **WW-105** (XD-01, XD-02, F12 option A). Developer contract with WW-105; WW-13 cannot be implemented before WW-105 publishes it. Jira has no "WW-105 blocks WW-13" link yet (to add, Jira owner).
- Global lock order organization → maintenance locks (ascending key) → vehicle rows (same order) — XD-17 (Engineering recommendation; developer contract with WW-105 and WW-23).
- Invitation flow — **WW-85** (on main), **WW-86**.
- `currentHub` semantics — D-05, XD-13 (WW-105).
- Allocation history — **WW-91** (Developer contract with WW-91, coordinator decision 2026-12-07). WW-91 owns the vehicle-history table and adds the history write into WW-13's allocation transaction (cause `ALLOCATED`, the organization at change time), the same pattern as WW-33 adding the transit guard to WW-105. Nothing to build in WW-13; WW-91 owns the write and its test.

## Clarifications (decided items, with provenance)

- **D-14** (PO decision recorded in WW-107, PR #80 not merged yet): WW-13 stays in I4.
- **D-05** (PO decision recorded in WW-107, PR #80 not merged yet): each vehicle has an optional `currentHub`; "Vehicles not yet placed at a hub may stay at the operator's location"; current hub is distinct from the organization the vehicle is allocated to.
- **D-07** (PO decision recorded in WW-107, PR #80 not merged yet; discarded as covered by BR23): relies on BR23 being checked on allocation. The Google Doc BR23 text names only capacity changes; ADR 0011 names allocation. Wording sync pending (already listed in PR #80).
- **ADR 0011** (Official requirement): "Hub capacity validation happens on vehicle allocation, relocation, capacity changes and trip end."
- **"Q10"** cited by Jira does not exist in the Product Specification or the repo. The real references are Appendix B ("how unallocated inventory is represented"), D-05 and BR23 (Reviewer decision, RQ-2; Jira reference fix requested from the PO).

## Assumptions

- "Operator" means `FLEET_MANAGER`, the only role the route gate allows to create organizations today (SecurityConfiguration.java). Persona Inês holds operator and platform-admin roles separately (Spec §2.2; ADR 0014).
- Test data is synthetic only.
