> Status: Draft — review consolidated 2026-12-07; not approved. This file is history: original questions are kept as written; each has an "Outcome (2026-12-07)" block.

# WW-33 — Open decisions and inconsistencies

Each section is one open decision. Recommendations are **recommendations only**, not decisions. Blocking levels: *blocks the spec* (an acceptance scenario cannot be written unambiguously), *blocks implementation* (the spec can be reviewed but code cannot start), *non-blocking*.

## Q1. When does a relocated vehicle leave its origin? ("in transit" vs AC2)

**Context and source.** Jira AC2: "The vehicle stays at its origin until the relocation is completed." D-05 (tier b, PR #80): "While it is in use **or in transit**, a vehicle has **no** current hub. A hub's capacity counts only the vehicles whose current hub is that hub." The only way a vehicle can be "in transit" (as opposed to "in use") is a relocation, so D-05 implies a relocation phase with no current hub. The PR #80 vehicle lifecycle diagram (`i4/vehicle-lifecycle.mmd`) has no relocation transition and `VehicleState` (`fleet/domain/VehicleState.java:4-9`) has no transit state, so "in transit" would be a location fact (empty `currentHub`), not a lifecycle state. Spec Appendix B already listed "whether Hub–Vehicle denotes assigned hub or occupancy in transit" as an open PO question. PR #80 review point 3 (tier c, open) requires the capacity invariant to hold consistently across allocation, relocation, capacity changes and returns.

**Why it matters.** Blocks AC2 (US2 scenario 1) and the exact shape of AC3 (does completion move from A to B, or from "no hub" to B?). It decides whether the origin keeps counting the vehicle, whether the origin's place can be taken by a return while the vehicle is on the road, and how many capacity checks there are.

**Alternatives.**
- **A. No transit phase in the system.** `currentHub` stays the origin until completion; completion switches A→B in one transaction. "In transit" in D-05 then applies only to trips. *For:* literal reading of AC2 and AC3, one atomic step, one capacity check, simplest concurrency. *Against:* while the technician is driving, the origin counts a vehicle that is not there (conservative: the origin looks fuller than it is) and the destination may fill up meanwhile, so completion can be refused with the vehicle physically at B (see Q4).
- **B. Transit starts when the technician starts the ticket** (WW-35 `InProgress`): `currentHub` becomes empty at start (origin frees a place), and completion sets B. *For:* matches D-05 literally and the physical world. *Against:* contradicts AC2 as written unless AC2 is reworded ("stays at its origin until the relocation starts"); two state changes, each needing the vehicle lock; depends on WW-35; the destination still may fill during transit.
- **C. A + reserved place at the destination.** As A, but an unresolved relocation counts as one place at the destination from assignment (or creation). *For:* completion cannot be refused for capacity. *Against:* counts the vehicle at two hubs at once, which D-05 ("capacity counts only the vehicles whose current hub is that hub") does not allow; needs a WW-105 contract change.

**Recommendation.** A, because it satisfies AC2 and AC3 as written with a single atomic transition, and D-05 stays true (no relocation ever leaves a vehicle hub-less). Ask the PO to confirm that "in transit" in D-05 then has no producer in I4, and record the decision in WW-107/PR #80 text.

**Blocking:** blocks the spec (AC2/AC3). **Who decides:** PO (D-05 is a PO decision).

**Outcome (2026-12-07).** Decision: **B** — OPEN/ASSIGNED keep the vehicle at the origin; the technician's start (IN_PROGRESS) clears `currentHub`; completion sets the destination after BR11. The earlier recommendation A is superseded. Provenance: **Reviewer decision** following **PO decision** D-05 (WW-107, PR #80 not merged yet); cross-cutting XD-13. Evidence: D-05 "while it is in use or in transit, a vehicle has no current hub"; review report 2026-12-07; register XD-13. Jira AC2/AC3 contradict it as written, so their rewording is **Pending PO approval** (proposed text and example in spec.md). Status: Decided by reviewer, pending PO approval; blocks implementation of the start step, not the spec. Owner: PO (Afonso Amorim).

## Q2. Is the vehicle bookable while a relocation ticket is unresolved? What happens to its future bookings?

**Context and source.** Jira description and ADR 0003: relocation and booking lock the same vehicle row; Spec §3.2.2. ADR 0010: the user books a hub and a type, the system assigns the vehicle and may swap it for an equivalent at the same hub until the trip starts. ADR 0013: only blocking faults make a vehicle unavailable; deactivation must not become `Maintenance` ("mixes planned downtime with faults"); MTTR counts fault tickets only. PR #84 lets an operator flag any ticket, including a relocation, as blocking, which puts the vehicle in `MAINTENANCE` (`TicketService.applyBlock`). D-15 (tier b): the vehicle becomes `Reserved` when the booking window opens.

**Why it matters.** Blocks FR-014 and AC4 at completion: if the vehicle stays bookable, a booking at the origin may already be assigned to it for a time after the relocation; if it is not bookable, the mechanism (a state? a flag? a booking-side check?) touches WW-30 and ADR 0013.

**Alternatives.**
- **A. Bookable until completion; at completion, future bookings assigned to it at the origin are moved to an equivalent vehicle there** through the `booking.api` reassignment (WW-30/WW-91, D-17); completion is refused while the vehicle is `Reserved` or `IN_USE`. *For:* AC2 consistent (it is at the origin and usable), no idle vehicle, reuses an existing contract. *Against:* depends on the reassignment operation ("to agree" with the booking owner); if no equivalent exists the user is notified (ADR 0013 rule for deactivation) — needs PO confirmation that the same rule applies.
- **B. Not offered from ticket creation (or assignment), without becoming `Maintenance`:** booking/search exclude vehicles with an unresolved relocation (a `fleet.api` or `maintenance.api` query consumed by WW-29/WW-30). Existing future bookings are reassigned at ticket creation. *For:* no surprise at completion. *Against:* the vehicle idles until the technician arrives; adds a cross-module check to the booking path (SLO2/SLO3 budget).
- **C. Operator choice through the blocking flag (PR #84 as is).** *For:* no new code. *Against:* puts a healthy vehicle in `Maintenance`, which ADR 0013 rejected for planned downtime, and distorts availability KPIs (WW-90).

**Recommendation.** A, with completion refused while the vehicle is `Reserved` or `IN_USE` (both under the vehicle lock), and relocation tickets created non-blocking. It keeps the vehicle useful, keeps ADR 0013 intact, and reuses the reassignment contract instead of inventing a new availability rule. Until WW-30 exists, there are no bookings, so the reassignment call is a no-op; the dependency must still be agreed.

**Blocking:** blocks implementation of completion (spec FR-014 marked). **Who decides:** PO (availability behaviour), with the booking owner (WW-30) for the contract.

**Outcome (2026-12-07).** Decision: **Q2=A as labelled in the review report** (a new option, not option A above) — the technician cannot start a relocation while the vehicle has a confirmed booking that has not ended; this story never cancels, changes or reassigns bookings (`409 VEHICLE_HAS_BOOKINGS`). While in transit the vehicle is at no hub, so it cannot be booked or start a trip. Before the start the vehicle stays bookable. The original options A (reassign at completion), B (exclude from ticket creation) and C (blocking flag) are not adopted. Provenance: **Reviewer decision, Pending PO approval**; Developer contract with WW-30 (Afonso Amorim as WW-30 developer: booking query and "candidate must be at the booking's hub", consistent with XD-11) and WW-87 (trip start). Evidence: review report; ADR 0003 (shared vehicle lock); ADR 0013 (no `Maintenance` for planned work). Status: Decided by reviewer, pending PO approval; blocks implementation of start. Example for the PO: bike 07 has a booking tomorrow 10:00–11:00 at hub A; today the technician cannot start moving it to B until that booking ends or is cancelled by its owner.

## Q3. Who completes a relocation, and how does it map to ticket statuses?

**Context and source.** Jira AC3/AC5 say "completing it"; the ownership matrix gives WW-33 "completion moving `currentHub` atomically and idempotently". WW-116 statuses are `OPEN`, `ASSIGNED`, `IN_PROGRESS`, `RESOLVED`; the transitions to `IN_PROGRESS` and `RESOLVED` belong to WW-35 (PR #84 `TicketStatus.java` comment). Spec §3.3.3: "Assigned identifies a technician; InProgress precedes Resolved … Repair, relocation and recovery share the ticket workflow, with different vehicle and booking effects."

**Why it matters.** Blocks FR-012/FR-013, the REST contract, and the order of WW-33 vs WW-35.

**Alternatives.**
- **A. Completion = WW-35 resolution of a relocation ticket by the assigned technician.** WW-35's resolve calls this story's completion port for kind `RELOCATION`. *For:* one workflow (§3.3.3), technician confirms where the vehicle is. *Against:* WW-33 cannot be accepted before WW-35; two stories edit the resolve path.
- **B. WW-33 owns a "complete relocation" operation** (technician assigned or fleet manager) that moves the vehicle and sets the ticket `RESOLVED` itself; WW-35 later refuses generic resolution of relocation tickets or delegates to it. *For:* WW-33 is independently deliverable in I4. *Against:* two resolution paths until WW-35 aligns.
- **C. Fleet manager completes** (operator confirms after the technician reports). *For:* simplest authorization (`FLEET_MANAGER` only, as PR #84). *Against:* extra manual step; the technician is the one at the hub.

**Recommendation.** B, callable by the assigned technician and by a fleet manager, so the story can be delivered and tested in I4 without waiting for WW-35; WW-35 then delegates `RELOCATION` resolution to it. Whether `IN_PROGRESS` must precede completion follows from Q1 (not needed under Q1-A).

**Blocking:** blocks the spec (FR-013). **Who decides:** PO (who may complete), team (WW-33/WW-35 split).

**Outcome (2026-12-07).** Decision: reuse the WW-35 workflow OPEN → ASSIGNED → IN_PROGRESS → RESOLVED. Fleet manager creates and assigns (WW-116); only the assigned technician starts and completes (WW-35 rule). WW-35's transitions call WW-33's relocation effects for kind `RELOCATION` in the same transaction; WW-33 adds no transition endpoint. The earlier recommendation B (own completion operation, also callable by the fleet manager) is superseded. Provenance: **Reviewer decision**; **Official requirement** §3.3.3 ("Repair, relocation and recovery share the ticket workflow"); **Developer contract with WW-35** (Nuno Costa). Status: Decided by reviewer; WW-35 becomes a functional dependency (WW-33 cannot be accepted before it). Not blocking the spec.

## Q4. Destination full at completion

**Context and source.** AC3 "respecting the destination's capacity"; BR11 hard limit; ADR 0011. Under Q1-A the destination can fill up while the vehicle is on the road.

**Why it matters.** Blocks US3 scenario 2's "Then" beyond "refused, nothing changed": ticket status afterwards, and where the system says the vehicle is.

**Alternatives.**
- **A. Refuse; ticket stays unresolved; operator changes the destination** (edit the route of an unresolved ticket) or waits. *For:* invariant always holds. *Against:* needs a "change destination" operation (not in Jira).
- **B. Refuse; operator cancels the relocation and opens a new one.** *For:* no edit operation. *Against:* ticket cancellation does not exist in WW-116 (no `CANCELLED` status).
- **C. Prevent it: check at creation as well, and reserve the place** (Q1-C). See Q1 for why this conflicts with D-05.

**Recommendation.** Check capacity at creation too (early, non-binding refusal, gives the operator a fast answer) and at completion (binding); on refusal at completion, A. Note: B needs a WW-116 status that does not exist.

**Blocking:** blocks implementation. **Who decides:** PO.

**Outcome (2026-12-07).** Decision: **A (adjusted)** — completion into a full destination is refused with `409 HUB_FULL`; the ticket stays IN_PROGRESS; `currentHub` stays null; completion can be retried. No redirect, no destination edit, no cancellation, no capacity check at creation, no place reserved in advance. The earlier "check at creation too" and "change the destination" parts are dropped (KISS; no such operation requested). Provenance: **Reviewer decision, Pending PO approval** (presented with the AC3 rewording); XD-13. Evidence: BR11 hard limit, ADR 0011; BR23 guarantees a place somewhere in the organization, not at the chosen hub (XD-01). Known limitation shown to the PO: while refused, the vehicle may physically be at B but counted nowhere. Status: Decided by reviewer, pending PO approval.

## Q5. Which vehicles can be relocated, and must the origin be the current hub?

**Context and source.** AC1 lists vehicle, origin and destination as inputs, but nothing says the origin must be where the vehicle is. D-05: a vehicle may have no current hub (operator's location) and may be unallocated. WW-48 scenario 5 mentions a "safety blocker". PR #84 refuses tickets for `RETIRED` vehicles.

**Why it matters.** Edge cases in spec; validation rules and reason codes.

**Alternatives.**
- **A. Strict:** origin must equal the current hub; the vehicle must be allocated, active or inactive, and in `AVAILABLE` or `MAINTENANCE` (moving a faulty vehicle to a repair point is plausible). *For:* AC2 is meaningful only if the origin is where the vehicle is. *Against:* `MAINTENANCE` relocation mixes with repair tickets (two unresolved tickets for one vehicle are allowed by PR #84 since categories differ).
- **B. Strict and `AVAILABLE` only.** *For:* simplest. *Against:* blocked vehicles cannot be moved for repair.
- **C. Origin omitted from input, taken from the current hub.** *For:* no mismatch possible. *Against:* deviates from AC1's wording (vehicle, origin, destination).

**Recommendation.** A for the origin and allocation rule; PO to choose between `AVAILABLE` only and `AVAILABLE`+`MAINTENANCE`. Vehicles with no current hub are out of scope (placement is WW-105/WW-13).

**Blocking:** blocks implementation (validation). **Who decides:** PO.

**Outcome (2026-12-07).** Decision: **Q5=A as labelled in the review report** (it equals option B above: `AVAILABLE` only, not option A's `AVAILABLE`+`MAINTENANCE`) — create and start only for vehicles `AVAILABLE` (active or inactive), allocated to the organization of both hubs, with current hub = origin. Refuse `RESERVED`, `IN_USE`, `MAINTENANCE`, `RETIRED` (`VEHICLE_IN_TRIP` / `VEHICLE_NOT_RELOCATABLE`), and origin mismatch or no hub (`ORIGIN_MISMATCH`). The active flag is never changed. Completion does not require `AVAILABLE`: a fault raised during transport keeps `MAINTENANCE` and the vehicle is still placed at the destination. Provenance: **Reviewer decision, Pending PO approval** (narrows what can be moved: a faulty vehicle cannot be moved to a repair point through a relocation ticket). Evidence: review report; WW-48 sc. 5 "safety blocker". Status: Decided by reviewer, pending PO approval.

## Q6. Second relocation request for the same vehicle

**Context and source.** PR #84: one unresolved ticket per (vehicle, fault category), enforced by `uq_ticket_unresolved`; a relocation uses `RELOCATION` as category, so a second relocation request returns the existing ticket with outcome `EXISTING` (or `ESCALATED`). The new request's destination would be silently dropped.

**Why it matters.** A silent success with a different destination is a lost update.

**Alternatives.** A. Refuse with a reason code when the route differs, return the existing ticket when it is identical (idempotent repeat). B. Accept PR #84 behaviour as is. C. Replace the route of the unresolved ticket.

**Recommendation.** A: identical repeat is idempotent (BR6 spirit), a different route is a conflict (`RELOCATION_ALREADY_OPEN`).

**Blocking:** non-blocking for the spec; blocks one implementation task. **Who decides:** team, confirmed by PO.

**Outcome (2026-12-07).** Decision: **A** — identical unresolved request returns the existing ticket (200); a different route for the same vehicle → `409 RELOCATION_ALREADY_OPEN`. WW-116's escalation on repeats applies where it applies to its own ticket fields. Provenance: **Reviewer decision**; **Developer contract with WW-116** (Nuno Costa). Status: Decided; non-blocking.

## Q7. Priority, SLA deadline and blocking flag of a relocation ticket

**Context and source.** PR #84 requires priority P1–P3 (deadline = creation + SLA, BR16, ADR 0013 "P1 (safety) 4 h, P2 24 h, P3 72 h") and a blocking flag for every ticket. ADR 0013 frames SLA hours as fault-repair terms; P1 is "safety".

**Why it matters.** FR-002; the operator ticket list sorts and highlights by deadline.

**Alternatives.** A. Operator chooses priority; blocking forced to `false` for relocations (see Q2). B. Fixed P3 and non-blocking. C. PR #84 as is (operator chooses both).

**Recommendation.** A. It keeps the WW-116 contract and avoids `Maintenance` for planned moves.

**Blocking:** blocks implementation. **Who decides:** PO.

**Outcome (2026-12-07).** Decision: **A** — WW-116 priorities and SLA unchanged (operator picks priority); relocation tickets are never blocking and never move the vehicle to `MAINTENANCE`; relocations are excluded from repair KPIs. Provenance: **Reviewer decision**, consistent with ADR 0013 (**Official requirement**); **Developer contracts with WW-116** (non-blocking for kind `RELOCATION`) **and WW-90** (KPI exclusion). Status: Decided; contracts to agree.

## Q8. API shape: dedicated relocation resource or the generic ticket endpoint? (engineering)

**Context.** PR #84 `POST /api/v1/tickets` accepts kind `RELOCATION` with no route. Adding route fields there changes the WW-116 contract; a dedicated `/api/v1/relocations` keeps it but leaves a way to create route-less relocation tickets.

**Alternatives.** A. Dedicated resource; ask WW-116 to refuse kind `RELOCATION` on the generic endpoint (one-line validation). B. Extend the generic request with optional `originHubId`/`destinationHubId`, required when kind is `RELOCATION`. C. Dedicated resource, generic endpoint unchanged.

**Recommendation (proposed, pending review).** A. **Blocking:** non-blocking for the spec. **Who decides:** engineering, with the WW-116 owner.

**Outcome (2026-12-07).** Decision: **A** — dedicated `POST /api/v1/relocations` creates ticket and route in one transaction; the generic ticket endpoint refuses kind `RELOCATION`; the route is an extension (side table) of the ticket; statuses and history are not duplicated. Provenance: **Engineering recommendation**; **Developer contract with WW-116**. Status: Engineering decision, pending agreement with WW-116.

## Q9. Who owns the atomic completion transaction and the lock order? (engineering, tied to F12)

**Context.** Completion touches maintenance (ticket/route), fleet (vehicle row, `currentHub`) and organization (hub capacity, F12). PR #84 `TicketService` is deliberately not transactional across modules. ADR 0003: vehicle row lock; F12 (tier c) decides which module enforces capacity under which lock. PR #80 review point 3 (tier c) requires consistent enforcement across allocation, relocation, capacity changes and returns.

**Proposal (pending review).** One database transaction started by the maintenance completion use case; lock order **relocation row → vehicle row → hub row(s)**, with the hub lock and capacity check done by the WW-105 operation. Booking uses department → vehicle (ADR 0003) and the return uses vehicle → hub (WW-88, F12), so all paths take vehicle before hub and no cycle exists. Must be confirmed against the WW-105 plan.

**Blocking:** blocks implementation. **Who decides:** engineering (WW-105 F12 owner + WW-33).

**Outcome (2026-12-07).** Decision: create, start and complete are each one atomic transaction; a failed step rolls back to the state before that step. Lock order **ticket → vehicle → hub** (the `maintenance_ticket` row, not a separate relocation row), as in XD-17. Start takes no hub lock; completion takes the destination hub through the WW-105 capacity check (`Propagation.MANDATORY`). Idempotency by ticket status. BR23 is not checked by relocation (XD-01). The "relocation row → vehicle → hub" proposal and the single completion transaction are superseded. Provenance: **Engineering recommendation**; **Developer contract with WW-30/31/87/88 owners and WW-105** for the global order. Status: Engineering decision; deadlock freedom not claimed, tested per operation pair.

## Q10. Audit record of a completed relocation

**Context.** Repo `us13.md` AC6: "source and destination counts update atomically **with an audit record**". Jira AC3 does not mention an audit record.

**Recommendation.** Record completion time and actor on the relocation (needed anyway for idempotency); no separate audit trail unless the PO asks. **Blocking:** non-blocking. **Who decides:** PO.

**Outcome (2026-12-07).** Decision: reuse the WW-35 ticket history (actor, time, transition); the route is stored with the ticket; no separate audit table and no `completed_at`/`completed_by` columns. Provenance: **Reviewer decision**; **Developer contract with WW-35**. Status: Decided; non-blocking.

## Q11. Vehicle deallocated or retired while in transit (added 2026-12-07)

**Context.** Under Q1=B a vehicle in transit has no hub. WW-91 retirement keeps allocation and hub (XD-12, pending PO); deallocation of an in-transit vehicle is not defined anywhere.

**Proposal.** Completion requires the destination to be a hub of the vehicle's current organization, else `409 HUB_NOT_IN_VEHICLE_ORGANIZATION` and the ticket stays IN_PROGRESS. Completion keeps the lifecycle state, so a retired vehicle would still be placed (physical truth). Provenance: **Reviewer decision** (proposal). Status: **Open, non-blocking**; owner WW-91 / WW-13 authors with the PO when XD-12 is decided.

---

## Q12. Vehicle retired before the relocation starts (added 2026-12-13, found in review of the implementation)

A vehicle retired while its relocation is `OPEN` or `ASSIGNED` can never start it (only `AVAILABLE` vehicles leave), no
operation cancels a ticket, and a vehicle with an unresolved ticket cannot be removed. It keeps its organization and
hub place for good. Retirement does not look at tickets (WW-22/WW-86, unchanged here).

Options: refuse retirement while a relocation is unresolved; let the technician close a relocation that never left,
with no effect on the vehicle; or add cancellation. **Open, PO decision.** The implementation keeps the current
behaviour and pins it with `RelocationApiIT.aVehicleRetiredBeforeDepartureCannotStartAndIsNotRemovable`.

## Q13. The assigned technician loses access while the relocation is in progress (added 2026-12-13, integration review)

A ticket in progress cannot be reassigned and only its assignee resolves it (WW-35). Deactivating the account or
removing the technician role (WW-86) does not look at tickets, so the ticket stays in progress for good and, for a
relocation, the vehicle stays in transit. The same happens to a repair, with the vehicle left in maintenance.

Options: refuse the deactivation or role change while the person has tickets in progress; or let a Fleet Manager
reassign them. **Open:** it changes WW-35/WW-86 rules, so it needs the PO and both owners.

## Inconsistencies found

| # | Between | Finding |
| --- | --- | --- |
| I1 | Jira WW-33 comment (29 Nov) vs description (1 Dec) | Comment: "moved to the backlog as a stretch item (D-14 in WW-107)". Description: "explicitly remains in I4 per the Product Owner's D-14 decision". Sprint field is I4. The description is newer; the comment should be corrected or superseded by the PO. |
| I2 | Jira AC2 vs D-05 (tier b) | AC2 keeps the vehicle at its origin until completion; D-05 says a vehicle in transit has no current hub. See Q1. |
| I3 | Jira AC1 vs WW-48 scenario 1 and repo `us13.md` | Jira: one vehicle per ticket. WW-48: "Given source, destination and **vehicles**". `us13.md`: "vehicle(s)". |
| I4 | Jira description vs repo `us13.md` and WW-48 | `us13.md` user story and AC3: relocation "between organizations", "allocation changes to the destination organization". Jira: same organization, cross-organization is later (ADR 0017). WW-48 coverage refinement asks to "distinguish intra-organization and cross-organization". The WW-48 umbrella must be re-scoped to intra-organization. |
| I5 | WW-48 scenario 3 vs D-05 | "Given an incomplete relocation, when viewing **allocation**, then **ownership** is unchanged": allocation is the organization (unchanged by any intra-organization relocation); AC2 is about location (`currentHub`). The scenario tests the wrong attribute. |
| I6 | WW-48 scenario 2 vs ownership | "their task list includes it" is the technician list of WW-34, not this story. |
| I7 | Product baseline BR23 text vs ADR 0011 | BR23 names only capacity changes; ADR 0011 validates on allocation, relocation, capacity changes and trip end. Already noted by D-07 as pending external sync. |
| I8 | Jira/ADR 0003/Spec §3.2.2 vs code | "Relocation locks the same vehicle row as booking": no pessimistic vehicle lock exists; fleet uses optimistic `@Version` (`fleet/adapter/persistence/VehicleEntity.java:33`, `PostgresVehicleRepository.java:53`), and the booking module does not exist yet. The lock is to be introduced (by WW-30 or here); see plan. |
| I9 | PR #84 vs ADR 0013 | PR #84 allows a blocking relocation ticket, which moves a healthy vehicle to `MAINTENANCE`; ADR 0013 rejected `Maintenance` for planned downtime, and MTTR counts fault tickets only. See Q2/Q7. |
| I10 | Repo `us13.md` vs Jira | `us13.md` priority "P1 (provisional)"; Jira priority Low, label `mvp-should`; FR-O8 Should. Jira owns priority. |
| I11 | Jira requirement list vs scope | WW-33 cites FR-O7 ("relocates vehicles between organizations"), which is out of scope here; only FR-O8 is delivered. FR-O7 coverage of US13 must not be reported as complete. |
| I12 | PR #80 vehicle lifecycle vs D-05 | The lifecycle diagram has no relocation transitions and the only "in transit" mention is a note; there is no defined producer of "in transit". See Q1. |
| I13 | PR #84 ticket model vs AC1 | The ticket has no origin/destination fields; AC1 needs them. Added by this story without changing WW-116's table (see data-model.md). |

## Cross-story review (2026-12-07)

Recorded after all nine I4 specs were drafted. These are coherence notes. None is a decision; each needs review with the stories named.

- C2: **Relocation reuses the WW-105 placement operations.** WW-105 proposes `fleet.api.VehicleHubs.placeAtHub/leaveHub`, and WW-33 proposes `FleetApi.relocate(vehicleId, expectedOriginHubId, destinationHubId)`. Recommendation: `relocate` is implemented on top of `placeAtHub` (same vehicle lock and `HubCapacity.admitVehicle`), not as a second capacity path. Under WW-33's Q1 recommendation (no transit phase), relocation never calls `leaveHub`. The WW-105 contract now says so.
- C3: **One global lock order.** WW-105 proposes organization → department → vehicles (id asc) → hubs (id asc). Rows from other stories must be placed in it before implementation:
  - the `account` row (WW-86, `FOR UPDATE` on deactivation, `FOR SHARE` in booking and trip start);
  - the `membership` rows (WW-22, `FOR SHARE` in booking, `FOR UPDATE` on placement);
  - the `vehicle_relocation` row (WW-33, before vehicle).
  Proposal: account/membership → organization → department → relocation → vehicles → hubs. WW-33's plan was corrected: a capacity change locks organization then hub, not the hub only.
- C4: **Margin warning code.** WW-23 used `HUB_MARGIN`; the code and shape are WW-105's `HUB_MARGIN_LOW` warning. WW-23's contract was aligned. WW-13 and WW-33 already cite "the WW-105 capacity code": for the blocking part it is `HUB_CAPACITY_BELOW_FLEET` (BR23) and for BR11 `HUB_FULL`.
- C10: **`fleet.api` is extended by four drafts and PR #84:**
  - WW-105 `VehicleHubs`;
  - WW-13 `allocateUnallocated`;
  - WW-33 `relocate`;
  - WW-91 `VehicleWithdrawn` event and history query;
  - PR #84 (WW-116) `FleetApi` changes and Flyway V9.
  Merge order and Flyway numbers are set at merge time; rebase each branch on the previous one.
- C14: **Who tests "allocation or relocation refused by BR23".** WW-105 AC3 names allocation and relocation while putting relocation out of scope; WW-13 and WW-33 have their own ACs for the same refusal; umbrella Test WW-119 scenarios 4 and 8 test it. Recommendation:
  - WW-105 tests the rule and its own paths (registration, capacity change, placement).
  - WW-13 and WW-33 test their operations calling the rule.
  - WW-119 scenarios 4 and 8 move to WW-36 and WW-48 (QA decides).

## Outcomes of inconsistencies and cross-story notes (2026-12-07)

| # | Outcome | Provenance | Status |
| --- | --- | --- | --- |
| I1 | WW-33 stays in I4: the 1 Dec description and D-14 ("Stays in I4") supersede the 29 Nov comment. Correcting the stale Jira comment is for the PO/Jira owner (this spec does not edit Jira). | PO decision D-14 (WW-107, PR #80 not merged yet) | Resolved by source |
| I2 | Q1=B; AC2/AC3 rewording proposed in spec.md. | Reviewer decision; Pending PO approval (XD-13) | Pending PO approval |
| I3 | One vehicle per ticket (Jira AC1 prevails); WW-48 refinement text in traceability.md. | Official requirement (Jira AC1) | Resolved by source; WW-48 change by QA |
| I4 | Intra-organization only; WW-48 "distinguish cross-organization" dropped in the refinement text; `us13.md` is historical. | Official requirement (Jira description, ADR 0017) | Resolved by source; WW-48 change by QA |
| I5 | WW-48 sc. 3 rewritten to test location (`currentHub`), not allocation. | Reviewer decision | Proposed to QA |
| I6 | Technician task list belongs to WW-34; WW-48 sc. 2 tests assignment only. | Official requirement (Jira scope of WW-34) | Resolved by source |
| I7 | Relocation changes neither `F` nor `C`, so it checks only BR11 on the destination. D-07's "BR23 on relocation" and the Google Doc wording are a sync item already in PR #80. | Official requirement (BR11/BR23, ADR 0011); XD-01 | Resolved; D-07 external sync pending |
| I8 | No pessimistic vehicle lock yet; the first story that needs it (likely WW-105 placement) adds `findByIdForUpdate`, shared by all. | Engineering recommendation | Engineering decision |
| I9 | Relocation tickets never blocking (Q7); WW-116 to refuse `blocking=true` for kind `RELOCATION`. | Reviewer decision; Developer contract with WW-116 | Contract to agree |
| I10 | Jira owns priority (Low, `mvp-should`, FR-O8 Should). | Official requirement (Jira) | Resolved by source |
| I11 | Only FR-O8 (intra-organization) is delivered; FR-O7 coverage must not be reported complete. | Official requirement (ADR 0017) | Resolved by source |
| I12 | Relocation IN_PROGRESS is the producer of "in transit" (Q1=B). The PR #80 lifecycle diagram note should mention it. | Reviewer decision; Pending PO approval (XD-13) | Pending PO approval |
| I13 | Route stored in a side table extending the ticket (Q8). | Engineering recommendation; Developer contract with WW-116 | Engineering decision |
| C2 | Superseded: WW-33 does not reuse a generic `placeAtHub`/`leaveHub` nor add `relocate`; it adds operation-specific `startRelocation`/`completeRelocation` on WW-105's primitives and the one capacity check. Under Q1=B the start does leave the origin. | Engineering recommendation; XD-13; Developer contract with WW-105 | Contract to agree |
| C3 | Global order per XD-17: `account → membership → organization → department → ticket → booking → trip → vehicle → hub`. WW-33 locks the `maintenance_ticket` row (no separate relocation row): ticket → vehicle (→ hub on completion). Start reads bookings under the vehicle lock without locking them. | Engineering recommendation; Developer contract with WW-30/31/87/88 owners (XD-17) | Proposal; deadlock freedom not claimed |
| C4 | Relocation's only capacity refusal is `409 HUB_FULL` (BR11). `HUB_CAPACITY_BELOW_FLEET` and `HUB_MARGIN_LOW` never apply to relocation (XD-01, XD-14). | Official requirement (BR11); XD-14 | Resolved |
| C10 | WW-33 adds `startRelocation`/`completeRelocation` to `fleet.api`. Migrations are named by purpose ("relocation route") and take the next free number at rebase (XD-20). | Engineering recommendation | Merge order set at rebase |

**Coordinator note (2026-12-07), C2/C10:** decided as a Developer contract WW-105↔WW-33. The methods go on WW-105's `fleet.api.VehicleHubs` (not `FleetApi`): `startRelocation(vehicleId, expectedOriginHubId, destinationHubId)` clears `currentHub` and sets `vehicle.relocating_to_hub_id`; `completeRelocation(vehicleId, destinationHubId)` checks the marker, runs BR11, sets `currentHub` and clears the marker. Idempotency belongs to the ticket status, not the methods. The shared primitive returns an outcome; WW-33 maps a hub of another organization to `HUB_NOT_IN_VEHICLE_ORGANIZATION` (WW-105 initial placement maps it to `VEHICLE_NOT_PLACEABLE`). The migration adds the route side table and the marker column. If the PO rejects the AC2/AC3 rewording, the marker is unnecessary.
| C14 | WW-105 tests the BR11/BR23 rule; WW-33 tests its completion calling BR11 (no BR23 test, XD-01); WW-119 sc. 8 moves to or references WW-48 (QA decides). | Engineering recommendation | QA decision pending |

### Differences between the review report and the register

- Report Q9 cites the WW-105 contract for "BR11/BR23"; register XD-01 says relocation checks only BR11. The spec follows XD-01.
- Report's contract list names WW-105 `leaveHub`/`placeAtHub`; register XD-13 replaces them with operation-specific methods. The spec follows XD-13.
