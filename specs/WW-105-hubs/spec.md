> Status: Draft — review consolidated 2026-12-07, team answers incorporated 2026-12-11; not approved. Pending: human approval of this spec and its plan (QA Manual §2.3), XD-04 (PO-01), XD-05 (PO-02), XD-13 relocation wording in WW-33 Jira (PO), D-07 Google Doc sync (PO), developer contracts with WW-13, WW-23, WW-87, WW-88 (coordinates), WW-91.

# Feature Specification: WW-105 — Register hubs and their capacity

**Feature Branch**: `WW-105-hubs`

**Created**: 2026-12-07 (review consolidated 2026-12-07)

**Status**: Draft — review consolidated 2026-12-07; not approved

**Input**: Jira [WW-105](https://work-wheels-tqs.atlassian.net/browse/WW-105) (re-read 2026-12-07, status To Do, parent WW-12, umbrella Test WW-119); [Product Specification](https://docs.google.com/document/d/18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk/edit) (§2.4 FR-O2, §2.5 N1, §2.6 UC8, §3.1 Figure 3.1a text, §3.2.4 Table 3.4 and the 60/80/70/59 example, §4.3 Table 4.4); ADR 0001, 0002, 0003, 0011, 0013, 0016, 0017; WW-107 PO decisions D-05 and D-07 (PO decision recorded in WW-107, PR #80 not merged yet); WW-105 review report (2026-12-07); cross-story decision register XD-01 to XD-20 (2026-12-07).

## Plain summary

Operators register the hubs of each client organization (name, readable location, coordinates, physical capacity) and place vehicles at them. A hub never holds more vehicles than its capacity, and across an organization the hubs must always have room for every vehicle allocated to it, with a warning when fewer than about 25 percent of places would stay free. Search, booking, returns and relocation (WW-29, WW-30, WW-88, WW-33) depend on real hub records, so this story also publishes the capacity contract the other stories call, and replaces the four seed "hub labels" with four real hubs holding active demo vehicles.

WW-105 is the **source of the capacity contract** used by WW-13, WW-23, WW-33, WW-87 and WW-88: one BR11/BR23 check, one count of allocated vehicles, one definition of effective capacity, one meaning of `currentHub` and one lock order. Two product points remain with the PO (XD-04, XD-05); until they are decided this spec applies BR23 literally and keeps the official two-capacity model. XD-12 (retirement) was decided by the PO on 2026-12-09 and is built by WW-91.

## Provenance labels

Every decision below carries exactly one label: **Official requirement** (Product Specification, accepted ADRs, Jira AC), **PO decision** (WW-107 D-xx; PR #80 not merged yet), **Reviewer decision** (story author, not PO-approved), **Engineering recommendation**, **Pending PO approval**, or **Developer contract with <story>**. Cross-story items cite the register ID (XD-nn).

## Clarifications

### Session 2026-12-07 (sources and review decisions)

- **D-05** (PO decision recorded in WW-107, PR #80 not merged yet): "Each vehicle has an optional `currentHub`. While it is in use or in transit, a vehicle has no current hub. A hub's capacity counts only the vehicles whose current hub is that hub. Vehicles not yet placed at a hub may stay at the operator's location. A vehicle's current hub (where it is) is distinct from the organization it is allocated to."
- **D-07** (PO decision, discarded as covered by BR23): a returning vehicle always has a free place because BR23 holds and in-use vehicles occupy no place. Depends on BR23 being checked on allocation and on relocation; the Google Doc BR23 text names only capacity changes → external sync pending (PR #80). XD-01.
- **BR23** (Official requirement, XD-01): `F` = allocated vehicles, `C` = sum of effective capacities, `A` = margin (default 0.75, per organization). `C < F` → refuse; `C ≥ F` and `A × C < F` → accept with warning; `A × C ≥ F` → accept silently. Exact arithmetic.
- **Count `F`** (Official requirement, XD-02): every vehicle with `organization_id` = the organization, whatever its state or `active` flag, including RETIRED vehicles while still allocated.
- **Physical vs effective capacity** (Official requirement; default is a Reviewer decision; XD-03): effective = client rule capacity when set, otherwise physical; never above physical.
- **`currentHub`** (PO decision D-05; relocation detail is a Reviewer decision pending a WW-33 Jira rewording; XD-13): set when parked, null in trip, in relocation transit or at the operator's location.
- **F12** (Engineering recommendation): the `organization` module owns hubs, capacities and the rule; `fleet` owns vehicles, allocation and `currentHub` and supplies counts through a port declared in `organization.api` (option A, [research.md R1](research.md)).

### Session 2026-12-11 (answers in the team PRs)

Source: [WW-153 answers received](https://github.com/Amorim3000/work-wheels/blob/WW-153-consolidated-review-decisions/doc/content/requirements/review-decisions-i4.md#answers-received-in-the-team-prs-2026-12-09-to-2026-12-10) (PR #102).

- **XD-12** (PO decision, [PR #107](https://github.com/Amorim3000/work-wheels/pull/107#issuecomment-7556478492), 2026-12-09): a retired vehicle stays allocated, counts in `F` and keeps its place until its physical removal is confirmed; the confirmation deallocates it and clears `currentHub` in one transaction. WW-91 builds it; for WW-105 it only lowers `F` and occupancy, so it needs no capacity check.
- **`currentHub` is the official location** (Developer contract with WW-34, [PR #105](https://github.com/Amorim3000/work-wheels/pull/105#discussion_r4874716944)): Fleet exposes a read of the current hub through `fleet.api`; WW-34's technician list switches to it, and the telemetry `hub_id` is shown only as the last reported location. FR-021.
- **BR5** (Official requirement, confirmed by the PO in [PR #105](https://github.com/Amorim3000/work-wheels/pull/105#issuecomment-7556476795)): stale telemetry is unknown for operational decisions. WW-105 takes no decision from telemetry, so only FR-017 applies here; the shared freshness policy is WW-117's.
- **Lock order** (Developer contract with WW-35, [PR #106](https://github.com/Amorim3000/work-wheels/pull/106#discussion_r4874720605)): the per-vehicle maintenance advisory lock comes before the ticket, vehicle and hub rows (XD-17). WW-105's own operations take no maintenance lock.
- **Cross-story scenario** (Developer contract with WW-34, [PR #105](https://github.com/Amorim3000/work-wheels/pull/105#discussion_r4874718687)): after WW-105 lands, one scenario with two hubs, one technician and a relocation, where the location follows Fleet. Written with the WW-34 developer; not part of this story's acceptance.

## User Scenarios & Testing *(mandatory)*

Each acceptance scenario keeps the meaning of one Jira acceptance criterion (AC1–AC6). No acceptance criterion was added or reworded.

### User Story 1 — Register a hub for a client organization (Priority: P1)

Inês, the fleet manager (operator), registers a hub for a client organization with a name, a readable location, its coordinates and a physical capacity, so that the client's employees can later search, book and return vehicles there.

**Why this priority**: search (WW-29), booking (WW-30) and returns (WW-88) cannot work without real hub records (Jira WW-105; FR-O2 Must, D-13).

**Independent Test**: as an operator, register a hub for organization A; a client manager of A sees it; a client manager of B does not.

**Acceptance Scenarios**:

1. *(AC1)* **Given** an operator and a client organization A, **When** the operator registers a hub with a name, a location, a capacity of at least 1 and organization A, **Then** the hub is stored and is visible to organization A only (and to operator roles, ADR 0016).
2. *(AC4)* **Given** an operator, **When** they submit a hub with invalid input (for example a missing name, a capacity of 0, coordinates out of range, or an unknown organization), **Then** each invalid field is reported and nothing is stored.

---

### User Story 2 — A hub never holds more vehicles than its capacity (Priority: P1)

Inês places vehicles at hubs. A full hub refuses another vehicle, even when two placements race for the last place.

**Why this priority**: BR11 is a hard limit (ADR 0011); returns (WW-88) and relocation (WW-33) rely on it.

**Independent Test**: a hub with capacity 5 holding 5 vehicles refuses a sixth placement; two concurrent placements into the last place produce exactly one success.

**Acceptance Scenarios**:

1. *(AC2)* **Given** a hub with capacity 5 that already holds 5 vehicles, **When** a sixth vehicle is placed at it, **Then** the placement is refused and the hub still holds 5 vehicles.
2. *(AC6)* **Given** a hub with exactly one free place, **When** two vehicles are placed at it at the same time, **Then** exactly one placement succeeds and the other is refused as hub full; the hub holds exactly its capacity.

---

### User Story 3 — The organization's hubs can always hold its whole fleet, with a margin (Priority: P1)

A change that would leave the organization's hubs unable to hold all its allocated vehicles is refused; a change that leaves less than a 25 percent margin is saved with a warning. WW-105 implements this check once; allocation (WW-13) and client rule capacity (WW-23) call it.

**Why this priority**: BR23 is what guarantees a returning user always finds a place (D-07, ADR 0011).

**Independent Test**: with 60 allocated vehicles, capacity changes giving 80, 79, 70, 60 and 59 total effective places produce accepted, warning, warning, warning, refused.

**Acceptance Scenarios**:

1. *(AC3, refusal)* **Given** an organization whose hubs would end up with fewer effective places than its allocated vehicles after a capacity change or a vehicle allocation (for example a capacity change leaving 59 places for 60 vehicles, or a 61st vehicle allocated against 60 places), **When** the change is requested, **Then** it is refused and nothing changes.
2. *(AC3, warning)* **Given** an organization with 60 allocated vehicles, **When** a capacity change leaves the sum at 70, **Then** the change is saved and the response carries the warning `HUB_MARGIN_LOW` (0.75 × 70 = 52.5 < 60).
3. *(AC3, no warning)* **Given** an organization with 60 allocated vehicles, **When** a capacity change leaves the sum at 80, **Then** the change is saved without a warning (0.75 × 80 = 60 ≥ 60).

Note on the AC3 operations (XD-01): capacity changes and hub registration are WW-105 operations and are tested here. Allocation is WW-13's operation; it calls the check published here and tests AC3 for itself. A relocation between hubs of the same organization changes neither `F` nor `C`, so for relocation the only capacity check is BR11 at the destination (WW-33).

---

### User Story 4 — Hubs are tenant-isolated (Priority: P1)

**Why this priority**: BR17 and ADR 0016 apply to every tenant-owned record.

**Independent Test**: two-organization test through the API and the repository with row-level security active.

**Acceptance Scenarios**:

1. *(AC5)* **Given** a hub of organization A, **When** a user of organization B reads it, lists hubs, or tries to place a vehicle at it or change it, even by its id, **Then** the hub is reported as not found (404) and no data about it is returned.

---

### User Story 5 — Demo data with real hubs (Priority: P2)

The synthetic staging/demo seed (WW-77) has four real hubs instead of four hub labels, and the demo vehicles allocated to client organizations are placed at their organization's hubs and active, so booking can be demonstrated before WW-91 delivers the activation operation.

**Why this priority**: required by the Jira design note. It has no Jira AC and therefore no acceptance scenario of its own; it is verified by the seed tests (see [test-strategy.md](test-strategy.md)).

### Edge Cases

- **BR23 boundaries, 60 allocated, A = 0.75:** 80 → accepted; 79 → warning (59.25 < 60); 70 → warning; 60 → warning (hard part met exactly); 59 → refused. Compared in exact arithmetic, never floating point (XD-01).
- **BR11 per hub:** capacity 5 with 4 vehicles → the fifth is accepted; with 5 → the sixth is refused.
- **Capacity lowered below the vehicles at the hub:** refused, `HUB_CAPACITY_BELOW_OCCUPANCY` (Official requirement BR11; XD-03). Example: capacity 20, 15 vehicles parked, request 10 → refused; the operator relocates vehicles first (WW-33).
- **Physical capacity lowered below an explicit client rule capacity:** refused; the client rule is never edited silently (XD-03). Example: physical 20, rule 15, request physical 12 → refused. Raising physical to 25 leaves the rule at 15.
- **Organization already below BR23 when WW-105 ships (XD-04, Pending PO approval):** literal BR23 applies until the PO decides, so a hub registration that still leaves `C < F` is refused. Data actually affected today: only databases loaded with the opt-in synthetic seed profile `synthetic-inventory-100` (Hospital da Ria 48 vehicles, Universidade de Aveiro 29, no hubs). Migrations V1–V8 allocate no vehicle and no product operation allocates vehicles yet (WW-13 not shipped). See [review-questions.md](review-questions.md) RQ-02.
- **Vehicle in a trip, in relocation transit, or at the operator's location:** no current hub, occupies no place (D-05, XD-13). It still counts in `F`.
- **Vehicle of organization A placed at a hub of organization B, or an unallocated vehicle placed at any hub:** refused. Only vehicles allocated to an organization may be at its hubs (XD-13; Reviewer decision derived from BR10/BR17/BR23).
- **Two capacity decreases on different hubs of one organization at the same time:** each alone keeps BR23, together they break it; serialized on the organization row (XD-17).
- **A return racing a capacity decrease on the same hub:** serialized on the hub row; never a hub above capacity.
- **Hub id from another organization, unknown id, malformed id:** all 404, indistinguishable (XD-14).
- **Telemetry reports a `hub_id` such as `hub-001`:** an observation from the simulator; never changes `currentHub` (Engineering recommendation, XD-13).
- **Retired vehicle still allocated:** counts in `F` and, if it still has a current hub, occupies its place until the operator confirms its physical removal; that confirmation (WW-91) deallocates it and clears `currentHub` (XD-02; XD-12, PO decision 2026-12-09).

## Requirements *(mandatory)*

### Functional Requirements

**Hubs**

- **FR-001**: An operator MUST be able to register a hub with a name, a readable location, latitude and longitude, a physical capacity of at least 1 and the client organization it belongs to. *Official requirement: Jira AC1; FR-O2; UC8; N1; ADR 0011 (operator sets physical capacity).* Coordinates are mandatory as a *Developer contract with WW-88* (nearest hub with space, BR24), not a PO requirement.
  - Name: required, trimmed, unique within its organization case-insensitively; the same name may exist in another organization. *Engineering recommendation.*
  - Location: free text (address or description), required. *Engineering recommendation.* No maps, no geocoding.
  - Coordinates: latitude −90 to 90, longitude −180 to 180, decimal degrees. *Engineering recommendation.*
  - Capacity: integer ≥ 1 (Official requirement, AC1); no product maximum, only the technical bound of a 32-bit integer. *Engineering recommendation.*
- **FR-002**: A hub MUST be visible only to users of its organization and to operator roles; any other caller MUST get "not found" with no data, also by id. *Official requirement: Jira AC5; BR17; ADR 0016; XD-14, XD-16.*
- **FR-003**: Invalid registration or capacity-change input MUST return field errors (422 `VALIDATION_FAILED` with `fields`) and store nothing. *Official requirement: Jira AC4; ADR 0016; XD-14.*
- **FR-004**: An operator MUST be able to change a hub's physical capacity; the change is subject to FR-007, FR-007a and FR-008. *Official requirement: Jira AC3; ADR 0011.*
- **FR-005**: A hub's effective capacity is the client's rule capacity when one is set (WW-23), otherwise the physical capacity; it never exceeds the physical capacity. *Official requirement: ADR 0011, BR11, BR23, Figure 3.1a; default "effective = physical until a rule exists" is a Reviewer decision (XD-03).*

**Capacity (BR11, BR23)**

- **FR-006**: A vehicle MUST NOT be given a hub as current hub when the vehicles currently there have reached the hub's **effective** capacity. *Official requirement: Jira AC2; BR11; D-05; XD-03 (BR11 uses the current effective capacity).*
- **FR-007**: A capacity change MUST be refused if the new effective capacity would be lower than the vehicles currently at the hub (`HUB_CAPACITY_BELOW_OCCUPANCY`). *Official requirement: BR11; XD-03.*
- **FR-007a**: A physical capacity change MUST be refused if it would fall below an explicit client rule capacity (`409 HUB_CAPACITY_BELOW_RULE`); raising physical capacity never changes an explicit rule. A rule capacity above physical is refused inside the shared `changeRuleCapacity` (`RULE_ABOVE_PHYSICAL` → `409 RULE_CAPACITY_ABOVE_PHYSICAL`), with a database CHECK as backstop. *Reviewer decision, XD-03; rule-above-physical outcome: coordinator decision 2026-12-07.*
- **FR-008**: A hub registration, capacity change (physical or rule) or vehicle allocation MUST be refused if, for the organization concerned, `C < F` after the change. *Official requirement: Jira AC3; BR23; ADR 0011; XD-01.* Applied literally, also to an organization already below BR23, until XD-04 is decided (Pending PO approval).
- **FR-009**: A change accepted under FR-008 that leaves `A × C < F` MUST be saved and return the warning `HUB_MARGIN_LOW`. `A` is stored per organization (`organization.hub_margin`, default 0.75), with no write path in this story; it is the single source of A (WW-23 `RuleDefaults` only provides the default). *Official requirement: BR23, Table 3.1; storage per organization is a Reviewer decision; XD-01, XD-14.*
- **FR-010**: Initial placement MUST move a vehicle from the operator's location to a hub of the organization it is allocated to. It is accepted only when the vehicle is allocated, has no current hub, is not in a trip (`IN_USE`) and is not in relocation transit (`relocating_to_hub_id` set). Moving a vehicle between hubs is relocation (WW-33); placing after a trip is the return (WW-88). *Reviewer decision (report D-WW105-11), XD-13; the relocation-transit marker is a Developer contract with WW-33, decided 2026-12-07 (coordinator resolution).*
- **FR-011**: When two operations race for the last place at a hub, at most one MUST succeed. *Official requirement: Jira AC6; BR11; Product Spec §3.2.4 ("checked atomically").*
- **FR-012**: BR11 and BR23 MUST be implemented once, in `organization`, and exposed through `organization.api.HubCapacity` ([contracts/capacity-check.md](contracts/capacity-check.md)). WW-13, WW-23, WW-33, WW-87 and WW-88 call it and never re-implement it. *Official requirement: Jira design ("implemented once here"); Engineering recommendation F12 option A; XD-01.*
- **FR-013**: Every capacity-contract method MUST run in the caller's transaction (`Propagation.MANDATORY`), under the caller's tenant scope bound before the transaction began, acquiring locks in the global order of XD-17. *Engineering recommendation; Developer contract with WW-13, WW-23, WW-33, WW-87, WW-88; XD-16, XD-17.*

**Allocated-vehicle count (XD-02)**

- **FR-014**: There MUST be one count of allocated vehicles, `F` = every vehicle with `organization_id` = the organization, whatever its lifecycle state or `active` flag. Fleet provides it through the `HubOccupancy` port; WW-13 (BR23), WW-23 (quota ceiling, BR2) and WW-105 use the same count. *Official requirement (BR23 "allocated"); single owner is an Engineering recommendation; XD-02.* Retirement deallocation is a PO decision (XD-12, 2026-12-09), done by WW-91's removal confirmation; this story creates no retirement operation.

**Current hub (D-05, XD-13)**

- **FR-015**: Each vehicle MUST have an optional current hub. Parked (also reserved but parked) → the hub. In a trip, in relocation transit, or at the operator's location → none. A hub's occupancy MUST count only vehicles whose current hub is that hub, never by `AVAILABLE` or `active`. *PO decision D-05; XD-13.*
- **FR-016**: A vehicle's current hub, when set, MUST belong to the organization the vehicle is allocated to; an unallocated vehicle MUST have no current hub. *Reviewer decision (report D-WW105-08), XD-13; enforced in the database (data-model).*
- **FR-017**: Telemetry MUST NOT change `currentHub`. *Engineering recommendation, XD-13.*
- **FR-018**: Other modules MUST be able to read, for each hub: id, organization, name, coordinates, effective capacity and current count. *Official requirement: Jira design (id, organization, effective capacity, current count); name and coordinates are a Developer contract with WW-29/WW-88.*

**Seed**

- **FR-019**: A new synthetic seed profile MUST create four real hubs and place the demo vehicles allocated to client organizations at hubs of their organization, active, satisfying BR11 and BR23 without a margin warning. Synthetic data only. Hubs are created before vehicles are placed. *Official requirement: Jira design; Product Spec §4.2 (4 hubs); ADR 0017. New profile on a fresh or explicitly reset database is an Engineering recommendation (report D-WW105-20).* Activation uses a seed-only internal path, never an HTTP operation (Reviewer decision, report D-WW105-21).

**User interface**

- **FR-020**: The operator hub page (list, register, change capacity) MUST show field errors, refusals and the margin warning in text, and pass axe checks with no critical or serious findings. *Official requirement: Jira "Playwright hub page with axe"; QA Manual (WCAG 2.2 AA).*
- **FR-021**: `fleet.api` MUST offer a read of a vehicle's `currentHub` (hub id and name, or none), so that other modules show Fleet's location instead of the telemetry `hub_id`. *Developer contract with WW-34 (PR #105, 2026-12-10).*

### Key Entities

- **Hub**: a physical place of one client organization. Name, readable location, latitude, longitude, physical capacity (operator), rule capacity (nullable, set by WW-23), organization. Occupancy is derived from vehicles, never stored.
- **Vehicle (existing, fleet)**: gains an optional current hub (D-05). Its organization is the allocation (V1 `organization_id`), independent of where it is.
- **Organization (existing)**: owns hubs; BR23 is computed per organization; carries the margin `A` (default 0.75).
- **Capacity decision**: outcome of the shared check: accepted, accepted with `HUB_MARGIN_LOW`, or refused (`HUB_FULL`, `HUB_CAPACITY_BELOW_OCCUPANCY`, `HUB_CAPACITY_BELOW_RULE`, `RULE_CAPACITY_ABOVE_PHYSICAL`, `HUB_CAPACITY_BELOW_FLEET`), or not found (`HUB_NOT_FOUND`).

## Success Criteria *(mandatory)*

- **SC-001**: The 5/6 per-hub boundary and the 80/79/70/60/59 aggregate boundaries (60 allocated, A = 0.75) give exactly the outcomes in User Stories 2 and 3.
- **SC-002**: In repeated concurrent attempts on the last free place of a hub (proposed: 50 runs of 2 concurrent placements, plus one run of 20), the hub never holds more vehicles than its capacity and exactly one attempt per free place succeeds.
- **SC-003**: Concurrent capacity decreases on different hubs of one organization never leave `C < F`.
- **SC-004**: In a two-organization test, no read, list, placement or capacity change by organization B returns, reveals or changes a hub of organization A.
- **SC-005**: A clean load of the new seed profile produces 4 hubs, every client-allocated demo vehicle placed and active, no hub over capacity and no organization below BR23 or its margin.
- **SC-006**: The operator hub page has no critical or serious axe findings.

These are planned targets; no test has run.

## Out of scope / owned by other stories

- Client rule capacity per hub and its UI (WW-23); it calls the check published here.
- Returns, the full-hub extension and the nearest hub with space (WW-88; BR10, BR24, D-06). Trip start clearing `currentHub` (WW-87).
- Relocation between hubs and the relocation ticket (WW-33, tickets from WW-116).
- Organization creation and vehicle allocation (WW-13).
- Vehicle activation, deactivation and retirement as product operations (WW-91; XD-12).
- Exceptional overflow capacity for returns (XD-05, Pending PO approval; not implemented).
- Search by hub (WW-29) and booking (WW-30).
- Maps, geocoding, geofencing.
- Editing a hub's name or location and deleting a hub (no AC; RQ-14).
- A write path for the margin `A`.

## Dependencies

**Provided by this story (contracts to publish on day 1):**

- `organization.api` hub query ([contracts/organization-api-hubs.md](contracts/organization-api-hubs.md)). Consumers: WW-13, WW-23, WW-29, WW-30, WW-33, WW-88.
- `organization.api.HubCapacity` and the `HubOccupancy` count port ([contracts/capacity-check.md](contracts/capacity-check.md)). Consumers: WW-13, WW-23, WW-33, WW-87, WW-88.
- `fleet.api` current-hub primitives and initial placement ([contracts/vehicle-current-hub.md](contracts/vehicle-current-hub.md)). Consumers: WW-33, WW-87, WW-88, WW-91, WW-29/WW-30.
- REST API for hubs and initial placement ([contracts/hubs-rest-api.md](contracts/hubs-rest-api.md)).
- Seed with 4 real hubs and active placed demo vehicles.

**Consumed:**

- Tenant scope and row-level security (`TenantContext`, `TenantTransactionManager`, V7 pattern), on main (ADR 0016).
- `fleet.api.FleetApi` (existing). PR #84 (WW-116, open) also changes `FleetApi` and adds a migration: merge-order dependency only.
- Jira: WW-107 blocks WW-105. WW-105 blocks WW-13, WW-23, WW-29, WW-30, WW-33, WW-88 (XD-20 order).

## Assumptions

- "Operator" in the ACs means `FLEET_MANAGER` (cross-organization scope, `TenantContextFilter.java:38`). `ADMIN` has no business permission (XD-15).
- Hubs belong only to client organizations. The operator's location is not a hub (D-05).
