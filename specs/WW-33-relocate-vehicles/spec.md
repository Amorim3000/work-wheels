> Status: Draft for review, not approved. Prepared 2026-12-07.

# Feature Specification: WW-33 — Relocate vehicles between hubs

**Feature branch:** `WW-33-relocate-vehicles`
**Created:** 2026-12-07 | **Status:** Draft for review, not approved
**Input:** Jira [WW-33](https://work-wheels-tqs.atlassian.net/browse/WW-33) (description updated 2026-12-01), umbrella Xray Test [WW-48](https://work-wheels-tqs.atlassian.net/browse/WW-48), [Product Specification](https://docs.google.com/document/d/18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk/edit) (Drive revision 2026-11-30) §2.4 FR-O7/FR-O8, §2.6 UC8, §3.2.2, §3.2.4 BR11/BR23, §3.2.7 BR17, §3.3.3; ADR 0003, 0011, 0013, 0016, 0017; WW-107 decisions D-05 and D-14 (tier b, unmerged PR #80); WW-116 ticket model (open PR #84, not merged).

Operators create relocation tickets to move a vehicle between two hubs **of the same organization** and assign them to a technician, so vehicles are where demand is. Moving vehicles between organizations is a later, lowest-priority increment and is out of scope (ADR 0017, Jira WW-33 description).

Decision tiers used below: **(a)** on main (approved); **(b)** decided by the PO in WW-107, recorded only in unmerged PR #80; **(c)** still open. Every open product decision stays marked `[NEEDS CLARIFICATION]` and is explained in [review-questions.md](review-questions.md).

## Clarifications

Only decisions that are actually approved are recorded here.

- D-05 (tier b): "Each vehicle has an optional `currentHub`. While it is in use or in transit, a vehicle has no current hub. A hub's capacity counts only the vehicles whose current hub is that hub. Vehicles not yet placed at a hub may stay at the operator's location. A vehicle's current hub (where it is) is distinct from the organization it is allocated to."
- D-14 (tier b): WW-33 stays in I4 (Jira description of 2026-12-01; see inconsistency I1 in review-questions.md).
- ADR 0017 (tier a): moving vehicles between client organizations (FR-O7) has the lowest priority; it is not part of this story.
- ADR 0011 (tier a): hub capacity validation happens on vehicle allocation, **relocation**, capacity changes and trip end; capacity is a hard limit.
- ADR 0003 (tier a): booking and relocation both lock the vehicle row.

No other product decision for this story is approved. In particular the meaning of "in transit" for a relocation is **not** decided (Q1).

## User scenarios & testing

### User Story 1 — Create and assign a relocation ticket (Priority: P1)

Inês (fleet operations manager) sees that hub A has idle vehicles and hub B has none. She opens a relocation ticket for one vehicle from hub A to hub B of the same organization and assigns it to Carlos (technician).

**Why this priority:** without the ticket nothing else in the story exists; it reuses the WW-116 ticket workflow (Spec §3.3.3).

**Independent test:** with two hubs of one organization and an available vehicle at the first, create a relocation ticket and assign it; the ticket is stored with kind relocation, origin and destination, and is `Assigned` to the technician.

**Acceptance scenarios:**

1. *(Jira AC1)* **Given** a fleet manager, a vehicle at hub A and a hub B of the vehicle's organization, **When** she creates a relocation ticket (vehicle, origin hub A, destination hub B) and assigns it to a technician, **Then** the ticket is stored as a relocation ticket with that vehicle, origin and destination, and it is assigned to that technician.

### User Story 2 — The vehicle stays at its origin until completion (Priority: P1)

While the relocation has not been completed, the system keeps the vehicle at its origin hub.

**Why this priority:** it is the invariant that makes completion the only moment the location changes, and it defines how hub counts behave in the meantime.

**Independent test:** create (and assign) a relocation ticket; before completion, the vehicle's current hub is still the origin and the destination's count is unchanged.

**Acceptance scenarios:**

1. *(Jira AC2)* **Given** a relocation ticket from hub A to hub B that has not been completed, **When** the vehicle's location is read, **Then** the vehicle's current hub is still hub A. [NEEDS CLARIFICATION: D-05 says a vehicle "in transit" has no current hub; it is not decided whether a relocation puts the vehicle "in transit" before completion (for example when the technician starts the ticket), which would make this scenario false between start and completion. See Q1.]

### User Story 3 — Complete the relocation atomically (Priority: P1)

When the relocation is completed, the vehicle moves from origin to destination in one step, never exceeding the destination's capacity, and repeating the completion has no further effect.

**Why this priority:** it is the only change of location and the place where capacity (BR11) and the aggregate invariant (BR23) must hold under concurrency.

**Independent test:** complete a relocation into a hub with one free place; the vehicle's current hub becomes the destination, origin count drops by one and destination count rises by one in the same commit; completing again changes nothing.

**Acceptance scenarios:**

1. *(Jira AC3)* **Given** a relocation ticket from hub A to hub B and hub B with a free place, **When** the relocation is completed, **Then** the vehicle's current hub changes from A to B atomically: hub A counts one vehicle fewer and hub B one more, with no state in which the vehicle is counted at both or neither.
2. *(Jira AC3, capacity part)* **Given** a relocation ticket to hub B and hub B full (its count equals its effective capacity), **When** the relocation is completed, **Then** the completion is refused with a stable reason code and the vehicle's current hub is unchanged. [NEEDS CLARIFICATION: what happens to the ticket and to a vehicle that is physically at hub B after a refused completion is not decided. See Q4.]
3. *(Jira AC5)* **Given** a relocation that has already been completed, **When** it is completed again (repeat, retry after a lost response, or two concurrent completions), **Then** the vehicle is moved at most once, hub counts change at most once, and the repeat returns the completed relocation without an error.

### User Story 4 — A vehicle in an active trip cannot be relocated (Priority: P1)

**Why this priority:** safety and booking integrity (UC8 "Vehicle with an active trip cannot be relocated", Spec scenario S6).

**Independent test:** with a vehicle whose trip is in progress, try to create a relocation ticket and try to complete one; both are refused and nothing changes.

**Acceptance scenarios:**

1. *(Jira AC4)* **Given** a vehicle in an active trip, **When** a fleet manager requests its relocation, **Then** the request is refused with a stable reason code and no relocation ticket is created.
2. *(Jira AC4, at completion)* **Given** an open relocation ticket whose vehicle has since started a trip, **When** the relocation is completed, **Then** completion is refused with the same reason code and the vehicle's current hub is unchanged. [NEEDS CLARIFICATION: whether a trip can start at all on a vehicle with an open relocation ticket depends on Q2.]

### Edge cases

- Origin equals destination: refused as invalid input (no movement is possible).
- Destination hub belongs to another organization than the vehicle's allocation: refused; cross-organization relocation is out of scope (ADR 0017, Jira description). A client-scoped caller must not learn that another organization's hub exists (BR17, ADR 0016).
- Origin hub is not the vehicle's current hub at creation. [NEEDS CLARIFICATION: Q5.]
- Vehicle with no current hub (at the operator's location, D-05) or unallocated (no organization). [NEEDS CLARIFICATION: Q5. Placement of unplaced vehicles is WW-105/WW-13.]
- Vehicle that is `Reserved`, in `Maintenance`, inactive or `Retired`. `Retired` is already refused by the WW-116 ticket opening (PR #84 `TicketService.open`). Others: [NEEDS CLARIFICATION: Q5 and Q2.]
- A second relocation request for a vehicle that already has an unresolved relocation ticket: the WW-116 unique index (vehicle, fault category) returns the existing ticket, and a different destination would be silently ignored. [NEEDS CLARIFICATION: Q6.]
- Two relocations completed concurrently into the last free place of a hub: at most one succeeds (BR11; PR #80 review point 3, tier c).
- Relocation completion concurrent with a trip return to the same hub's last place (WW-88): at most one takes the place (BR11, ADR 0011).
- Relocation completion concurrent with a trip start or booking on the same vehicle: serialized by the vehicle row lock (ADR 0003, Spec §3.2.2); whichever commits first decides the other's outcome.
- Completion while the destination hub's effective capacity is being lowered (WW-105/WW-23): the capacity change and the completion must not both commit if together they break BR11 or BR23 (ADR 0011; tier c point 3).
- Failure between moving the vehicle and recording the completion: a retry must finish the completion without moving the vehicle twice (AC5).

## Requirements

### Functional requirements

- **FR-001:** A fleet manager (operator role) can create a relocation ticket with a vehicle, an origin hub and a destination hub. Source: Jira AC1; FR-O8 (Should); UC8; Spec §3.3.3 "Repair, relocation and recovery share the ticket workflow".
- **FR-002:** A relocation ticket is a WW-116 maintenance ticket of kind `RELOCATION` (consumed, not redefined); it has the ticket's status, deadline, assignee and tenant scope as defined by WW-116. Source: Spec §3.3.3; WW-116 AC1 (kind repair, relocation or recovery); ownership matrix (WW-116 owns tickets). The priority, SLA deadline and blocking flag that WW-116 requires for every ticket: [NEEDS CLARIFICATION: which apply to a relocation and with which values. See Q7.]
- **FR-003:** A relocation ticket can be assigned to a technician through the WW-116 assignment (consumed). Source: Jira AC1; WW-116 AC3.
- **FR-004:** Origin and destination must be different hubs, and both must belong to the organization the vehicle is allocated to. Source: Jira description ("between hubs of the same organization"); ADR 0017; BR17.
- **FR-005:** Until the relocation is completed, the vehicle's current hub remains the origin hub, and the origin hub keeps counting it. Source: Jira AC2; D-05 (tier b). [NEEDS CLARIFICATION: interaction with D-05 "in transit has no current hub", Q1.]
- **FR-006:** Completing a relocation changes the vehicle's current hub from origin to destination in one atomic operation: the origin count decreases and the destination count increases in the same commit. Source: Jira AC3; D-05 (tier b); ADR 0011; WW-119 scenario 8.
- **FR-007:** Completion is refused, with nothing changed, when the destination hub has no free place under its effective capacity. Source: Jira AC3; BR11; ADR 0011 (validation on relocation); WW-105 capacity check (consumed).
- **FR-008:** Completion respects the BR23 aggregate invariant through the single WW-105 check (consumed, not reimplemented). Source: ADR 0011, D-07 (tier b, discarded as a product question because BR23 is checked on relocation), ownership matrix. Note: a same-organization relocation changes neither the organization's allocated vehicles nor its hubs' effective capacities, so it cannot break BR23 by itself; the check is still required because ADR 0011 names relocation and because a concurrent capacity change must not interleave (tier c, PR #80 review point 3).
- **FR-009:** A relocation request for a vehicle in an active trip is refused with a stable reason code and creates nothing; completion re-checks the same condition under the vehicle row lock and is refused if the vehicle is in an active trip. Source: Jira AC4; UC8; US13 summary; ADR 0003; Spec §3.2.2 ("Relocation locks the same vehicle").
- **FR-010:** Completing the same relocation more than once (repeat, retry or concurrent) moves the vehicle at most once and returns the already-completed relocation. Source: Jira AC5; WW-48 scenario 6.
- **FR-011:** Relocation completion and booking/trip operations on the same vehicle are serialized by the same vehicle row lock. Source: ADR 0003 ("Booking and relocation both lock the vehicle row"); Spec §3.2.2; Jira description.
- **FR-012:** Only operator roles may create, assign or complete relocations; client roles (client manager, employee) are refused (403), and resources of another organization are not revealed (404). Source: BR17; ADR 0016; FR-O8 actor (operator); WW-116 role gate (`FLEET_MANAGER`). Which role completes: [NEEDS CLARIFICATION: Q3.]
- **FR-013:** The completion step is: [NEEDS CLARIFICATION: whether completion is the WW-35 ticket resolution of a relocation ticket (technician marks it resolved) or a separate operator action owned here, and which ticket status results. See Q3.]
- **FR-014:** Bookability of the vehicle while a relocation ticket is unresolved, and the effect of completion on future bookings already assigned to the vehicle at the origin hub: [NEEDS CLARIFICATION: Q2. Interacts with WW-30 booking and ADR 0013 maintenance state.]
- **FR-015:** Every refusal returns a stable reason code and leaves vehicle, hub counts and ticket unchanged. Source: ADR 0003 (reason codes), ADR 0016 (API conventions), Spec §3.2.2 ("assert … stable refusal codes").
- **FR-016:** Relocation data is tenant-owned and protected by the row-level-security safety net. Source: BR17; ADR 0016; V7 pattern.

### Key entities

- **Relocation ticket:** a WW-116 maintenance ticket of kind `RELOCATION` (owner WW-116) plus its route: vehicle, origin hub, destination hub, and completion (when and by whom, once). The route and completion are what this story adds.
- **Vehicle** (owner fleet; `currentHub` added by WW-105 per D-05): optional current hub, lifecycle state, active flag, allocated organization.
- **Hub** (owner organization, WW-105): organization, physical capacity, effective capacity, current count.
- **Trip** (owner booking, WW-87/WW-88, not yet existing): "active trip" = a trip `InProgress` or `Overdue` (Spec §3.3.2). Exposed to fleet as the vehicle state `IN_USE` (WW-87 adds the transition on `FleetApi`).

## Success criteria

- **SC-001:** In an integration test against real PostgreSQL, completing a relocation leaves origin count −1 and destination count +1 in the same transaction, and no intermediate committed state is observable (AC3).
- **SC-002:** With N concurrent completions (independent transactions, synchronized start) targeting a hub with one free place, exactly one succeeds; the hub count never exceeds its effective capacity; every other attempt returns the capacity reason code (AC3, BR11).
- **SC-003:** With N concurrent completions of the same relocation, the vehicle is moved exactly once and every call returns the completed relocation (AC5).
- **SC-004:** A relocation request or completion for a vehicle in an active trip is refused with the stable reason code in 100% of runs, including when the trip start and the completion race (AC4).
- **SC-005:** The two-tenant test shows that client roles of organization A and B cannot create, read or complete relocations, and an operator cannot relocate an A vehicle to a B hub (BR17).
- **SC-006:** Before completion, reading the vehicle returns the origin as current hub (AC2), pending Q1.

## Out of scope / owned by other stories

- Moving vehicles **between organizations** (FR-O7 second half): later lowest-priority increment, ADR 0017. Allocation of vehicles to organizations: WW-13.
- Hubs, capacities, `currentHub`, the BR11/BR23 check, the hub lock (F12) and the seed: **WW-105**.
- Ticket model, opening, assignment, SLA, operator ticket list, RLS on tickets: **WW-116** (PR #84, open).
- Technician's own task list (WW-48 scenario 2 "their task list includes it"): **WW-34**. Ticket status changes `InProgress`/`Resolved`: **WW-35**.
- Trip start (`IN_USE`), trip end and returns: **WW-87**, **WW-88**. Booking and its vehicle lock, reassignment of future bookings: **WW-30** (with WW-91 proposing the reassignment operation).
- Business KPIs (relocation tickets must not count toward mean time to repair, which counts fault tickets only, ADR 0013): **WW-90**.
- Rebalancing suggestions or automatic relocation: not requested anywhere.
- Relocating several vehicles in one ticket: Jira AC1 names one vehicle; see inconsistency I3.

## Dependencies

**Consumed (cite the owner; shapes are not redefined here):**

| Contract | Owner | Status on 2026-12-07 |
| --- | --- | --- |
| `organization.api` hub query (id, organization, effective capacity, current count) | WW-105 | Not on main; "publish on day 1" |
| BR11/BR23 capacity check, implemented once, enforced atomically under the hub lock (F12) | WW-105 | Not on main; F12 open (tier c) |
| Vehicle `currentHub` stored by fleet (D-05) | WW-105 | Not on main; `vehicle` table has no hub column (V1, V5) |
| Ticket model with kind `RELOCATION`, open, assign, unresolved-uniqueness, RLS, `FleetApi.findById`/`VehicleSnapshot`, migration V9 | WW-116 | Open PR #84 (head `de0866e`), review "ready to approve once the docs are updated"; may change before merge |
| Vehicle `IN_USE` transition on `FleetApi` (active trip signal) | WW-87 | Not started |
| Ticket transitions `InProgress`/`Resolved` | WW-35 | Not started (only if Q3 makes completion = resolution) |
| `booking.api` reassignment of future bookings | WW-30 (WW-91 proposes, "to agree") | Not started (only if Q2 requires it) |
| Booking's vehicle row lock (ADR 0003) | WW-30 | Not started; fleet uses optimistic `@Version` only today |

**Provided (owned by this story):**

| Contract | Consumers | Shape |
| --- | --- | --- |
| Relocation REST resource (create, read, complete) | Operator UI (ticket page of WW-116), WW-34 list (reads the route) | [contracts/relocation-api.md](contracts/relocation-api.md), proposed |
| `FleetApi` operation that moves a vehicle's current hub for a relocation, atomically and idempotently | maintenance module (this story) | [contracts/fleet-relocation-port.md](contracts/fleet-relocation-port.md), proposed |
| Relocation reason codes | UI, Cucumber, QA | In the REST contract |

## Assumptions

- WW-105 and WW-116 merge before WW-33 implementation starts; until then implementation is blocked (Jira links: WW-105 and WW-116 block WW-33).
- Synthetic data only (constitution principle 5).
