> Status: Draft — review consolidated 2026-12-07; not approved. This file is history: original questions are kept unchanged; each has an "Outcome (2026-12-07)" block.

# Review questions: WW-105

Each section was an open decision when drafted. Recommendations in the original text were recommendations, not decisions. Outcomes follow the WW-105 review report (2026-12-07) and the cross-story register (XD-nn), which wins on cross-cutting items.

## RQ-01 F12: which module enforces capacity atomically, and the lock order

- **Context and source:** BR11 ("Enforcement module decided in I3 (audit F12)"), Product Spec §3.2.4, ADR 0011, Jira WW-105 design ("decide in the plan and record it. Lock the hub row"). Tier (c).
- **Why it matters:** AC2, AC3, AC6; every consumer of the capacity check (WW-13, WW-23, WW-33, WW-88) depends on where it lives and what it locks.
- **Alternatives:** (A) organization enforces, fleet supplies counts through an `organization.api` port; (B) fleet enforces, organization only locks and returns capacity; (C) stored counters with a database CHECK. Trade-offs in [research.md R1](research.md).
- **Recommendation:** A, with the global lock order organization → department → vehicles → hubs (ids ascending) and `MANDATORY` transactions. It keeps one rule, one source of truth and Table 4.4's direction, and matches ADR 0003's vehicle-first locking.
- **Blocking:** blocks implementation (not the spec).
- **Who decides:** engineering (team review).

**Outcome (2026-12-07)**

- **Decision:** option A. `organization` owns hubs, capacities and the rule; `fleet` owns vehicles, allocation and `currentHub` and supplies counts through `HubOccupancy` in `organization.api`. BR11/BR23 implemented once. No counters, Redis or distributed locks. Lock order replaced by the global order of XD-17: `account → membership → organization → department → ticket → booking → trip → vehicle → hub`.
- **Provenance:** Engineering recommendation (report D-WW105-15, D-WW105-16); lock order XD-17 is a Developer contract with WW-13, WW-23, WW-30, WW-31, WW-33, WW-87, WW-88.
- **Evidence:** Product Spec §3.2.4 F12, Table 4.4; ADR 0003; register XD-01, XD-17.
- **Status:** Engineering decision; needs team agreement and the lock-order contract with the other owners. Not blocking the spec.

## RQ-02 An organization already below BR23 (bootstrap)

- **Context and source:** AC3 "A capacity change … that leaves fewer total effective hub places than the organisation's allocated vehicles is refused." Today Hospital da Ria has 48 and Universidade de Aveiro 29 allocated seed vehicles and no hubs (`SyntheticDataset`, seed 77); real client organizations will be in the same state when this ships.
- **Why it matters:** read literally, the first hub (or any increase that is not big enough) is refused, so hubs can never be registered. Blocks AC1/AC3 behaviour for existing organizations.
- **Alternatives:** (1) an increase is always accepted, with a warning while still below; only decreases are refused below the fleet; (2) refuse any result below the fleet, and require registering enough hubs in one request; (3) allow below-fleet states only before the organization's first hub exists.
- **Trade-off of (1):** while an organization stays below BR23, D-07's "always a free place" guarantee does not hold: operator placements could fill the places that in-use vehicles left, and a return could meet only full hubs. (2) keeps the guarantee but makes onboarding all-or-nothing. A variant of (1): also refuse operator placements into an organization that is below BR23.
- **Recommendation:** (1) with that variant: increases always accepted (with a warning while below), decreases refused below the fleet, and no new placements while the organization is below BR23, so returns keep priority.
- **Blocking:** blocks implementation of the BR23 check.
- **Who decides:** PO.

**Outcome (2026-12-07)**

- **Decision:** register item XD-04, **Pending PO approval** (PO-01). Until decided, BR23 is applied literally: any registration or change that leaves `C < F` is refused. Both options are documented ([contracts/capacity-check.md §6](contracts/capacity-check.md)): A (reviewer preference) progressive preparation while `C < F`, only registrations and increases, no new allocations, trip-start restrictions for the PO; B (engineering alternative, KISS) no exception, several hubs in one atomic request and/or hubs created in the same seed step (48 vehicles → two hubs of 30 together → 60, accepted with `HUB_MARGIN_LOW`). No organization state machine.
- **Data actually affected (checked 2026-12-07, [research.md R9](research.md)):** only databases loaded with the opt-in seed profile `synthetic-inventory-100` (Hospital da Ria 48, Universidade de Aveiro 29 allocated vehicles, no hubs). Migrations V1–V8 allocate no vehicle; no product operation allocates vehicles before WW-13. The original text's claim that "real client organizations will be in the same state when this ships" is not supported by the code. With WW-13's staged flow (XD-06), new organizations cannot fall below BR23.
- **Difference from the original recommendation:** the original recommended option (1) "increases always accepted"; the report preferred progressive preparation; the register keeps literal BR23 until the PO decides.
- **Question for the PO:** "An organization has 48 allocated vehicles and no hubs. Registering a first hub of 30 places leaves 30 < 48. Should that registration be refused (option B: register both hubs together, 60 places, in one request), or accepted while the organization is still being prepared (option A, with new allocations refused until 48 places exist)? Today this only happens in demo data."
- **Provenance:** Pending PO approval (XD-04). **Status:** Open for the PO, not blocking implementation (literal BR23 is implementable; the new seed profile avoids the state). Owner: PO (Afonso Amorim, PO role).

## RQ-03 Hard limit per hub: physical or effective capacity; effective capacity without a client rule

- **Context and source:** ADR 0011 "effective capacity is the client's rule, which never exceeds the operator's physical capacity"; BR11 "The operator sets the physical capacity; the client sets its rule of use within it"; WW-23 owns the rule and is blocked by WW-105.
- **Why it matters:** AC2 (which number refuses the 6th vehicle) and the hub query's `effectiveCapacity`.
- **Alternatives:** (1) effective = physical until the client sets a rule; per-hub limit = effective; (2) effective = 0 until a rule is set (no usable places); (3) per-hub limit always physical, effective only for BR23.
- **Recommendation:** (1): WW-105 works on its own and WW-23 tightens it later.
- **Blocking:** blocks implementation (AC2 detail, contract field).
- **Who decides:** PO.

**Outcome (2026-12-07)**

- **Decision:** effective capacity = rule capacity when set (WW-23), otherwise physical. BR11 per hub uses the current **effective** capacity. Rule capacity is stored as nullable `hub.rule_capacity` on the same row (column added by WW-105's migration, written by WW-23). Raising physical never changes an explicit rule; lowering physical below an explicit rule is refused (`HUB_CAPACITY_BELOW_RULE`); lowering below occupancy is refused. Effective 0 only on an empty hub with BR23 holding.
- **Provenance:** Official requirement (ADR 0011, BR11, Figure 3.1a) for the model; Reviewer decision for the default "effective = physical" (XD-03); column placement Developer contract with WW-23.
- **Evidence:** report D-WW105-03; register XD-03.
- **Status:** Decided by reviewer, pending PO approval of the default only; not blocking.

## RQ-04 Same-organization placement; unallocated vehicles at hubs (D-05 wording difference)

- **Context and source:** D-05 decided text (tier b): "Vehicles not yet placed at a hub may stay at the operator's location"; "A vehicle's current hub (where it is) is distinct from the organization it is allocated to". The earlier proposal said "Unallocated vehicles have no organization and may sit at an operator hub". PR #80 review point 3 mentions "same-organization placement".
- **Why it matters:** if another organization's vehicle (or an unallocated one) can occupy a hub, (a) the count under row-level security misses it and BR11 can be exceeded, (b) D-07's guarantee fails. Blocks the vehicle constraint and the count scope.
- **Alternatives:** (1) a vehicle's current hub always belongs to its allocated organization; unallocated vehicles have no current hub (operator's location is not a hub); (2) allow cross-organization occupancy and count in system scope; BR23 then needs to subtract foreign vehicles; (3) operator hubs as real hub records for unallocated vehicles.
- **Recommendation:** (1), enforced by a composite foreign key (research R3). It matches the decided wording.
- **Blocking:** blocks implementation.
- **Who decides:** PO (semantics), team (enforcement).

**Outcome (2026-12-07)**

- **Decision:** option (1). A vehicle's current hub always belongs to its allocated organization; unallocated vehicles have no current hub; the operator's location is not a hub. Enforced by composite FK + CHECK. No shared or operator warehouse hubs in this story.
- **Provenance:** Reviewer decision derived from BR10/BR17/BR23 and D-05 (report D-WW105-08); XD-13 ("only vehicles allocated to the org may be at its hubs").
- **Status:** Decided by reviewer; consistent with the D-05 decided text, so no PO question remains. Not blocking.

**Coordinator note (2026-12-07):** correction to the status above. The same-organization rule is a **Reviewer decision derived from D-05**, not a PO-approved rule. It is listed for PO confirmation in the WW-153 page under the XD-13/D-05 context. Not blocking; the composite FK stays the planned enforcement unless the PO says otherwise.

## RQ-05 Which vehicles count as "allocated" for BR23

- **Context and source:** BR23 "number of vehicles allocated to the organization"; lifecycle includes RETIRED and the independent `active` flag (ADR 0013).
- **Why it matters:** the count in AC3; a retired vehicle needing a place would make BR23 stricter than needed.
- **Alternatives:** (1) all allocated vehicles; (2) all except RETIRED; (3) only active ones.
- **Recommendation:** (2): inactive and maintenance vehicles still occupy places; retired ones should leave the hubs (WW-91 decides what retirement does to the current hub).
- **Blocking:** blocks implementation of the count.
- **Who decides:** PO.

**Outcome (2026-12-07)**

- **Decision:** option (1), not the original recommendation (2). `F` counts every vehicle allocated to the organization, whatever its state or `active` flag, including RETIRED while still allocated. One count, owned by fleet through `HubOccupancy.vehiclesAllocatedTo`, used by WW-13, WW-23 (quota ceiling, BR2) and WW-105. Whether retirement also deallocates and clears `currentHub` is register item XD-12, **Pending PO approval** (PO-03); WW-105 creates no retirement operation.
- **Provenance:** Official requirement (BR23 "allocated", XD-02); XD-12 Pending PO approval.
- **Evidence:** report D-WW105-09, D-WW105-10; Product Spec §3.2.3 BR2, §3.2.4, §3.3.1; ADR 0013.
- **Question for the PO (XD-12):** "When a vehicle is retired, should it also stop being allocated to its organization and leave its hub (history kept), once the operator confirms it has physically left? Example: a hub of 20 with a retired vehicle still parked keeps that place taken and the organization's fleet count includes it until then."
- **Status:** count resolved by source; retirement open for the PO (owner PO, coordinated with WW-91). Not blocking WW-105.

## RQ-06 Hub fields: location format, name uniqueness, capacity upper bound

- **Context and source:** AC1 (name, location, capacity ≥ 1), AC4 (field errors). No source defines the location format, uniqueness or a maximum; Table 3.1 has no hub capacity row; maps are out of scope.
- **Why it matters:** AC4 validation rules.
- **Alternatives:** location as free text (recommended, no maps) or coordinates; names unique per organization (recommended, so users can tell hubs apart) or not; maximum capacity none, or a technical bound such as 1000 to catch typos.
- **Recommendation:** free text up to 200 characters; unique name per organization (case-insensitive); technical upper bound 1000, labelled as technical.
- **Blocking:** blocks implementation of AC4 details only.
- **Who decides:** PO (format, uniqueness); team (technical bound).

**Outcome (2026-12-07)**

- **Decision:** readable location (free text, 1–200), latitude and longitude mandatory, name required and unique per organization case-insensitively (same name allowed in other organizations), capacity integer ≥ 1 with no product maximum (only the 32-bit technical bound; the 1000 bound is dropped). Invalid coordinates refused.
- **Provenance:** coordinates mandatory = **Developer contract with WW-88** (nearest hub with space, BR24), not a PO requirement; other field rules Engineering recommendation (report D-WW105-13).
- **Status:** Engineering decision + contract to confirm with WW-88's owner. Not blocking.

## RQ-07 Who sets the margin parameter A

- **Context and source:** Table 3.1 "Hub margin (BR23) A = 0.75, Organisation". WW-23's list of per-organization rules does not include A; no story configures it.
- **Why it matters:** FR-009; "never hard-code other values" (brief).
- **Alternatives:** (1) per-organization column defaulting to 0.75, no write path yet; (2) a global constant until a story configures it; (3) add A to WW-23's rules.
- **Recommendation:** (1) now, (3) later if the PO wants it configurable.
- **Blocking:** non-blocking (default is approved).
- **Who decides:** PO (whether configurable), team (storage).

**Outcome (2026-12-07)**

- **Decision:** option (1): `organization.hub_margin` default 0.75, no write path in WW-105; future configuration may be coordinated with WW-23. Exact arithmetic.
- **Provenance:** default Official requirement (Table 3.1); storage per organization Reviewer decision (report D-WW105-06).
- **Status:** Decided by reviewer; not blocking.

## RQ-08 Capacity decrease below the vehicles currently at the hub

- **Context and source:** BR11 "A hub never holds more vehicles than its capacity".
- **Why it matters:** FR-007; a decrease could otherwise leave a hub over capacity.
- **Alternatives:** (1) refuse (`HUB_CAPACITY_BELOW_OCCUPANCY`); (2) accept and block new arrivals until it drains.
- **Recommendation:** (1): it is what BR11 says.
- **Blocking:** non-blocking (follows from BR11); confirmation wanted.
- **Who decides:** PO.

**Outcome (2026-12-07)**

- **Decision:** option (1), refuse with `409 HUB_CAPACITY_BELOW_OCCUPANCY`. Example: capacity 20, 15 parked, request 10 → refused; relocate first. Must respect BR11 and BR23 together.
- **Provenance:** Official requirement (BR11), confirmed by the reviewer (report D-WW105-05); XD-03.
- **Status:** Resolved by source.

## RQ-09 Scope of the operator placement operation

- **Context and source:** Jira "place vehicles at them"; AC2/AC6 need a placement; relocation between hubs is WW-33; UC8 "Vehicle with an active trip cannot be relocated".
- **Why it matters:** FR-010; avoids building relocation by the back door.
- **Alternatives:** (1) only vehicles with no current hub, not IN_USE/RESERVED, allocated; (2) also direct moves between hubs.
- **Recommendation:** (1).
- **Blocking:** blocks implementation of the placement endpoint.
- **Who decides:** PO with team.

**Outcome (2026-12-07)**

- **Decision:** option (1). WW-105 owns initial placement only (operator's location → hub). Hub-to-hub moves are WW-33; trip start WW-87; return WW-88. The single `placeAtHub` is replaced by operation-specific methods sharing internal primitives ([contracts/vehicle-current-hub.md](contracts/vehicle-current-hub.md)). Initial placement refuses IN_USE and vehicles in relocation transit; the transit marker is a Developer contract with WW-33.
- **Provenance:** Reviewer decision (report D-WW105-11), XD-13.
- **Status:** Decided by reviewer; the transit marker blocks only the guard in initial placement until agreed with WW-33.

**Coordinator note (2026-12-07):** the transit marker is **decided** (coordinator resolution, Developer contract WW-105↔WW-33): `vehicle.relocating_to_hub_id`, set by `startRelocation(vehicleId, expectedOriginHubId, destinationHubId)`, checked and cleared by `completeRelocation(vehicleId, destinationHubId)`, both on `fleet.api.VehicleHubs`; WW-33's migration adds the column. Initial placement refuses a vehicle with the marker set. No longer an open point. The relocation methods are not idempotent on their own; idempotency belongs to the WW-33 ticket status.

## RQ-10 Seed transition for databases already seeded by WW-77

- **Context and source:** `VehicleService.java:79-84` refuses existing vehicles whose attributes differ; the loader never overwrites (`SyntheticDataLoader` comment); dropping `hub_id` and setting `active`/`currentHub` changes seeded rows and the manifest checksum.
- **Why it matters:** staging restart would fail after deploy.
- **Alternatives:** (1) new profile name, loaded only into a reset synthetic database; (2) guarded upgrade that rewrites only rows still identical to the old seed; (3) keep `hub_id` attributes and add hubs alongside.
- **Recommendation:** (1): staging data is synthetic; simplest and keeps fail-closed.
- **Blocking:** blocks implementation of the seed.
- **Who decides:** team (WW-77 owner and whoever runs staging).

**Outcome (2026-12-07)**

- **Decision:** option (1): a new seed profile loaded only into a fresh or explicitly prepared synthetic database. No automatic deletion, no overwriting of user changes, no reset of shared environments without authorization, no weakening of the loader's fail-closed checks.
- **Provenance:** Engineering recommendation (report D-WW105-20).
- **Status:** Engineering decision; the staging reset itself needs the authorization of whoever runs staging.

## RQ-11 Seed activation vs WW-91

- **Context and source:** Jira WW-105 "set them active, so booking can be demoed before WW-91"; brief: activation as a product operation is WW-91. PR #84 also changes `FleetApi`.
- **Why it matters:** booking demos (WW-29/WW-30) need active vehicles before WW-91 exists; a second activation path could become a product operation by accident.
- **Alternatives:** (1) seed-only system path (extend `registerIfAbsent` with `currentHubId` and `active`), never exposed over HTTP; (2) wait for WW-91 and seed through its operation; (3) set the flag by SQL in the loader.
- **Recommendation:** (1): no HTTP surface, keeps the loader's fail-closed checks; (3) bypasses fleet.
- **Blocking:** non-blocking. **Who decides:** team.

**Outcome (2026-12-07)**

- **Decision:** option (1): seed-only internal path, never HTTP; no second public activation operation. WW-91 owns activation and the first history entry of seeded vehicles.
- **Provenance:** Reviewer decision (report D-WW105-21); Official requirement for the outcome (Jira design: placed demo vehicles active).
- **Status:** Decided; not blocking.

## RQ-12 Which roles may read hubs

- **Context and source:** AC1 "only visible to that organization"; WW-29 (employees search by hub); `TenantContextFilter.java:38`.
- **Why it matters:** route security for the hub API and the consumers' needs.
- **Alternatives:** (1) operators (`FLEET_MANAGER`, `TECHNICIAN`) all; `CLIENT_MANAGER`, `EMPLOYEE` own organization; writes `FLEET_MANAGER` only; (2) client managers only among client roles, employees reach hubs through the search API (WW-29).
- **Recommendation:** (1): simplest for WW-29/WW-30 and still tenant-scoped.
- **Blocking:** non-blocking. **Who decides:** PO.

**Outcome (2026-12-07)**

- **Decision:** option (1). Read: FLEET_MANAGER and TECHNICIAN all; CLIENT_MANAGER and EMPLOYEE own organization. Write (register, physical capacity, initial placement): FLEET_MANAGER only. Rule capacity: CLIENT_MANAGER own hubs, in WW-23. ADMIN alone has no business permission. HTTP per XD-14: 403 role lacks permission; 404 unknown or outside tenant; lists filtered.
- **Provenance:** Reviewer decision for the matrix (report D-WW105-17), read matrix Engineering recommendation; XD-14, XD-15.
- **Status:** Decided by reviewer; not blocking.

## RQ-13 Seed loader dependency (organization → fleet)

- **Context and source:** `SyntheticDataLoader.java:12` imports `fleet.api.FleetApi`; Table 4.4 allows fleet → organization only.
- **Why it matters:** with F12 option A, fleet → organization.api plus this import forms a package cycle.
- **Alternatives:** (1) move the loader to an application-level `seed` package in this story and add an ArchUnit rule; (2) leave it and accept the cycle; (3) move it into fleet.
- **Recommendation:** (1): small, mechanical, restores Table 4.4. (3) would make fleet create organizations.
- **Blocking:** non-blocking unless option A is chosen without it. **Who decides:** engineering.

**Outcome (2026-12-07)**

- **Decision:** option (1): move the loader to an application-level composition package in this story and add ArchUnit rules.
- **Provenance:** Engineering recommendation (report D-WW105-22, XD-16).
- **Status:** Engineering decision.

## RQ-14 Editing hub name/location and deleting hubs

- **Context and source:** not in the ACs; UC8 "Manage hubs".
- **Why it matters:** operators will mistype names; deleting a hub with vehicles interacts with BR11/BR23.
- **Alternatives:** (1) out of scope for WW-105, later story; (2) add name/location edit now (no capacity effect); (3) add delete now (needs empty hub and a BR23 check).
- **Recommendation:** (1): no AC asks for it.
- **Blocking:** non-blocking. **Who decides:** PO.

**Outcome (2026-12-07)**

- **Decision:** option (1): deletion and general edits out of scope; physical capacity change stays in scope. A future deletion must consider future bookings, history and BR23.
- **Provenance:** Engineering recommendation (report D-WW105-14); no AC asks for it.
- **Status:** Resolved (out of scope).

## Notes (informational, not decisions for this story)

- **PR #80 review point 3 (tier c):** consistent enforcement under concurrency across allocation, relocation, effective-capacity changes and returns, including same-organization placement; a second full hub must not grant another extension; capacity re-checked atomically at the actual return. WW-105 provides the mechanism (single check, lock order, `MANDATORY` transactions; table in [contracts/capacity-check.md](contracts/capacity-check.md)). The return behaviour and the extension are WW-88's and the PO's; not decided here.
- **Telemetry `hub_id`:** the simulator publishes `hub_id: "hub-001"` (`simulator.py:51`), stored by telemetry; hub records get UUIDs. Proposed: telemetry's value stays an observation and never sets `currentHub`; any mapping is future work.
- **WW-87 obligation:** the current-hub contract needs trip start to call `leaveHub`. WW-87 is not in the ownership matrix as a consumer; agree it with WW-87's owner.

---

## Inconsistencies found (reported, not resolved)

1. **BR23 wording:** product-baseline BR23 names only "a capacity change"; ADR 0011 and Jira AC3 also name allocation and relocation; PR #80 D-07 asks to align the Google Doc (external sync pending).
2. **D-05 wording:** earlier proposal "may sit at an operator hub" vs decided "may stay at the operator's location" (RQ-04).
3. **Umbrella WW-119** scenarios 4 and 8 cover allocation and relocation, out of scope here; scenario 4 cites the discarded D-07 (see [traceability.md](traceability.md)).
4. **WW-77 spec** says "four hub labels (not actual hubs)" and "no fake hub functionality"; WW-105 now replaces them with real hubs (expected, but the WW-77 text is stale).
5. **Module dependency:** `SyntheticDataLoader` (organization) imports `fleet.api`, contrary to Spec Table 4.4 (RQ-13).
6. **Table 4.4** lists "relocation" under `maintenance`, while the hub count it moves is in fleet and the rule in organization; consistent with this plan, but WW-33 must call fleet.api and organization.api, not write `current_hub_id` itself.
7. **Margin A** is a per-organization rule in Table 3.1, but no story (WW-23 included) configures it (RQ-07).
8. **"Appendix B Q10"** cited by WW-13 and WW-23 does not exist in the Product Specification (Appendix B has no Q-ids) or the repo; the nearest text is the bullet "whether Hub–Vehicle denotes assigned hub or occupancy in transit and how unallocated inventory is represented", which D-05 answers.
9. **Jira links:** WW-13 has no Jira link to WW-105 although its text says "allocation must respect hub capacity (WW-105) atomically".
10. **Telemetry `hub_id`** strings do not match hub ids (see Notes).
11. **QA Manual selective TDD** names overlaps, quotas and charge idempotency; capacity (BR11/BR23) is not named although it is the same kind of concurrency rule. This plan treats it as critical (proposal).
12. **Jira AC3** names allocation and relocation, while the same story lists relocation as out of scope; resolved here by providing the check and leaving the operations to WW-13/WW-33.
13. **WW-91 description** still lists D-12 and D-17 as open while WW-107 says they were answered (from the brief; not WW-105's, noted for completeness).

## Cross-story review (2026-12-07)

Recorded after all nine I4 specs were drafted. These are coherence notes. None is a decision; each needs review with the stories named.

- C1: **Count of allocated vehicles: one owner.** WW-105 declares `HubOccupancy.vehiclesAllocatedTo(organizationId)` in `organization.api` (implemented by fleet) for BR23. WW-13 proposes `fleet.api.countAllocated(orgId)` and WW-23 RQ-14 asks where the count comes from. Recommendation: WW-105's `HubOccupancy` is the single source. WW-13 drops `countAllocated`, and WW-23 (quota ≤ allocated, BR2) reads the same count. The "which vehicles count" question (WW-105 RQ-05, WW-13 RQ-3) is answered once.
- C2: **Relocation reuses the WW-105 placement operations.** WW-105 proposes `fleet.api.VehicleHubs.placeAtHub/leaveHub`, and WW-33 proposes `FleetApi.relocate(vehicleId, expectedOriginHubId, destinationHubId)`. Recommendation: `relocate` is implemented on top of `placeAtHub` (same vehicle lock and `HubCapacity.admitVehicle`), not as a second capacity path. Under WW-33's Q1 recommendation (no transit phase), relocation never calls `leaveHub`. The WW-105 contract now says so.
- C3: **One global lock order.** WW-105 proposes organization → department → vehicles (id asc) → hubs (id asc). Rows from other stories must be placed in it before implementation:
  - the `account` row (WW-86, `FOR UPDATE` on deactivation, `FOR SHARE` in booking and trip start);
  - the `membership` rows (WW-22, `FOR SHARE` in booking, `FOR UPDATE` on placement);
  - the `vehicle_relocation` row (WW-33, before vehicle).
  Proposal: account/membership → organization → department → relocation → vehicles → hubs. WW-33's plan was corrected: a capacity change locks organization then hub, not the hub only.
- C4: **Margin warning code.** WW-23 used `HUB_MARGIN`; the code and shape are WW-105's `HUB_MARGIN_LOW` warning. WW-23's contract was aligned. WW-13 and WW-33 already cite "the WW-105 capacity code": for the blocking part it is `HUB_CAPACITY_BELOW_FLEET` (BR23) and for BR11 `HUB_FULL`.
- C7: **Requests to the booking owner (WW-30/WW-31/WW-87, another developer), to agree as one package:**
  - `reassignFutureBookings(vehicleId, reason, requestedAt)` (WW-91 C4);
  - cancel a person's future bookings free of charge with quota released, plus a `FOR SHARE` on the account row in booking and trip start (WW-86);
  - simultaneous use per department with the same predicate as quota enforcement (WW-24 Q9);
  - booking stores `department_id` at acceptance and never changes it, and reads membership `FOR SHARE` (WW-22, BR19);
  - which rule values a booking snapshots and when (WW-23 RQ-10);
  - booking calls `UseRulesApi.lockQuota` (WW-23);
  - trip start calls `VehicleHubs.leaveHub` (WW-105, D-05).
- C8: **BR23 bootstrap: one PO decision for WW-13 RQ-1 and WW-105 RQ-02.** A new organization has no hubs (capacity 0), so BR23 refuses any allocation (WW-13). The seeded organizations already have allocated vehicles and no hubs (WW-105). Both come down to the order of hub registration and allocation, and to whether an organization may sit below BR23 until its hubs exist.
- C10: **`fleet.api` is extended by four drafts and PR #84:**
  - WW-105 `VehicleHubs`;
  - WW-13 `allocateUnallocated`;
  - WW-33 `relocate`;
  - WW-91 `VehicleWithdrawn` event and history query;
  - PR #84 (WW-116) `FleetApi` changes and Flyway V9.
  Merge order and Flyway numbers are set at merge time; rebase each branch on the previous one.
- C12: **Margin A (0.75) has no configuring story.** WW-105 uses it as a constant from product-baseline, and WW-23 does not list it (WW-23 RQ-09, WW-105 RQ-07).
- C13: **Seed transition.** WW-105's seed change (real hubs, placed and active vehicles) breaks databases already seeded by WW-77, because the loader refuses changed vehicle attributes (WW-105 RQ-10). WW-91's history needs a first entry for seeded vehicles (WW-91 Q11).
- C14: **Who tests "allocation or relocation refused by BR23".** WW-105 AC3 names allocation and relocation while putting relocation out of scope; WW-13 and WW-33 have their own ACs for the same refusal; umbrella Test WW-119 scenarios 4 and 8 test it. Recommendation:
  - WW-105 tests the rule and its own paths (registration, capacity change, placement).
  - WW-13 and WW-33 test their operations calling the rule.
  - WW-119 scenarios 4 and 8 move to WW-36 and WW-48 (QA decides).

---

## Outcomes for the notes, inconsistencies and cross-story items (2026-12-07)

- **Notes, PR #80 review point 3:** mechanism decided (single check, XD-17 lock order, `MANDATORY` transactions, [contracts/capacity-check.md](contracts/capacity-check.md)). Return behaviour and the extension stay with WW-88 and D-06. Engineering decision.
- **Notes, telemetry `hub_id`:** never sets `currentHub` (Engineering recommendation, XD-13). Resolved.
- **Notes, WW-87 obligation:** trip start clears `currentHub` through its own `fleet.api` method on the shared primitive (XD-13). Developer contract with WW-87, open until its owner agrees.
- **Inconsistency 1 (BR23 wording):** XD-01. Relocation cannot change `F` or `C`, so it checks only BR11 at the destination; Google Doc sync of D-07 pending in PR #80. Open, owner PO (external sync), not blocking.
- **Inconsistency 2 (D-05 wording):** resolved by RQ-04 outcome.
- **Inconsistency 3 (WW-119 scenarios 4 and 8):** move to the consumer stories' Tests; scenario 8 wording also conflicts with XD-13 (see below). Open, owner QA.
- **Inconsistency 4 (WW-77 text stale):** unchanged; WW-77 owner to update. Not blocking.
- **Inconsistency 5 (seed loader dependency):** resolved by RQ-13 outcome.
- **Inconsistency 6 (relocation under `maintenance`):** WW-33 calls `fleet.api` and `organization.api`, never writes `current_hub_id` itself. Resolved by the contracts.
- **Inconsistency 7 (margin A not configured by any story):** resolved by RQ-07 outcome.
- **Inconsistency 8 ("Appendix B Q10"):** that identifier is not an authority; D-05 answers the Appendix B bullet. Resolved by source.
- **Inconsistency 9 (WW-13 has no Jira link to WW-105):** not WW-105's to edit; reported to the coordinator. Open, owner PO/Jira maintainer, not blocking.
- **Inconsistency 10:** same as the telemetry note.
- **Inconsistency 11 (selective TDD list):** capacity treated as critical (Engineering recommendation); QA may confirm.
- **Inconsistency 12 (AC3 names relocation and allocation):** XD-01 — WW-105 provides the check, WW-13 and WW-33 own and test their operations.
- **Inconsistency 13 (WW-91 description):** not WW-105's; no action here.
- **C1 (one count owner):** decided: `HubOccupancy.vehiclesAllocatedTo` is the single count (XD-02). WW-13 must not add `countAllocated`.
- **C2 (relocation reuses placement):** superseded. The earlier text ("relocation never calls `leaveHub`", "`relocate` on top of `placeAtHub`") is replaced by XD-13: relocation start clears `currentHub`, completion places at the destination after BR11, each its own transaction, both on the shared primitives.
- **C3 (one lock order):** superseded by XD-17 (adds ticket, booking and trip rows).
- **C4 (warning code):** `HUB_MARGIN_LOW` confirmed (XD-14); blocking codes `HUB_CAPACITY_BELOW_FLEET` and `HUB_FULL`.
- **C7 (requests to the booking owner):** the WW-105 item ("trip start clears `currentHub`") is a Developer contract with WW-87 via its own `fleet.api` method, not `VehicleHubs.leaveHub`. Others belong to their stories (XD-09, XD-11).
- **C8 (bootstrap):** XD-04 and XD-06; see RQ-02 outcome.
- **C10 (`fleet.api` extended by several drafts):** merge order per XD-20; migrations named by purpose, next free number at rebase.
- **C12:** resolved by RQ-07 outcome.
- **C13 (seed transition):** resolved by RQ-10 outcome; WW-91 owns the first history entry.
- **C14 (who tests allocation/relocation refusal):** decided as recommended; see [test-strategy.md](test-strategy.md).

## Differences between the review report and the cross-story register (2026-12-07)

The register wins; recorded here so the history is visible.

1. **Relocation and the origin hub.** The report (D-WW105-11 and the concurrency scenario "Relocalização") says the vehicle stays associated with the origin hub until relocation completes, and that a destination failure cannot leave the vehicle without its origin. The register (XD-13, following D-05 and WW-33 Q1=B/Q4=A) says the vehicle leaves the origin (`currentHub = null`) when the technician starts; a full destination gives `409 HUB_FULL`, the ticket stays IN_PROGRESS and `currentHub` stays null until a retried completion. **Both statements were dropped from this spec.** The WW-33 Jira AC2/AC3 wording ("stays at origin until completion") needs a PO-approved rewording (owner: PO).
2. **BR23 on relocation.** The report says BR23 applies to relocation; the register (XD-01) clarifies that relocation changes neither `F` nor `C`, so only BR11 at the destination is checked.
3. **Lock order.** The report's order (`account → membership → organization → department → relocation → vehicle → hub`) lacked booking and trip rows; replaced by XD-17.
4. **Organizations already below BR23.** The report prefers progressive preparation (D-WW105-02); the register keeps literal BR23 until the PO decides between A and B (XD-04).
5. **Physical vs effective capacity.** Same content; the register adds the storage (`rule_capacity` on the hub row) and the explicit refusal when lowering physical below a client rule.

## Items pending PO approval (summary)

| ID | Question | Example |
| --- | --- | --- |
| XD-04 (PO-01) | May an organization already below BR23 register hubs one at a time (A), or must the capacity arrive in one step (B)? | 48 vehicles, no hubs: one hub of 30 → refused under B; two hubs of 30 together → accepted with `HUB_MARGIN_LOW` |
| XD-05 (PO-02) | Should hubs have exceptional places usable only by returns? Who configures them, does BR23 count them, how does BR24 interact? | Hub normal 12 / exceptional 17 / physical 20. Engineering recommendation: keep the two-capacity model for I4; not implemented |
| XD-12 (PO-03) | Does retirement deallocate the vehicle and clear its hub (history kept), after physical removal is confirmed? | Retired vehicle parked at a hub of 20: until decided it keeps its place and counts in `F` |
| XD-13 (WW-33 Jira) | Reword WW-33 AC2/AC3 to "the vehicle leaves the origin when the technician starts and reaches the destination at completion" | Destination full at completion → ticket stays IN_PROGRESS, vehicle at no hub, retry |
| XD-01 / D-07 sync | Align the Google Doc BR23 text with ADR 0011 (allocation and relocation, not only capacity changes) | — |

## Coordinator decisions, batch A2 (2026-12-07)

Added after the consolidation; earlier text above is kept as history.

- **Rule capacity above physical.** New outcome `RULE_ABOVE_PHYSICAL` in `CapacityDecision.Outcome`, checked inside `changeRuleCapacity` under the organization → hub lock, mapped to `409 RULE_CAPACITY_ABOVE_PHYSICAL`; database CHECK `rule_capacity IS NULL OR rule_capacity <= physical_capacity` in WW-105's migration. WW-23 drops its own pre-check. A physical decrease below the rule stays `409 HUB_CAPACITY_BELOW_RULE` (refuse, never clamp). Provenance: coordinator decision (Engineering), XD-03.
- **XD-14 changed: unknown or foreign id is 404 in path and body.** `POST /hubs` with an unknown or non-client `organizationId` now gives `404 ORGANIZATION_NOT_FOUND` instead of the 422 field error described in the REST contract note and in traceability. Difference with Jira AC4: AC4 lists "an unknown organization" among invalid input whose fields are reported. AC4 is kept as written; "nothing is stored" still holds. The response code differs from the AC's "field reported" wording; QA/PO to confirm when the Test for AC4 is written. Provenance: register XD-14 (coordinator decision).
- **Unknown hub code** is `HUB_NOT_FOUND`, not `NOT_FOUND`.
- **Relocation methods** are defined only in WW-33 `contracts/fleet-relocation-port.md`; the WW-105 contract cites it. The same-organization check lives in `assignHub` and each operation maps its outcome.
- **Margin A:** `organization.hub_margin` (default 0.75) is the single source; WW-23 `RuleDefaults` only provides the default.

- **Coordinator correction (2026-12-07, after batch A2):** the 404 for an unknown `organizationId` in `POST /hubs` contradicts Jira AC4 ("unknown organization" is invalid input with field errors). An official AC is not changed silently: the contract keeps the 422 field error as an exception to XD-14, and aligning AC4 with the 404 rule is a PO choice listed in WW-153.
