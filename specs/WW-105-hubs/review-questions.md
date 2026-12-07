> Status: Draft for review, not approved. Prepared 2026-12-07.

# Review questions: WW-105

Each section is an open decision. Recommendations are recommendations, not decisions.

## RQ-01 F12: which module enforces capacity atomically, and the lock order

- **Context and source:** BR11 ("Enforcement module decided in I3 (audit F12)"), Product Spec §3.2.4, ADR 0011, Jira WW-105 design ("decide in the plan and record it. Lock the hub row"). Tier (c).
- **Why it matters:** AC2, AC3, AC6; every consumer of the capacity check (WW-13, WW-23, WW-33, WW-88) depends on where it lives and what it locks.
- **Alternatives:** (A) organization enforces, fleet supplies counts through an `organization.api` port; (B) fleet enforces, organization only locks and returns capacity; (C) stored counters with a database CHECK. Trade-offs in [research.md R1](research.md).
- **Recommendation:** A, with the global lock order organization → department → vehicles → hubs (ids ascending) and `MANDATORY` transactions. It keeps one rule, one source of truth and Table 4.4's direction, and matches ADR 0003's vehicle-first locking.
- **Blocking:** blocks implementation (not the spec).
- **Who decides:** engineering (team review).

## RQ-02 An organization already below BR23 (bootstrap)

- **Context and source:** AC3 "A capacity change … that leaves fewer total effective hub places than the organisation's allocated vehicles is refused." Today Hospital da Ria has 48 and Universidade de Aveiro 29 allocated seed vehicles and no hubs (`SyntheticDataset`, seed 77); real client organizations will be in the same state when this ships.
- **Why it matters:** read literally, the first hub (or any increase that is not big enough) is refused, so hubs can never be registered. Blocks AC1/AC3 behaviour for existing organizations.
- **Alternatives:** (1) an increase is always accepted, with a warning while still below; only decreases are refused below the fleet; (2) refuse any result below the fleet, and require registering enough hubs in one request; (3) allow below-fleet states only before the organization's first hub exists.
- **Trade-off of (1):** while an organization stays below BR23, D-07's "always a free place" guarantee does not hold: operator placements could fill the places that in-use vehicles left, and a return could meet only full hubs. (2) keeps the guarantee but makes onboarding all-or-nothing. A variant of (1): also refuse operator placements into an organization that is below BR23.
- **Recommendation:** (1) with that variant: increases always accepted (with a warning while below), decreases refused below the fleet, and no new placements while the organization is below BR23, so returns keep priority.
- **Blocking:** blocks implementation of the BR23 check.
- **Who decides:** PO.

## RQ-03 Hard limit per hub: physical or effective capacity; effective capacity without a client rule

- **Context and source:** ADR 0011 "effective capacity is the client's rule, which never exceeds the operator's physical capacity"; BR11 "The operator sets the physical capacity; the client sets its rule of use within it"; WW-23 owns the rule and is blocked by WW-105.
- **Why it matters:** AC2 (which number refuses the 6th vehicle) and the hub query's `effectiveCapacity`.
- **Alternatives:** (1) effective = physical until the client sets a rule; per-hub limit = effective; (2) effective = 0 until a rule is set (no usable places); (3) per-hub limit always physical, effective only for BR23.
- **Recommendation:** (1): WW-105 works on its own and WW-23 tightens it later.
- **Blocking:** blocks implementation (AC2 detail, contract field).
- **Who decides:** PO.

## RQ-04 Same-organization placement; unallocated vehicles at hubs (D-05 wording difference)

- **Context and source:** D-05 decided text (tier b): "Vehicles not yet placed at a hub may stay at the operator's location"; "A vehicle's current hub (where it is) is distinct from the organization it is allocated to". The earlier proposal said "Unallocated vehicles have no organization and may sit at an operator hub". PR #80 review point 3 mentions "same-organization placement".
- **Why it matters:** if another organization's vehicle (or an unallocated one) can occupy a hub, (a) the count under row-level security misses it and BR11 can be exceeded, (b) D-07's guarantee fails. Blocks the vehicle constraint and the count scope.
- **Alternatives:** (1) a vehicle's current hub always belongs to its allocated organization; unallocated vehicles have no current hub (operator's location is not a hub); (2) allow cross-organization occupancy and count in system scope; BR23 then needs to subtract foreign vehicles; (3) operator hubs as real hub records for unallocated vehicles.
- **Recommendation:** (1), enforced by a composite foreign key (research R3). It matches the decided wording.
- **Blocking:** blocks implementation.
- **Who decides:** PO (semantics), team (enforcement).

## RQ-05 Which vehicles count as "allocated" for BR23

- **Context and source:** BR23 "number of vehicles allocated to the organization"; lifecycle includes RETIRED and the independent `active` flag (ADR 0013).
- **Why it matters:** the count in AC3; a retired vehicle needing a place would make BR23 stricter than needed.
- **Alternatives:** (1) all allocated vehicles; (2) all except RETIRED; (3) only active ones.
- **Recommendation:** (2): inactive and maintenance vehicles still occupy places; retired ones should leave the hubs (WW-91 decides what retirement does to the current hub).
- **Blocking:** blocks implementation of the count.
- **Who decides:** PO.

## RQ-06 Hub fields: location format, name uniqueness, capacity upper bound

- **Context and source:** AC1 (name, location, capacity ≥ 1), AC4 (field errors). No source defines the location format, uniqueness or a maximum; Table 3.1 has no hub capacity row; maps are out of scope.
- **Why it matters:** AC4 validation rules.
- **Alternatives:** location as free text (recommended, no maps) or coordinates; names unique per organization (recommended, so users can tell hubs apart) or not; maximum capacity none, or a technical bound such as 1000 to catch typos.
- **Recommendation:** free text up to 200 characters; unique name per organization (case-insensitive); technical upper bound 1000, labelled as technical.
- **Blocking:** blocks implementation of AC4 details only.
- **Who decides:** PO (format, uniqueness); team (technical bound).

## RQ-07 Who sets the margin parameter A

- **Context and source:** Table 3.1 "Hub margin (BR23) A = 0.75, Organisation". WW-23's list of per-organization rules does not include A; no story configures it.
- **Why it matters:** FR-009; "never hard-code other values" (brief).
- **Alternatives:** (1) per-organization column defaulting to 0.75, no write path yet; (2) a global constant until a story configures it; (3) add A to WW-23's rules.
- **Recommendation:** (1) now, (3) later if the PO wants it configurable.
- **Blocking:** non-blocking (default is approved).
- **Who decides:** PO (whether configurable), team (storage).

## RQ-08 Capacity decrease below the vehicles currently at the hub

- **Context and source:** BR11 "A hub never holds more vehicles than its capacity".
- **Why it matters:** FR-007; a decrease could otherwise leave a hub over capacity.
- **Alternatives:** (1) refuse (`HUB_CAPACITY_BELOW_OCCUPANCY`); (2) accept and block new arrivals until it drains.
- **Recommendation:** (1): it is what BR11 says.
- **Blocking:** non-blocking (follows from BR11); confirmation wanted.
- **Who decides:** PO.

## RQ-09 Scope of the operator placement operation

- **Context and source:** Jira "place vehicles at them"; AC2/AC6 need a placement; relocation between hubs is WW-33; UC8 "Vehicle with an active trip cannot be relocated".
- **Why it matters:** FR-010; avoids building relocation by the back door.
- **Alternatives:** (1) only vehicles with no current hub, not IN_USE/RESERVED, allocated; (2) also direct moves between hubs.
- **Recommendation:** (1).
- **Blocking:** blocks implementation of the placement endpoint.
- **Who decides:** PO with team.

## RQ-10 Seed transition for databases already seeded by WW-77

- **Context and source:** `VehicleService.java:79-84` refuses existing vehicles whose attributes differ; the loader never overwrites (`SyntheticDataLoader` comment); dropping `hub_id` and setting `active`/`currentHub` changes seeded rows and the manifest checksum.
- **Why it matters:** staging restart would fail after deploy.
- **Alternatives:** (1) new profile name, loaded only into a reset synthetic database; (2) guarded upgrade that rewrites only rows still identical to the old seed; (3) keep `hub_id` attributes and add hubs alongside.
- **Recommendation:** (1): staging data is synthetic; simplest and keeps fail-closed.
- **Blocking:** blocks implementation of the seed.
- **Who decides:** team (WW-77 owner and whoever runs staging).

## RQ-11 Seed activation vs WW-91

- **Context and source:** Jira WW-105 "set them active, so booking can be demoed before WW-91"; brief: activation as a product operation is WW-91. PR #84 also changes `FleetApi`.
- **Why it matters:** booking demos (WW-29/WW-30) need active vehicles before WW-91 exists; a second activation path could become a product operation by accident.
- **Alternatives:** (1) seed-only system path (extend `registerIfAbsent` with `currentHubId` and `active`), never exposed over HTTP; (2) wait for WW-91 and seed through its operation; (3) set the flag by SQL in the loader.
- **Recommendation:** (1): no HTTP surface, keeps the loader's fail-closed checks; (3) bypasses fleet.
- **Blocking:** non-blocking. **Who decides:** team.

## RQ-12 Which roles may read hubs

- **Context and source:** AC1 "only visible to that organization"; WW-29 (employees search by hub); `TenantContextFilter.java:38`.
- **Why it matters:** route security for the hub API and the consumers' needs.
- **Alternatives:** (1) operators (`FLEET_MANAGER`, `TECHNICIAN`) all; `CLIENT_MANAGER`, `EMPLOYEE` own organization; writes `FLEET_MANAGER` only; (2) client managers only among client roles, employees reach hubs through the search API (WW-29).
- **Recommendation:** (1): simplest for WW-29/WW-30 and still tenant-scoped.
- **Blocking:** non-blocking. **Who decides:** PO.

## RQ-13 Seed loader dependency (organization → fleet)

- **Context and source:** `SyntheticDataLoader.java:12` imports `fleet.api.FleetApi`; Table 4.4 allows fleet → organization only.
- **Why it matters:** with F12 option A, fleet → organization.api plus this import forms a package cycle.
- **Alternatives:** (1) move the loader to an application-level `seed` package in this story and add an ArchUnit rule; (2) leave it and accept the cycle; (3) move it into fleet.
- **Recommendation:** (1): small, mechanical, restores Table 4.4. (3) would make fleet create organizations.
- **Blocking:** non-blocking unless option A is chosen without it. **Who decides:** engineering.

## RQ-14 Editing hub name/location and deleting hubs

- **Context and source:** not in the ACs; UC8 "Manage hubs".
- **Why it matters:** operators will mistype names; deleting a hub with vehicles interacts with BR11/BR23.
- **Alternatives:** (1) out of scope for WW-105, later story; (2) add name/location edit now (no capacity effect); (3) add delete now (needs empty hub and a BR23 check).
- **Recommendation:** (1): no AC asks for it.
- **Blocking:** non-blocking. **Who decides:** PO.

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
