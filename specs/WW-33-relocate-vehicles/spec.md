> Status: Draft — review consolidated 2026-12-07, team answers incorporated 2026-12-11; not approved. Pending: human approval of this spec and its plan (QA Manual §2.3), AC2/AC3 rewording (XD-13, PO), Q2, Q4 and Q5 (reviewer decisions, PO), D-07 BR23 wording sync (XD-01), developer contracts with WW-105, WW-116, WW-35, WW-30, WW-87, WW-90.

# Feature Specification: WW-33 — Relocate vehicles between hubs

**Feature branch:** `WW-33-relocate-vehicles`
**Created:** 2026-12-07 | **Review consolidated:** 2026-12-07 | **Status:** Draft, not approved
**Input:** Jira [WW-33](https://work-wheels-tqs.atlassian.net/browse/WW-33) (description updated 2026-12-01), umbrella Xray Test [WW-48](https://work-wheels-tqs.atlassian.net/browse/WW-48), [Product Specification](https://docs.google.com/document/d/18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk/edit) §2.4 FR-O7/FR-O8, §2.6 UC8, §3.2.2, §3.2.4 BR11/BR23, §3.2.7 BR17, §3.3.3; ADR 0003, 0010, 0011, 0013, 0016, 0017; WW-107 decisions D-05, D-07, D-14 (PO decisions recorded in WW-107, PR #80 not merged yet); WW-116 ticket model (open PR #84); WW-35 ticket workflow; cross-cutting register XD-01, XD-03, XD-11, XD-13, XD-14, XD-16, XD-17, XD-20.

Operators create relocation tickets to move one vehicle between two hubs **of the same organization** and assign them to a technician, so vehicles are where demand is. Moving vehicles between organizations is a later, lowest-priority increment and is out of scope (ADR 0017, Jira WW-33 description).

## How to read the labels

Each decision carries exactly one provenance: **Official requirement** (Product Specification, accepted ADR, Jira AC), **PO decision** (WW-107, PR #80 not merged yet), **Reviewer decision** (story author during the review, not PO-approved), **Engineering recommendation**, **Pending PO approval**, or **Developer contract with <story/owner>**. History and reasons are in [review-questions.md](review-questions.md).

## Clarifications

### Session 2026-12-07 (review consolidation)

- **Where the vehicle is during a relocation (Q1=B, XD-13).** OPEN or ASSIGNED: the vehicle stays at its origin hub. When the assigned technician starts the ticket (IN_PROGRESS) the vehicle is in transit and has no current hub. On completion its current hub becomes the destination, after the capacity check. *Reviewer decision, following PO decision D-05.* It contradicts Jira AC2/AC3 as written ("stays at its origin until the relocation is completed"); the proposed rewording below is **Pending PO approval**.
- **Bookings and trips (Q2=A).** The technician cannot start a relocation while the vehicle has a booking that is not finished or cancelled; this story never cancels, changes or reassigns bookings. While in transit the vehicle is at no hub, so it cannot be booked or start a trip. *Reviewer decision, Pending PO approval.*
- **Workflow (Q3).** Relocation reuses the WW-35 ticket workflow OPEN → ASSIGNED → IN_PROGRESS → RESOLVED. A fleet manager creates and assigns; only the assigned technician starts and completes. No second resolution path. *Reviewer decision; Official requirement §3.3.3 ("Repair, relocation and recovery share the ticket workflow"); Developer contract with WW-35 (Nuno Costa).* **PO decision** ([PR #106](https://github.com/Amorim3000/work-wheels/pull/106#issuecomment-7556477692), 2026-12-09): `ASSIGNED → IN_PROGRESS → RESOLVED` is mandatory and the resolve-from-assigned shortcut is removed (WW-35 `b6385dc`), so start and completion always run.
- **Destination full (Q4=A).** Completion is refused with `409 HUB_FULL`; the ticket stays IN_PROGRESS, the vehicle stays at no hub, and completion can be retried. No redirect, no cancellation, no place reserved in advance. *Reviewer decision, Pending PO approval (presented with the AC3 rewording).*
- **Which vehicles (Q5=A).** A relocation can be created and started only for a vehicle that is `AVAILABLE` (active or inactive), allocated to the organization of both hubs, and whose current hub is the origin. `RESERVED`, `IN_USE`, `MAINTENANCE` and `RETIRED` are refused. The active flag is never changed. *Reviewer decision, Pending PO approval.*
- **Repeated requests (Q6).** An identical request for a vehicle with an unresolved relocation returns the existing ticket; a different route is refused. *Reviewer decision; Developer contract with WW-116 (Nuno Costa).*
- **Priority, SLA, blocking (Q7).** WW-116 priorities and SLA apply unchanged (global per-priority defaults for the MVP, PO decision in PR #84, 2026-12-09); a relocation ticket is never blocking (never puts the vehicle in `MAINTENANCE`); relocations are excluded from repair KPIs. *Reviewer decision, consistent with ADR 0013 (Official requirement); Developer contracts with WW-116 and WW-90.*
- **Route storage (Q8).** The route lives in an extension of the WW-116 ticket; ticket statuses and history are not duplicated. *Engineering recommendation; Developer contract with WW-116.*
- **Transactions and locks (Q9, XD-17).** Create, start and complete are each one atomic transaction; a failed step rolls back to the state before that step. Lock order: maintenance advisory lock of the vehicle → ticket → vehicle → hub. The relocation effects run inside the WW-35 transition (`withVehicleLock`), so a refused completion (full destination) rolls the whole transition back: the ticket stays IN_PROGRESS and no history row is written. Idempotency by ticket. *Engineering recommendation; Developer contract with WW-30/31/87/88 owners for the global order; advisory lock and hook agreed with the WW-35 developer ([PR #106](https://github.com/Amorim3000/work-wheels/pull/106#discussion_r4874720605), [PR #106](https://github.com/Amorim3000/work-wheels/pull/106#discussion_r4874721315), 2026-12-10).*
- **List and detail (Q12).** The technician's list shows outstanding work; the detail still returns a resolved relocation to its assigned technician, with its history, so a completed relocation can be checked. *Developer contract with WW-34/WW-35 ([PR #105](https://github.com/Amorim3000/work-wheels/pull/105#discussion_r4874718339)); regression test on the WW-35 branch by its developer.*
- **Location shown (Q13).** Origin, destination and the vehicle's position come from Fleet's `currentHub` (WW-105 FR-021); the telemetry hub is only "last reported" and follows BR5 when stale. *Developer contract with WW-34 ([PR #105](https://github.com/Amorim3000/work-wheels/pull/105#discussion_r4874716944)); BR5 reading confirmed by the PO ([PR #105](https://github.com/Amorim3000/work-wheels/pull/105#issuecomment-7556476795)).*
- **Capacity checks (XD-01, XD-03).** A same-organization relocation changes neither the allocated vehicles `F` nor the capacities `C`, so only BR11 (destination never above its **current** effective capacity) is checked, at completion, through the single WW-105 capacity check. *Official requirement (BR11, BR23, ADR 0011).* D-07 also says BR23 is checked "on relocation"; the Google Doc BR23 wording sync is already pending in PR #80 (D-07 external sync).
- **History (Q10).** Reuse the WW-35 ticket history (actor, time, transitions); the route is part of the ticket. *Reviewer decision.*
- D-14: WW-33 stays in I4. *PO decision recorded in WW-107, PR #80 not merged yet.*
- ADR 0017: moving vehicles between client organizations (FR-O7) has the lowest priority; not in this story. *Official requirement.*
- ADR 0003: booking and relocation lock the same vehicle row. *Official requirement.*

### Proposed rewording of Jira AC2 and AC3 (Pending PO approval, XD-13)

Jira stays as written until the PO approves; Jira is not edited by this spec.

| AC | Current Jira text | Proposed text |
| --- | --- | --- |
| AC2 | The vehicle stays at its origin until the relocation is completed. | The vehicle stays at its origin hub until the assigned technician starts the relocation. From the start until completion it is in transit and at no hub, so it can't be booked or start a trip. |
| AC3 | Completing it moves the vehicle to the destination atomically, respecting the destination's capacity. | Completing it places the vehicle at the destination atomically, respecting the destination's capacity. If the destination is full, completion is refused, the relocation stays in progress and can be completed later. |

Example for the PO: hub A has 10 places and 10 vehicles; hub B has 8 places and 7 vehicles. At 09:00 Carlos starts the relocation of bike 07: A now counts 9/10 (a returning user can take the freed place) and bike 07 shows "in transit". At 09:20 a return fills B (8/8). At 09:30 Carlos tries to complete: refused, hub B full; the ticket stays In progress. At 09:45 a vehicle leaves B; Carlos completes and B counts 8/8.

## User scenarios & testing

### User Story 1 — Create and assign a relocation ticket (Priority: P1)

Inês (fleet operations manager) sees that hub A has idle vehicles and hub B has none. She opens a relocation ticket for one vehicle from hub A to hub B of the same organization and assigns it to Carlos (technician).

**Why this priority:** without the ticket nothing else in the story exists; it reuses the WW-116 ticket model and the WW-35 workflow (§3.3.3).

**Independent test:** with two hubs of one organization and an available vehicle at the first, create a relocation ticket and assign it; the ticket is stored with kind `RELOCATION`, origin and destination, and is `ASSIGNED` to the technician.

**Acceptance scenarios:**

1. *(Jira AC1)* **Given** a fleet manager, an available vehicle whose current hub is A and a hub B of the vehicle's organization, **When** she creates a relocation ticket (vehicle, origin A, destination B) and assigns it to a technician, **Then** the ticket is stored as a relocation ticket with that vehicle, origin and destination, and is assigned to that technician.
2. *(Q6)* **Given** an unresolved relocation of the vehicle from A to B, **When** the same relocation is requested again, **Then** the existing ticket is returned and no second ticket is created; **When** a relocation from A to C is requested, **Then** it is refused with `RELOCATION_ALREADY_OPEN`.

### User Story 2 — Where the vehicle is before and during the relocation (Priority: P1)

**Why this priority:** it defines how hub counts behave, which drives BR11 for everyone else (returns, placements, capacity changes).

**Independent test:** create and assign a relocation; the vehicle is still at A. Start it; the vehicle is at no hub and A counts one fewer.

**Acceptance scenarios:**

1. *(Jira AC2, unchanged part)* **Given** a relocation ticket from A to B that is OPEN or ASSIGNED, **When** the vehicle's location is read, **Then** its current hub is A and both hub counts are unchanged.
2. *(Jira AC2 as proposed, Pending PO approval)* **Given** an ASSIGNED relocation from A to B and a vehicle without unfinished bookings, **When** the assigned technician starts it, **Then** in one transaction the ticket becomes IN_PROGRESS, the vehicle's current hub becomes empty, hub A counts one fewer and hub B is unchanged.
3. *(Q2=A, Pending PO approval)* **Given** an ASSIGNED relocation and a confirmed booking assigned to the vehicle that has not ended, **When** the technician starts it, **Then** the start is refused with `VEHICLE_HAS_BOOKINGS`, the booking is untouched and nothing changes.
4. *(Q2=A)* **Given** a vehicle in transit (relocation IN_PROGRESS), **When** a booking or trip start would use it, **Then** it is not a candidate because it is at no hub (Developer contract with WW-30 and WW-87).
5. *(Q9)* **Given** a relocation already IN_PROGRESS, **When** the start is repeated, **Then** it returns the current state and changes nothing.

### User Story 3 — Complete the relocation atomically (Priority: P1)

**Why this priority:** it is where capacity (BR11) must hold under concurrency.

**Independent test:** complete a started relocation into a hub with one free place; the vehicle's current hub becomes B and B counts one more in the same commit; completing again changes nothing.

**Acceptance scenarios:**

1. *(Jira AC3)* **Given** a relocation IN_PROGRESS to B and B with a free place, **When** the assigned technician completes it, **Then** in one transaction the ticket becomes RESOLVED, the vehicle's current hub becomes B and B counts one more.
2. *(Jira AC3 as proposed, Q4=A, Pending PO approval)* **Given** a relocation IN_PROGRESS to B and B full (count equals its current effective capacity), **When** it is completed, **Then** it is refused with `409 HUB_FULL`, the ticket stays IN_PROGRESS, the vehicle stays at no hub; **When** a place frees and completion is retried, **Then** it succeeds.
3. *(Jira AC5)* **Given** a RESOLVED relocation, **When** completion is repeated (retry after a lost response, or concurrent duplicates), **Then** the vehicle is placed at most once, counts change at most once, no history entry is duplicated, and the repeat returns the resolved relocation without error.
4. *(BR11)* **Given** B with one free place and two relocations in progress to B (or a relocation and a trip return to B), **When** both complete concurrently, **Then** exactly one succeeds and the other gets `HUB_FULL`.

### User Story 4 — A vehicle in an active trip cannot be relocated (Priority: P1)

**Why this priority:** UC8 "Vehicle with an active trip cannot be relocated"; scenario S6.

**Acceptance scenarios:**

1. *(Jira AC4)* **Given** a vehicle in an active trip (`IN_USE`), **When** a fleet manager requests its relocation, **Then** it is refused with `VEHICLE_IN_TRIP` and no ticket is created.
2. *(Jira AC4, at start)* **Given** an ASSIGNED relocation whose vehicle has since started a trip, **When** the technician starts it, **Then** it is refused with `VEHICLE_IN_TRIP` and nothing changes. Trip start and relocation start serialize on the vehicle row lock; exactly one wins.
3. *(Q5=A, Pending PO approval)* **Given** a vehicle that is `RESERVED`, `MAINTENANCE` or `RETIRED`, **When** a relocation is requested or started, **Then** it is refused with `VEHICLE_NOT_RELOCATABLE` and nothing changes.

### Edge cases

- Origin equals destination: `422 VALIDATION_FAILED` (field `destinationHubId`).
- A hub that is not of the vehicle's organization: refused (`409 HUB_NOT_IN_VEHICLE_ORGANIZATION`); for a caller who cannot see the hub or vehicle: `404` (XD-14, BR17).
- Origin is not the vehicle's current hub, or the vehicle has no current hub or is unallocated: refused at creation and at start (`409 ORIGIN_MISMATCH`); placing vehicles at hubs is WW-105.
- A fault reported while the vehicle is in transit (blocking ticket from WW-116 puts it in `MAINTENANCE`): completion does not require `AVAILABLE`; it places the vehicle at the destination (physical truth) and keeps its state, so the real blocker is not cleared. *Reviewer decision (report "points of attention").*
- Vehicle retired while in transit: possible, since a relocating vehicle is `AVAILABLE`. Retirement keeps its allocation (XD-12, PO decision), and WW-91 refuses the removal confirmation while the relocation ticket is unresolved (WW-91 Q16), so the vehicle cannot be deallocated in transit. Completion still requires the destination to be a hub of the vehicle's current organization, otherwise refused with `HUB_NOT_IN_VEHICLE_ORGANIZATION` and the ticket stays IN_PROGRESS. Open, non-blocking (review-questions Q11).
- Completion concurrent with a lowering of B's capacity (WW-105/WW-23): both lock B's hub row; BR11 holds whichever commits first (XD-03, XD-17).
- Failure inside a step: that step rolls back completely; the ticket keeps its previous status and the vehicle its previous hub (XD-13).
- BR23 guarantees a free place somewhere in the organization, not at the chosen destination (XD-01); a full destination is therefore possible and handled by Q4.

## Requirements

### Functional requirements

- **FR-001:** A fleet manager can create a relocation ticket with one vehicle, an origin hub and a destination hub. *Official requirement:* Jira AC1; FR-O8 (Should); UC8; §3.3.3.
- **FR-002:** A relocation ticket is a WW-116 ticket of kind `RELOCATION` (consumed, not redefined) with status, deadline, priority and assignee as in WW-116; its route is stored with it. *Official requirement* (§3.3.3, WW-116 AC1); route storage *Engineering recommendation* (Q8); *Developer contract with WW-116.*
- **FR-003:** Assignment uses the WW-116 assignment unchanged. *Official requirement:* Jira AC1; WW-116 AC3.
- **FR-004:** Origin and destination are different hubs of the organization the vehicle is allocated to. *Official requirement:* Jira description; ADR 0017; BR17.
- **FR-005:** Creation and start accept only a vehicle that is `AVAILABLE` (active or inactive) and whose current hub is the origin; `RESERVED`, `IN_USE`, `MAINTENANCE`, `RETIRED` are refused. The active flag is not changed. *Reviewer decision (Q5=A), Pending PO approval;* `IN_USE` part is *Official requirement* (Jira AC4, UC8).
- **FR-006:** While the ticket is OPEN or ASSIGNED the vehicle's current hub stays the origin. *Official requirement* (Jira AC2) for OPEN/ASSIGNED at origin. The boundary "until start" (instead of AC2's "until completion") is a *Reviewer decision* (Q1=B, XD-13), *Pending PO approval.*
- **FR-007:** Start (ASSIGNED → IN_PROGRESS, by the assigned technician) clears the vehicle's current hub and sets the transit marker `vehicle.relocating_to_hub_id` to the destination in the same transaction, under the vehicle lock, after re-checking FR-005 and FR-008. *Reviewer decision (Q1=B) following PO decision D-05; contradicts Jira AC2 as written → Pending PO approval. Marker: Developer contract with WW-105 (`fleet.api.VehicleHubs.startRelocation`), decided 2026-12-07.*
- **FR-008:** Start is refused with `VEHICLE_HAS_BOOKINGS` while a confirmed booking assigned to the vehicle has not ended; no booking is cancelled, changed or reassigned by this story. *Reviewer decision (Q2=A), Pending PO approval; Developer contract with WW-30 (Afonso Amorim, as WW-30 developer) for the query.*
- **FR-009:** A vehicle in transit is not a candidate for bookings or trip starts, because candidates must be at the booking's hub. *Reviewer decision (Q2=A); consistent with XD-11 "only vehicles currently at the hub"; Developer contract with WW-30 and WW-87.*
- **FR-010:** Completion (IN_PROGRESS → RESOLVED, by the assigned technician) checks that the transit marker equals the destination, then sets the vehicle's current hub to the destination and clears the marker in one transaction, after the BR11 check on the destination's current effective capacity through the single WW-105 capacity check. *Official requirement:* Jira AC3, BR11, ADR 0011, D-05; XD-01, XD-03. Marker check and clearing: *Developer contract with WW-105* (`fleet.api.VehicleHubs.completeRelocation`), decided 2026-12-07.
- **FR-011:** Destination full → `409 HUB_FULL`; ticket stays IN_PROGRESS, vehicle stays at no hub; retry allowed. *Reviewer decision (Q4=A), Pending PO approval.*
- **FR-012:** Completion keeps the vehicle's lifecycle state (a blocker raised in transit stays). It is refused with `VEHICLE_IN_TRIP` if the vehicle is `IN_USE` (defensive; cannot happen if FR-009 holds). *Reviewer decision; Official requirement for AC4.*
- **FR-013:** Repeating start or completion (retry, concurrent duplicates) returns the current state and has no further effect, including no duplicated history. *Official requirement:* Jira AC5; WW-35 AC4.
- **FR-014:** Creation of a relocation for a vehicle with an unresolved relocation: identical route returns the existing ticket (200); different route → `409 RELOCATION_ALREADY_OPEN`. *Reviewer decision (Q6); Developer contract with WW-116.*
- **FR-015:** A relocation ticket is never blocking and never moves the vehicle to `MAINTENANCE`; WW-116 priority and SLA apply. *Reviewer decision (Q7), consistent with ADR 0013.*
- **FR-016:** Only `FLEET_MANAGER` creates and assigns; only the assigned `TECHNICIAN` starts and completes (WW-35 rule "changes by someone else are refused"). Client roles get 403; resources the caller may not see return 404. *Reviewer decision (Q3); Official requirement BR17/ADR 0016; XD-14.*
- **FR-017:** Every refusal returns a stable code (RFC 9457 Problem Details, XD-14) and leaves ticket, vehicle and hub counts unchanged. *Official requirement:* ADR 0016; ADR 0003.
- **FR-018:** Relocation data is tenant-owned with RLS (ENABLE + FORCE) like `vehicle` and the WW-116 ticket. *Official requirement:* BR17, ADR 0016; XD-16.
- **FR-019:** Every transition is recorded in the WW-35 ticket history (actor, time, transition). *Reviewer decision (Q10); Developer contract with WW-35.*

### Key entities

- **Relocation ticket:** WW-116 ticket of kind `RELOCATION` (owner WW-116) plus its route (origin hub, destination hub), owned by this story. Status and history are the ticket's (WW-35).
- **Vehicle** (owner fleet; `currentHub` added by WW-105, D-05): optional current hub, lifecycle state, active flag, allocated organization.
- **Hub** (owner organization, WW-105): physical and effective capacity (XD-03); occupancy = vehicles whose current hub is the hub (XD-13).
- **Booking / trip** (owner booking, WW-30/WW-87/WW-88): an active trip appears in fleet as `IN_USE`.

## Success criteria

- **SC-001:** Start and completion each change ticket status, `currentHub` and the affected hub count in one commit; no intermediate committed state is observable.
- **SC-002:** N concurrent completions into a hub with one free place: exactly one succeeds; the hub count never exceeds its effective capacity; the others get `HUB_FULL`.
- **SC-003:** N concurrent completions (or starts) of the same relocation: one effect, one history entry, all calls return the current state.
- **SC-004:** Relocation start racing a trip start or a booking on the same vehicle: exactly one wins; never a booking or trip on a vehicle in transit.
- **SC-005:** Two-tenant test: client roles of A and B cannot create, read, start or complete relocations; an operator cannot route an A vehicle to a B hub.

## Out of scope / owned by other stories

- Moving vehicles **between organizations** (FR-O7): ADR 0017, later increment. Allocation: WW-13.
- Hubs, capacities, `currentHub`, initial placement, the BR11/BR23 check: **WW-105** (XD-01, XD-13).
- Ticket model, opening, assignment, SLA, operator list, RLS on tickets: **WW-116** (PR #84).
- Ticket transitions IN_PROGRESS/RESOLVED, their actor rule and history: **WW-35**; technician task list: **WW-34**.
- Trip start/end: **WW-87**/**WW-88**; bookings and reassignment: **WW-30** (XD-11). This story never reassigns bookings.
- Repair KPIs: **WW-90** (must exclude relocation tickets).
- Changing the destination of an unresolved relocation, cancelling a relocation, several vehicles per ticket, rebalancing suggestions: not requested.

## Dependencies

**Consumed:**

| Contract | Owner | Status on 2026-12-07 | Provenance |
| --- | --- | --- | --- |
| Hub data, `currentHub`, the one capacity check (BR11) with hub lock, `Propagation.MANDATORY` | WW-105 | Spec in review; not on main | Developer contract with WW-105 |
| Ticket model, kind `RELOCATION`, open, assign, unresolved uniqueness, RLS, migration V9 | WW-116 (Nuno Costa) | Open PR #84 (head `de0866e`) | Developer contract with WW-116 |
| Transitions IN_PROGRESS/RESOLVED, assigned-technician rule, history; kind-specific effect hook `onStart`/`onResolve` inside `withVehicleLock` (the WW-35 developer adds the interface, no-op for REPAIR, when WW-33 starts; WW-33 implements it for `RELOCATION`) | WW-35 (Nuno Costa) | PR #106 open | Developer contract with WW-35, agreed 2026-12-10 |
| "Vehicle has an unfinished booking" query; candidates only at the booking's hub; vehicle row lock (ADR 0003) | WW-30 (Afonso Amorim, WW-30 developer) | Not started | Developer contract with WW-30 |
| Trip start requires the vehicle at the booking's hub; `IN_USE` transition | WW-87 | Not started | Developer contract with WW-87 |
| Exclude relocation tickets from repair KPIs | WW-90 | Not started | Developer contract with WW-90 |

**Provided:**

| Contract | Consumers | Shape |
| --- | --- | --- |
| Create relocation (REST) and read route | Operator UI, WW-34 | [contracts/relocation-api.md](contracts/relocation-api.md) |
| Relocation effects on start and completion, called by the WW-35 transitions for kind `RELOCATION` | WW-35 | [contracts/fleet-relocation-port.md](contracts/fleet-relocation-port.md) |

## Assumptions

- WW-105, WW-116 and WW-35 are merged before WW-33 implementation (Jira: WW-105 and WW-116 block WW-33; WW-35 is an added functional dependency). Booking-related checks (FR-008, FR-009) need WW-30; until it exists there are no bookings, and WW-33 integrated acceptance is not declared before those contracts exist.
- Synthetic data only.
