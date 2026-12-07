> Status: Draft for review, not approved. Prepared 2026-12-07.

# Feature Specification: WW-105 — Register hubs and their capacity

**Feature Branch**: `WW-105-hubs`

**Created**: 2026-12-07

**Status**: Draft for review, not approved

**Input**: Jira [WW-105](https://work-wheels-tqs.atlassian.net/browse/WW-105) (read 2026-12-07, status To Do, parent WW-12, umbrella Test WW-119); [Product Specification](https://docs.google.com/document/d/18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk/edit) Drive revision 2026-11-30 (§2.4 FR-O2, §2.5 N1, §2.6 UC8, §3.1 Figure 3.1a text, §3.2.4 Table 3.4 and the 60/80/70/59 example, §4.3 Table 4.4); `doc/content/requirements/product-baseline.md` (2026-11-27); ADR 0002, 0003, 0011, 0016, 0017; WW-107 decisions recorded in unmerged PR #80.

## Plain summary

Operators register the hubs of each client organization (name, location, physical capacity) and place vehicles at them. A hub never holds more vehicles than its capacity, and across an organization the hubs must always have room for every vehicle allocated to it, with a warning when fewer than about 25 percent of places would stay free. Search, booking and returns (WW-29, WW-30, WW-88) depend on these real hub records, so this story also publishes the hub contracts they build against, and replaces the four seed "hub labels" with four real hubs holding active demo vehicles.

Several product points are still open (see [review-questions.md](review-questions.md)); they stay marked `[NEEDS CLARIFICATION]` below. The decision of which module enforces capacity atomically (F12) is an engineering proposal in [plan.md](plan.md) and [research.md](research.md), pending review.

## Decision status used in this spec

- **(a) Approved on main:** ADR 0001–0018, product-baseline.md, Product Specification.
- **(b) Decided by the PO in WW-107, recorded only in unmerged PR #80:** D-05, D-07 (discarded as covered by BR23), D-13, D-14.
- **(c) Still open:** PR #80 review point 3 (2026-12-07), F12, and the questions in [review-questions.md](review-questions.md).

## Clarifications

Only decisions that are actually approved are recorded here.

### Session 2026-12-07 (recorded from sources, no new decisions taken)

- D-05 (tier b, WW-107, PR #80 `product-decisions-i4.md`), decided text: "Each vehicle has an optional `currentHub`. While it is in use or in transit, a vehicle has no current hub. A hub's capacity counts only the vehicles whose current hub is that hub. Vehicles not yet placed at a hub may stay at the operator's location. A vehicle's current hub (where it is) is distinct from the organization it is allocated to."
  - Wording difference, flagged: the earlier proposal said "Unallocated vehicles have no organization and may sit at an operator hub". The decided text speaks of the "operator's location", not an operator hub, and does not say whether an unallocated vehicle may have a current hub. See RQ-04.
- D-07 (tier b): discarded as a product question because BR23, checked on allocation and relocation as well as on capacity changes, with the D-05 counting, guarantees a free place in the organization for a returning vehicle.
- D-13 (tier b, WW-107 earlier description): "FR-O2 is an explicit guideline requirement (Must), so WW-105 is part of the MVP. Only the semantics in D-05 need a decision."
- ADR 0011 (tier a): capacity is a hard limit; the operator sets physical capacity, the client sets its rule of use within it; BR23 blocking part and warning part with A = 0.75; the enforcing module is chosen by F12.
- Margin default A = 0.75 (tier a, product-baseline Table 3.1 "Hub margin (BR23)", scope Organisation, warning only).

## User Scenarios & Testing *(mandatory)*

Each acceptance scenario below keeps the meaning of one Jira acceptance criterion (AC1–AC6). No acceptance criterion was added.

### User Story 1 — Register a hub for a client organization (Priority: P1)

Inês, the fleet manager (operator), registers a hub for a client organization with a name, a location and a physical capacity, so that the client's employees can later search, book and return vehicles there.

**Why this priority**: Search (WW-29), booking (WW-30) and returns (WW-88) cannot work without real hub records (Jira WW-105 description; FR-O2 Must, D-13).

**Independent Test**: as an operator, register a hub for organization A; as a client manager of A the hub is listed; as a client manager of B it is not.

**Acceptance Scenarios**:

1. *(AC1)* **Given** an operator and a client organization A, **When** the operator registers a hub with a name, a location, a capacity of at least 1 and organization A, **Then** the hub is stored and is visible to organization A only (and to operator roles, ADR 0016).
2. *(AC4)* **Given** an operator, **When** they submit a hub with invalid input (for example a missing name, a capacity of 0, or an unknown organization), **Then** each invalid field is reported and nothing is stored.

---

### User Story 2 — A hub never holds more vehicles than its capacity (Priority: P1)

Inês places vehicles at hubs. A full hub refuses another vehicle, even when two placements race for the last place.

**Why this priority**: BR11 is a hard limit (ADR 0011); the whole return flow (WW-88) relies on it.

**Independent Test**: a hub with capacity 5 holding 5 vehicles refuses a sixth placement; two concurrent placements into the last place produce exactly one success.

**Acceptance Scenarios**:

1. *(AC2)* **Given** a hub with capacity 5 that already holds 5 vehicles, **When** a sixth vehicle is placed at it, **Then** the placement is refused and the hub still holds 5 vehicles.
2. *(AC6)* **Given** a hub with exactly one free place, **When** two vehicles are placed at it at the same time, **Then** exactly one placement succeeds and the other is refused as hub full; the hub holds exactly its capacity.

---

### User Story 3 — The organization's hubs can always hold its whole fleet, with a margin (Priority: P1)

A capacity change that would leave the organization's hubs unable to hold all its allocated vehicles is refused; a change that leaves less than a 25 percent margin is saved with a warning. The same check is the one allocation (WW-13), relocation (WW-33), client rule capacity (WW-23) and returns (WW-88) reuse.

**Why this priority**: BR23 is what guarantees a returning user always finds a place (D-07, ADR 0011 consequences).

**Independent Test**: with 60 allocated vehicles, capacity changes giving 80, 79, 60 and 59 total effective places produce accepted, accepted with warning, accepted with warning, refused.

**Acceptance Scenarios**:

1. *(AC3, refusal)* **Given** an organization whose hubs would end up with fewer effective places than its allocated vehicles after a capacity change, vehicle allocation or relocation (for example a capacity change leaving 59 places for 60 vehicles, or a 61st vehicle allocated against 60 places), **When** the change is requested, **Then** it is refused and nothing changes (BR23 blocking part, ADR 0011).
2. *(AC3, warning)* **Given** an organization with 60 allocated vehicles, **When** a capacity change leaves the sum at 70, **Then** the change is saved and the response carries a margin warning (0.75 × 70 = 52.5 < 60).
3. *(AC3, no warning)* **Given** an organization with 60 allocated vehicles, **When** a capacity change leaves the sum at 80, **Then** the change is saved without a warning (0.75 × 80 = 60 ≥ 60).

Note: in this story AC3 is exercised directly through hub capacity changes and through the shared check. Allocation (WW-13) and relocation (WW-33) are operations owned by those stories; they call the check published here (see [contracts/capacity-check.md](contracts/capacity-check.md)) and verify AC3 for their own operation. A same-organization relocation does not change either side of BR23 (see FR-012), so it only needs the per-hub limit of BR11 at the destination.

---

### User Story 4 — Hubs are tenant-isolated (Priority: P1)

**Why this priority**: BR17 and ADR 0016 apply to every tenant-owned record.

**Independent Test**: two-organization test through the API and the repository with row-level security active.

**Acceptance Scenarios**:

1. *(AC5)* **Given** a hub of organization A, **When** a user of organization B reads it, lists hubs, or tries to place a vehicle at it or change it, even by its id, **Then** the hub is reported as not found (404) and no data about it is returned.

---

### User Story 5 — Demo data with real hubs (Priority: P2)

The synthetic staging/demo seed (WW-77) has four real hubs instead of four hub labels, and the demo vehicles allocated to client organizations are placed at their organization's hubs and active, so booking can be demonstrated before WW-91 delivers the activation operation.

**Why this priority**: required by the Jira design note and by the ownership matrix ("Seed: 4 real hubs, demo vehicles placed and active" → all stories). It is not an acceptance criterion; it has no Jira AC and therefore no acceptance scenario of its own. It is verified by the seed integration test (see [test-strategy.md](test-strategy.md)).

### Edge Cases

- **Boundaries of BR23 with 60 allocated vehicles (A = 0.75):** 80 places → no warning; 79 → warning (59.25 < 60); 60 → warning, accepted (hard part 60 ≥ 60); 59 → refused. The margin is compared in exact arithmetic (4 × allocated ≤ 3 × sum), never with floating point.
- **Per-hub boundary (BR11):** capacity 5 with 4 vehicles → the fifth is accepted; with 5 → the sixth is refused.
- **Capacity reduced below the vehicles currently at the hub:** under BR11 the hub would hold more than its capacity. Proposed: refused with its own reason, separate from BR23 (FR-007). Confirmation in RQ-08.
- **Organization below BR23 before this story (bootstrap):** today Hospital da Ria and Universidade de Aveiro have allocated vehicles and no hubs. A literal reading of AC3 refuses the first hub (5 places < 48 vehicles). `[NEEDS CLARIFICATION: is a capacity increase that still leaves the sum below the allocated vehicles accepted (with a warning) or refused? See RQ-02.]`
- **Vehicle in use or in transit:** it has no current hub and occupies no place (D-05). Placing an in-use vehicle is refused (FR-010).
- **Vehicle allocated to organization A placed at a hub of organization B, or an unallocated vehicle placed at a client hub:** `[NEEDS CLARIFICATION: may a vehicle's current hub belong to an organization other than the one it is allocated to, and may an unallocated vehicle have a current hub? See RQ-04.]`
- **Two capacity decreases on different hubs of the same organization at the same time:** each alone keeps BR23; together they break it. They must be serialized per organization (plan, lock order).
- **A return racing a capacity decrease on the same hub:** the decrease sees the returned vehicle or the return sees the new capacity; never both missing (plan, lock order).
- **Hub id from another organization, unknown id, malformed id:** all 404, indistinguishable (ADR 0016, existing vehicle pattern `VehicleService.java:45-52`).
- **Telemetry reports a `hub_id` such as `hub-001`:** this is an observation from the simulator, not the vehicle's current hub. It never changes `currentHub` (review-questions.md, Notes).
- **Retired or inactive vehicles in the BR23 count:** `[NEEDS CLARIFICATION: which allocated vehicles count for BR23? See RQ-05.]`

## Requirements *(mandatory)*

### Functional Requirements

Each requirement cites its source and, where relevant, the decision tier.

**Hubs**

- **FR-001**: An operator MUST be able to register a hub with a name, a location, a physical capacity of at least 1 and the client organization it belongs to. *Source: Jira AC1; FR-O2; UC8; N1; ADR 0011 (operator sets physical capacity).*
  - The format of the location `[NEEDS CLARIFICATION: free-text address or coordinates? Maps are out of scope. See RQ-06.]`
  - Name uniqueness `[NEEDS CLARIFICATION: must a hub name be unique within its organization? See RQ-06.]`
  - Upper bound of capacity `[NEEDS CLARIFICATION: is there a maximum physical capacity? Table 3.1 has no hub capacity row. See RQ-06.]`
- **FR-002**: A hub MUST be visible only to users of its organization and to operator roles; any other caller MUST get "not found" with no data, also by id. *Source: Jira AC5; BR17; ADR 0002, ADR 0016.*
- **FR-003**: Invalid registration or capacity-change input MUST return field errors and store nothing. *Source: Jira AC4; ADR 0016 (422 `VALIDATION_FAILED` with `fields`).*
- **FR-004**: An operator MUST be able to change a hub's physical capacity; the change is subject to FR-007 and FR-008. *Source: Jira AC3 ("a capacity change"); ADR 0011.*
- **FR-005**: A hub's **effective capacity** is the client's rule of use for that hub, which never exceeds the physical capacity. *Source: ADR 0011; BR23; Product Spec §3.1 Figure 3.1a text.* The client's rule capacity is set in WW-23 (out of scope here). `[NEEDS CLARIFICATION: until a client sets a rule (WW-23), what is the effective capacity: the physical capacity, or no usable places? And is BR11's per-hub hard limit the physical or the effective capacity? See RQ-03.]`

**Capacity (BR11, BR23)**

- **FR-006**: A vehicle MUST NOT be placed at a hub whose number of vehicles currently there (vehicles whose current hub is that hub) has reached its capacity; the hub keeps its count. *Source: Jira AC2; BR11; D-05 (tier b); the capacity used is subject to RQ-03.*
- **FR-007**: A capacity change MUST be refused if it would leave a hub with fewer places than the vehicles currently at it. *Source: BR11 ("never holds more vehicles than its capacity"). Recorded as derived; confirmation in RQ-08.*
- **FR-008**: A capacity change, vehicle allocation or relocation MUST be refused if, for the organization concerned, the sum of the effective capacities of its hubs would become lower than the number of vehicles allocated to it. *Source: Jira AC3; BR23 blocking part; ADR 0011 (validation on allocation, relocation and capacity changes); D-07 (tier b).* Which vehicles count `[NEEDS CLARIFICATION: RQ-05]`; behaviour of increases while already below `[NEEDS CLARIFICATION: RQ-02]`.
- **FR-009**: A change accepted under FR-008 that leaves A × (sum of effective capacities) < allocated vehicles, with A = 0.75 by default, MUST be saved and return a margin warning. *Source: Jira AC3; BR23 warning part; Table 3.1 "Hub margin (BR23) A = 0.75, Organisation; warning only".* Who configures A per organization `[NEEDS CLARIFICATION: RQ-07]`.
- **FR-010**: Placing a vehicle at a hub (initial placement from the operator's location) MUST be possible only for a vehicle that has no current hub and is not in use; moving a vehicle that already has a current hub is relocation (WW-33). *Source: Jira description ("place vehicles at them"), AC2/AC6 need a placement; D-05 (tier b); UC8 "Vehicle with an active trip cannot be relocated".* Which states are allowed `[NEEDS CLARIFICATION: RQ-09]`.
- **FR-011**: When two operations race for the last place at a hub, at most one MUST succeed. *Source: Jira AC6; BR11 ("Concurrent returns to last place: at most one accepted"); Product Spec §3.2.4 ("Capacity must be checked atomically").*
- **FR-012**: The capacity check (FR-006 to FR-009) MUST be implemented once and offered to the stories that move vehicles or change capacity: allocation (WW-13), relocation (WW-33), client rule capacity (WW-23) and returns (WW-88). A same-organization relocation changes neither the sum of capacities nor the allocated count, so for it only FR-006 at the destination applies. *Source: Jira design ("The BR23 margin check is implemented once here; WW-23 reuses it"); ownership matrix; ADR 0011; D-07 (tier b).*
- **FR-013**: The capacity check MUST stay correct under concurrency across allocation, relocation, effective-capacity changes and returns, including same-organization placement. *Source: PR #80 review point 3 (tier c, open).* This story provides the mechanism (lock order and transactional contract, [plan.md](plan.md)); the return behaviour at a second full hub is WW-88's and is not decided here.

**Current hub (D-05)**

- **FR-014**: Each vehicle MUST have an optional current hub; a vehicle in use or in transit MUST have none; a hub's count MUST include only the vehicles whose current hub is that hub. *Source: D-05 (tier b); Jira description.*
- **FR-015**: A vehicle's current hub MUST be kept distinct from the organization it is allocated to. *Source: D-05 (tier b).* Whether they may differ `[NEEDS CLARIFICATION: RQ-04]`.
- **FR-016**: Other modules MUST be able to read, for each hub: id, organization, effective capacity and current count. *Source: Jira design ("Publish the organization.api hub query … on day 1"); ownership matrix.*

**Seed**

- **FR-017**: The synthetic seed MUST create four real hubs (replacing the hub attributes) and place the demo vehicles allocated to client organizations at hubs of their organization, active, respecting FR-006 and FR-008 without a margin warning. Synthetic data only. *Source: Jira design; Product Spec §4.2 benchmark (4 hubs); ADR 0017; ownership matrix.* Activation as a product operation is WW-91; the seed only sets the flag for demo data (RQ-11). The transition for databases already seeded by WW-77 `[NEEDS CLARIFICATION: RQ-10, engineering]`.

**User interface**

- **FR-018**: The operator hub page (list, register, change capacity) MUST show field errors, refusals and the margin warning in text, and pass axe checks with no critical or serious findings. *Source: Jira "Tests and Xray" ("Playwright hub page with axe"); QA Manual §3.4 (WCAG 2.2 AA target).*

### Key Entities

- **Hub**: a physical place of one client organization. Name, location, physical capacity (set by the operator), effective capacity (the client's rule within it, WW-23), organization. Count of vehicles currently there is derived from vehicles, not stored by the user.
- **Vehicle (existing, fleet)**: gains an optional current hub (D-05). Its organization is the allocation (V1 `organization_id`), independent of where it is.
- **Organization (existing)**: owns hubs; the BR23 aggregate is computed per organization; carries the margin parameter A (default 0.75; storage open, RQ-07).
- **Capacity decision**: the outcome of the shared check: accepted, accepted with margin warning, refused (hub full, below occupancy, below allocated fleet), not found.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: The 5/6 per-hub boundary and the 80/79/60/59 aggregate boundaries (60 allocated vehicles, A = 0.75) give exactly the outcomes in User Stories 2 and 3.
- **SC-002**: In repeated concurrent attempts on the last free place of a hub (proposed: 50 runs of 2 concurrent placements, plus one run of 20), the hub never holds more vehicles than its capacity and exactly one attempt per free place succeeds.
- **SC-003**: Concurrent capacity decreases on different hubs of one organization never leave the sum of effective capacities below the allocated vehicles.
- **SC-004**: In a two-organization test, no read, list, placement or capacity change by organization B returns, reveals or changes a hub of organization A.
- **SC-005**: A clean synthetic load produces 4 hubs, every client-allocated demo vehicle placed and active, no hub over capacity and no organization below BR23 or its margin.
- **SC-006**: The operator hub page has no critical or serious axe findings.

## Out of scope / owned by other stories

- Client rule capacity per hub (WW-23); it reuses the check published here.
- Returns at a hub, the full-hub extension and the nearest hub with space (WW-88; BR10, BR24, D-06). The behaviour at a second full hub (PR #80 review point 3) is WW-88's.
- Relocation between hubs and the relocation ticket (WW-33, relying on WW-116 for tickets).
- Organization creation and allocation of vehicles (WW-13).
- Vehicle activation, deactivation and retirement as product operations (WW-91).
- Search by hub (WW-29) and booking (WW-30).
- Maps.
- Editing a hub's name or location and deleting a hub: not in the acceptance criteria (RQ-14).

## Dependencies

**Provided by this story (contracts, "proposed, to be published day 1"):**

- `organization.api` hub query: id, organization, effective capacity, current count ([contracts/organization-api-hubs.md](contracts/organization-api-hubs.md)). Consumers: WW-23, WW-13, WW-33, WW-29, WW-30, WW-88.
- BR11/BR23 capacity check, one reusable operation ([contracts/capacity-check.md](contracts/capacity-check.md)). Consumers: WW-13 (allocation), WW-33 (relocation), WW-23 (client rule capacity), WW-88 (return).
- Vehicle current hub semantics and placement operations in `fleet.api` ([contracts/vehicle-current-hub.md](contracts/vehicle-current-hub.md)). Consumers: WW-33, WW-13, WW-88, WW-91. To agree with WW-87 (not in the ownership matrix): trip start must clear the current hub.
- REST API for hubs and placement ([contracts/hubs-rest-api.md](contracts/hubs-rest-api.md)).
- Seed with 4 real hubs and active placed demo vehicles. Consumers: all, notably WW-29, WW-30, WW-91.

**Consumed:**

- Tenant scope and row-level security (`TenantContext`, `TenantTransactionManager`, V7 pattern), existing on main (WW-25, ADR 0016).
- `fleet.api.FleetApi` (existing). PR #84 (WW-116, open) also changes `FleetApi` and takes migration V9: pending dependency for merge order, not for content.
- Client rule capacity per hub: owned by WW-23, which plugs into the effective capacity defined here. Not needed for WW-105 to work if RQ-03 is answered "physical until a rule exists".
- Jira blocking: WW-107 blocks WW-105 (decisions). WW-105 blocks WW-23, WW-29, WW-30, WW-33, WW-88.

## Assumptions

- Operator roles are `FLEET_MANAGER` (cross-organization scope, `TenantContextFilter.java:38`); "operator" in the ACs means `FLEET_MANAGER`. `ADMIN` grants no business permission (`Role.java`). Which roles may read hubs: RQ-12.
- Hubs are only for client organizations (Jira: "hubs of each client organization"). The operator's own location is not a hub (D-05 decided text).
- No product default is guessed for the open points above; they stay marked.
