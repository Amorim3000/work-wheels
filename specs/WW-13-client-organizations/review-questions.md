> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-06 (AC rewording, PO), XD-07 (General quota, PO), XD-04 (PO via WW-105), XD-01/XD-02/XD-17 (WW-105 developer contract), WW-15/WW-36 (QA).

# WW-13 — Review questions and inconsistencies

This file is history. The original questions and text (written 2026-12-07, before the review) are kept unchanged; each now has an "Outcome (2026-12-07)" block with the decision, its provenance, evidence and status. Cross-cutting items follow the coordinator register (XD-nn). Nothing here changes Jira, the Product Specification or an ADR.

## RQ-1 — Order of organization creation, hubs and allocation under BR23 (blocking the spec)

**Context and source.**
- Jira WW-13 AC1: "Creating an organization with a name and a vehicle count allocates that many unallocated vehicles." Design note: "allocation must respect hub capacity (WW-105) atomically."
- BR23 (tier a): "the sum of effective capacities is at least the number of vehicles allocated to the organization". ADR 0011 (tier a): "Hub capacity validation happens on vehicle allocation, relocation, capacity changes and trip end."
- WW-105 AC3: "A capacity change, vehicle allocation or relocation that leaves fewer total effective hub places than the organisation's allocated vehicles is refused." WW-105 intro: hubs belong to a client organization.
- D-07 (tier b, discarded) relies on "BR23 being checked on allocation and relocation as well as on capacity changes". PR #80 review point 3 (tier c) asks that the capacity invariant hold under concurrency across allocation, relocation, capacity changes and returns.
- D-05 decided wording (tier b): "Vehicles not yet placed at a hub may stay at the **operator's location**." "A vehicle's current hub (where it is) is distinct from the **organization it is allocated to**." Earlier proposal: "Unallocated vehicles have no organization and may sit at an operator hub."
- Persona scenario S6 (Spec §2.2): "Before a new client begins using the service, Inês allocates suitable vehicles **within the institution's capacity**." UC8 order: "Register hubs and vehicles; allocate vehicles to organisations".

**The problem.** A brand-new organization has no hubs, so its total effective capacity is 0. BR23 counts vehicles **allocated** to the organization, not vehicles placed at its hubs. Any allocation of k > 0 vehicles at creation is therefore refused. AC1 as written cannot pass while BR23 holds.

**What D-05 does and does not solve.** The decided wording lets an allocated vehicle exist with no current hub, physically at the operator's location; so allocation does not need to place vehicles. But it does not change what BR23 counts: an allocated vehicle at the operator's location still counts against the organization's capacity. The earlier wording ("operator hub") would have suggested operator-owned hubs with capacity, but BR23 is per organization, so operator hubs would not help a client organization either. Neither wording removes the conflict. The decided wording also moves "unplaced" from unallocated vehicles to any vehicle, which matters for WW-105's seed (the current seed's unallocated vehicles carry a `hub_id` attribute, SyntheticDataset.java:82-88).

**Why it matters.** Blocks AC1, AC2 (WW-15 expects no organization persisted on refusal), the REST contract shape, and whether a separate "allocate to an existing organization" operation is needed.

**Alternatives.**
- **A. Two steps: create the organization first, register its hubs (WW-105), then allocate.** Creation accepts a name (and a count of 0, or no count); allocation to an existing organization is a separate operator action checked by BR23. Pros: BR23, ADR 0011 and D-07 untouched; matches S6 ("within the institution's capacity") and UC8 order; each step is small. Cons: AC1's wording ("creating … with a vehicle count allocates") changes to "create, then allocate"; WW-13 must add an "allocate to an existing organization" operation; AC2's "no organization persisted" (WW-15) no longer applies, only "no vehicle allocated".
- **B. One request carries the organization, its first hubs and the vehicle count.** All created in one transaction, BR23 checked at the end. Pros: AC1 kept literally; all-or-nothing including the organization (WW-15). Cons: WW-13 must create hubs, which WW-105 owns (contract crossing; WW-105's hub validation and RLS must be reusable inside one transaction); larger form and UI; the warning/margin case becomes part of creation.
- **C. BR23 counts only placed vehicles (or exempts vehicles at the operator's location).** Pros: AC1 kept literally, simplest. Cons: changes an approved rule (BR23, ADR 0011) and breaks the D-07 reasoning ("every vehicle always has a free place somewhere" stops holding once those vehicles are placed or returned); needs a PO decision and a Product Specification change. Not recommended.

**Recommendation.** Option A. It is the only one that keeps every approved rule as is, it follows the persona scenario and UC8 order, and it keeps hub ownership in WW-105. AC1 would read: "Given an organization with enough hub capacity, allocating k vehicles allocates k unallocated vehicles", with creation by name as today. If the PO wants a single step, B is the fallback, coordinated with WW-105.

**Blocking?** Blocks the spec (AC1/AC2 wording and the contract).
**Who decides.** PO (AC wording, BR23 meaning); team with WW-105 owner for B.


**Outcome (2026-12-07).**
- Decision: option A, the staged flow. Create organization (existing) → register hubs (WW-105) → allocate N (WW-13) → place (WW-105) → activate (WW-91). Organizations without hubs and vehicles are valid; a positive allocation that breaks BR23 is refused (new organization: C = 0, allocate 1 → `409 HUB_CAPACITY_BELOW_FLEET`). Option B (hubs in the creation request) and option C (changing BR23) are not taken.
- Provenance: Reviewer decision (XD-06). The AC1, AC2, AC3 and AC6 rewording is **Pending PO approval**; the Jira text is kept as written in spec.md.
- Evidence: BR23 and ADR 0011 (Official requirement); persona S6 "within the institution's capacity"; UC8 order; D-05, D-07 (PO decisions recorded in WW-107, PR #80 not merged yet); register XD-01, XD-06.
- Status: Decided by reviewer, pending PO approval (AC wording). Blocking for approval of the spec, not for preparing tests.
- Related: organizations that already have vehicles and no hubs (seed) stay below BR23 until XD-04 is decided (WW-105 PO-01); WW-13 adds no exception.
- Consequence (XD-07): the "General" department is created with F = 0, so its quota is 0 after allocation until the Client Manager raises it. PO alternatives (a) keep / (b) raise General to the new F when it still equals the old F. Pending PO approval; not decided here.

## RQ-2 — "Q10 optional allocation semantics" and the vehicle count bounds (blocking the spec)

**Context and source.** Jira WW-13 "Open decisions: Q10 optional allocation semantics (Spec Appendix B)." Appendix B of the Product Specification (revision 2026-11-30) has no Q-identifiers at all, and the repo has no "Q10" either (shared digest). The nearest text: "whether Hub–Vehicle denotes assigned hub or occupancy in transit and how unallocated inventory is represented" (Appendix B, "Additional PO questions"); §3.1 also says "optional assignments and transient occupancy require clarification as noted in Appendix B".

**Possible meanings.** (i) allocation is optional at creation (count may be 0 or omitted); (ii) a vehicle's organization is optional, i.e. how unallocated inventory is represented; (iii) the Hub–Vehicle optionality now answered by D-05.

**What the code says about (ii).** Unallocated = `vehicle.organization_id IS NULL` (V1__vehicle.sql:1,7; V7__tenant_row_level_security.sql:7; Vehicle.java:35; SyntheticDataset.java:73-77). The operator organization of V4 owns no vehicles. D-05 covers (iii).

**Why it matters.** Lower bound of the vehicle count (AC4 "invalid input"), and interacts with RQ-1 (option A needs count 0 or no count at creation). Upper bound: none stated anywhere.

**Alternatives.** a) count ≥ 1 required; b) count ≥ 0 (0 = create only); c) count omitted at creation (option A of RQ-1).

**Recommendation.** Ask the PO which text "Q10" refers to and fix the Jira reference. If RQ-1 option A: (c) at creation and count ≥ 1 on the allocation step; no upper bound other than availability and BR23.

**Blocking?** Blocks the spec (AC4 boundaries). **Who decides.** PO.


**Outcome (2026-12-07).**
- Decision: "Q10" is dropped as a reference. The real references are Appendix B ("how unallocated inventory is represented"), D-05 and BR23. Creation takes no count (meaning (c)); the allocation step takes a whole number 1 ≤ n ≤ 10 000 (the upper bound only guards arithmetic; real limits are supply and BR23). *Superseded 2026-12-13: the bound is 1 000, from measured lock usage (contract "Large requests").* Unallocated = `organization_id IS NULL`.
- Provenance: Reviewer decision (count ≥ 1, no count at creation); Engineering recommendation (upper bound 10 000). Jira text fix: Pending PO approval.
- Evidence: Product Specification Appendix B (no Q identifiers); V1, V7.
- Status: Decided by reviewer, pending PO approval of the Jira reference fix. Not blocking implementation.

## RQ-3 — Which vehicles are "unallocated" and eligible (blocking implementation)

**Context.** Jira says "unallocated vehicles" only. A vehicle with no organization can be AVAILABLE, RESERVED, IN_USE, MAINTENANCE or RETIRED (V1 check constraint) and active or inactive (V5; new vehicles start inactive, ADR 0013). An unallocated vehicle should not be reserved or in use (no organization can book it), but nothing enforces that.

**Why it matters.** The available number shown on a shortage (AC2, SC-004) and which vehicles a client receives.

**Alternatives.** a) any vehicle with no organization except RETIRED; b) only AVAILABLE (any active flag); c) only AVAILABLE and active.

**Recommendation.** (a) excluding RETIRED and MAINTENANCE, i.e. close to (b): retired vehicles are terminal (WW-91), vehicles in maintenance are not usable on arrival; the active flag stays independent (ADR 0013), activation is WW-91's job. Confirm with PO.

**Blocking?** Blocks implementation (not the spec structure). **Who decides.** PO.


**Outcome (2026-12-07).**
- Decision: eligible = `organization_id IS NULL` **and** state `AVAILABLE`, whatever the `active` flag. RESERVED, IN_USE, MAINTENANCE and RETIRED vehicles are not eligible and are not counted as available. This is eligibility for allocation only; it is not the allocated count F, which counts every allocated vehicle whatever its state (XD-02).
- Provenance: Reviewer decision (the original recommendation (a) "excluding RETIRED and MAINTENANCE" is narrowed to (b)). `active` independent: Official requirement (ADR 0013).
- Evidence: V1 state check; V5 / ADR 0013; review report decision 6.
- Status: Decided by reviewer. Product-visible but within the meaning of "unallocated vehicles"; included in the PO summary for information, not blocking.

## RQ-4 — The "first client administrator": role and timing (blocking AC3)

**Context.** Jira AC3: "The first client administrator can be set up for the new organization." There is no "client administrator" role; roles are ADMIN, FLEET_MANAGER, CLIENT_MANAGER, EMPLOYEE, TECHNICIAN (Role.java; V3 check). `ADMIN` is technical platform administration with no business permissions (Role.java comment; ADR 0014). A `FLEET_MANAGER` can already invite a `CLIENT_MANAGER` into a client organization (InvitationService.java:203, target = the organization's default department, InvitationService.java:243-257), and the Fleet area already has an invite form (app/frontend/src/pages/Areas.tsx:55). Xray WW-15 expects "no organization, vehicle assignment or administrator is persisted" on refusal, suggesting the administrator is part of the creation request. WW-36 case 1: "organization, allocation and administrator are persisted consistently".

**Overlap.** Invitations and provisioning are WW-85 (on main); account administration is WW-86. Building another invitation path in WW-13 would duplicate them.

**Alternatives.**
- **A. Separate step, existing endpoint.** After creation, the operator invites the first `CLIENT_MANAGER` with `POST /api/v1/invitations`. WW-13 only adds the UI link from "organization created" to the invite form preset with the new organization. Pros: no duplication; no Authentik call inside the allocation transaction. Cons: Xray WW-15/WW-36 wording must change (no administrator in the atomic unit).
- **B. Same request.** Creation request includes the administrator's email and name; the service calls `InvitationService.invite` in the same transaction (it already withdraws the Authentik invitation on rollback). Pros: matches WW-15/WW-36. Cons: identity provider and mail outages now fail organization creation (502 `IDENTITY_PROVIDER_UNAVAILABLE` / `MAIL_UNAVAILABLE`); allocation locks held during remote calls.

**Recommendation.** A, with "client administrator" = `CLIENT_MANAGER`. Ask QA to adjust WW-15 and WW-36.

**Blocking?** Blocks the spec for AC3. **Who decides.** PO (role meaning), QA (Xray wording), team.


**Outcome (2026-12-07).**
- Decision: option A. The "first client administrator" is a `CLIENT_MANAGER`, invited through the existing flow (`POST /api/v1/invitations`) as a separate step. No duplicate provisioning; no Authentik or SMTP call inside the allocation transaction. Identity-provider failures affect only the invitation (existing 502 codes), never the organization or its vehicles.
- Provenance: Reviewer decision; matrix `FLEET_MANAGER` → `CLIENT_MANAGER` per XD-15. AC3 wording and Xray WW-15/WW-36 text: Pending PO approval (wording) and QA (Xray).
- Evidence: Role.java, InvitationService.java, ADR 0014; proposed Xray text in traceability.md.
- Status: Decided by reviewer, pending PO approval (AC3 wording) and QA (Xray). Not blocking implementation of US2.

## RQ-5 — Does a shortage also roll back the organization? (depends on RQ-1)

Jira AC2: "nothing is allocated and the available number is shown". WW-15: "no organization, vehicle assignment or administrator is persisted". Under RQ-1 B, both hold. Under RQ-1 A, creation and allocation are separate, so only "nothing allocated" applies. **Recommendation:** decide with RQ-1. **Blocking:** spec (AC2 wording). **Who:** PO, QA.


**Outcome (2026-12-07).**
- Decision: resolved by RQ-1. On a shortage nothing is allocated; the organization and its hubs, created in earlier steps, are kept. WW-15's "no organization … or administrator is persisted" no longer applies; proposed WW-15 text in traceability.md.
- Provenance: Official requirement (Jira AC2 "nothing is allocated") + Reviewer decision (staged flow); WW-15 change: QA.
- Status: Decided by reviewer, pending QA (WW-15 text) and PO (AC2 wording, XD-06).

## RQ-6 — Is the ADMIN organization list "inspecting other organizations"? (non-blocking)

`GET /api/v1/organizations` returns all client organizations (id, name, kind, default department) to `ADMIN` (ProvisioningController.java:82-83; SecurityConfiguration.java:136-137), used to invite client managers. AC6 says users without operator rights cannot inspect other organizations; BR17 says only operator roles may cross organizations; ADR 0014 says ADMIN grants no business permissions.
**Alternatives:** a) keep (name list only is provisioning metadata, not tenant data); b) remove ADMIN from the list and leave client-manager invites to `FLEET_MANAGER`; c) keep ADMIN list but never extend it with allocation data.
**Recommendation:** (c): keep the existing list as is (WW-85/WW-86 territory) and make sure WW-13's allocation data (vehicle counts, vehicle ids) is never added to the ADMIN view.
**Blocking?** Non-blocking. **Who decides.** PO and WW-86 owner.


**Outcome (2026-12-07).**
- Decision: option (c). `ADMIN` keeps today's read-only list of organization metadata (id, name, kind, default department) needed to invite client managers. It gets no creation, allocation or business data. AC6 is clarified accordingly (Pending PO approval).
- Provenance: Reviewer decision; consistent with ADR 0014 (ADMIN has no business permission) and XD-15.
- Status: Decided by reviewer, pending PO approval of the AC6 wording. Not blocking.

## RQ-7 — Name uniqueness ignoring case (non-blocking)

`uq_organization_name` is case-sensitive (V3__identity.sql:8); vehicle identifiers are unique ignoring case (V5). "Invalid input" in AC4 could include near-duplicates. **Recommendation:** keep current behaviour (exact match) in WW-13; raise separately if wanted. **Who:** PO.


**Outcome (2026-12-07).** Decision: keep current validation, unique names case-sensitive (V3). Provenance: Reviewer decision. Status: Decided by reviewer; not blocking.

## RQ-8 — Which vehicles are picked, and may the operator choose types? (non-blocking)

Jira gives only a count; S6 says "suitable vehicles". **Alternatives:** a) system picks any eligible vehicles in a deterministic order; b) operator gives a count per type; c) operator picks vehicles. **Recommendation:** (a) for this story; (b)/(c) would be new ACs. **Who:** PO.


**Outcome (2026-12-07).** Decision: (a) the system picks eligible vehicles in a deterministic order (ascending vehicle id, which is also the lock order, XD-17). No manual choice, per-type quotas or optimisation. Provenance: Reviewer decision. Status: Decided by reviewer; not blocking.

## Engineering decisions consumed (not ours to decide)

- **F12** — which module enforces the capacity check atomically and which row is locked: decided in the WW-105 plan. WW-13's plan only states what it needs from it (plan.md, "Concurrency").

**Outcome (2026-12-07).** F12 option A is the register's basis (XD-01): `organization` owns hubs and the BR23 check, `fleet` provides the count through a port (XD-02). WW-13 calls `HubCapacity.admitAllocation` before updating vehicles, in the same transaction, and drops its own `countAllocated`. Lock order organization → vehicles ascending id (XD-17). Provenance: Official requirement (BR23) + Engineering recommendation; Developer contract with WW-105. Status: Engineering decision, pending WW-105 publishing the contract (blocking implementation).

## Inconsistencies found

1. **Jira WW-13 comment vs description.** Comment of 29 Nov: "moved to the backlog as a stretch item (D-14 in WW-107)". Description updated 1 Dec: "explicitly remains in I4 per the Product Owner's D-14 decision". Sprint field: I4. The description and D-14 in PR #80 ("US01 … Stays in I4") are newer.
2. **Missing Jira link.** WW-13 depends on WW-105 (BR23 check, hubs) by its own text, but has no "is blocked by" link to WW-105. WW-105's links block WW-29, WW-30, WW-33, WW-88, WW-23, not WW-13.
3. **"Q10" does not exist** in Appendix B or the repo (RQ-2). WW-23 cites the same.
4. **AC1 vs BR23 / ADR 0011 / WW-105 AC3 / D-07** (RQ-1): a new organization has zero capacity, so allocation at creation is refused by rule.
5. **Jira AC2 vs Xray WW-15:** "nothing is allocated" vs "no organization, vehicle assignment or administrator is persisted" (RQ-5, RQ-4).
6. **Xray WW-36 case 2** "insufficient capacity or invalid fields": "capacity" could mean unallocated vehicles (AC2) or hub capacity (BR23); split it into two Tests. **WW-36 case 4** "user without platform permission": "platform permission" suggests the ADMIN role, which by ADR 0014 has no business permission; AC6 says "operator rights".
7. **BR23 wording in product-baseline** names only "a capacity change that breaks it is refused", while ADR 0011 and D-07 say allocation and relocation too (already listed in PR #80's external sync).
8. **D-05 wording drift**: earlier proposal "Unallocated vehicles … may sit at an operator hub" vs decided "Vehicles not yet placed at a hub may stay at the operator's location". The diagram in PR #80 (`vehicle-hub.mmd`) follows the decided wording.
9. **Code comment vs product scope:** `Organizations` says "full management belongs to US01/US02" (Organizations.java:11) and V1 says `organization_id` "is the allocation (US01)"; consistent with WW-13, noted for traceability.
10. **Overlap WW-13 / WW-105 on "allocation refused by BR23":** both stories' ACs name it. Proposed split: WW-105 tests the check itself; WW-13 tests that allocation calls it atomically (test-strategy.md).
11. **Jira Development panel** shows one open PR for WW-13; the only open PR mentioning WW-13 is #80 (decision record), not an implementation.

**Outcome (2026-12-07), per item.**
1. Resolved by source: the 1 Dec description and D-14 (PO decision recorded in WW-107, PR #80 not merged yet) keep WW-13 in I4.
2. Open, not blocking the spec: Jira owner to add "WW-105 blocks WW-13" (tasks T004).
3. Decided by reviewer (RQ-2); Jira fix pending PO.
4. Decided by reviewer (RQ-1, staged flow XD-06); AC wording pending PO approval.
5. Decided by reviewer (RQ-5); WW-15 text pending QA (traceability.md).
6. Proposed WW-36 split and case-4 wording in traceability.md; pending QA.
7. Recorded in the register (XD-01): D-07 BR23 wording sync already listed in PR #80; pending PO (external sync).
8. Resolved by source: D-05 decided wording applies; unallocated vehicles have no hub (XD-13).
9. No action (consistent).
10. Engineering decision: WW-105 tests the rule; WW-13 tests that allocation calls it (test-strategy.md, "Owned here vs owned elsewhere").
11. No action; the open PR is #80 (decision record).

## Cross-story review (2026-12-07)

Recorded after all nine I4 specs were drafted. These are coherence notes. None is a decision; each needs review with the stories named.

- C1: **Count of allocated vehicles: one owner.** WW-105 declares `HubOccupancy.vehiclesAllocatedTo(organizationId)` in `organization.api` (implemented by fleet) for BR23. WW-13 proposes `fleet.api.countAllocated(orgId)` and WW-23 RQ-14 asks where the count comes from. Recommendation: WW-105's `HubOccupancy` is the single source. WW-13 drops `countAllocated`, and WW-23 (quota ≤ allocated, BR2) reads the same count. The "which vehicles count" question (WW-105 RQ-05, WW-13 RQ-3) is answered once.
- C4: **Margin warning code.** WW-23 used `HUB_MARGIN`; the code and shape are WW-105's `HUB_MARGIN_LOW` warning. WW-23's contract was aligned. WW-13 and WW-33 already cite "the WW-105 capacity code": for the blocking part it is `HUB_CAPACITY_BELOW_FLEET` (BR23) and for BR11 `HUB_FULL`.
- C8: **BR23 bootstrap: one PO decision for WW-13 RQ-1 and WW-105 RQ-02.** A new organization has no hubs (capacity 0), so BR23 refuses any allocation (WW-13). The seeded organizations already have allocated vehicles and no hubs (WW-105). Both come down to the order of hub registration and allocation, and to whether an organization may sit below BR23 until its hubs exist.
- C9: **API error conventions differ between drafts.**
  - Existing provisioning code uses `INVALID_REQUEST`; other code and most drafts use `VALIDATION_FAILED`.
  - 422 vs 400 for validation.
  - 404 vs 403 for another organization's id.
  WW-22 Q9/Q13 raise this. Recommendation: one team decision recorded against ADR 0016 before the first of these stories merges.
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

**Outcome (2026-12-07), cross-story items.**
- C1: Resolved by the register (XD-02). WW-13's `countAllocated` is removed; F comes from WW-105's `HubOccupancy.vehiclesAllocatedTo`; RQ-3 is about eligibility, not about F.
- C4: Resolved (XD-14): warnings use `HUB_MARGIN_LOW`; BR23 refusal `409 HUB_CAPACITY_BELOW_FLEET`.
- C8: Resolved for WW-13 by the staged flow (XD-06). What remains is XD-04 (organizations that already have vehicles and no hubs), Pending PO approval through WW-105; WW-13 adds no exception.
- C9: Resolved by the register (XD-14) for the new endpoint (422 `VALIDATION_FAILED`, 404 unknown organization, 409 refusals). The existing `POST /api/v1/organizations` keeps `400 INVALID_REQUEST` (see Escalations).
- C10: WW-13 no longer extends `fleet.api` (allocation is fleet-internal). Merge order with WW-105 and PR #84 still matters; no migration in WW-13 (XD-20).
- C14: Engineering decision as proposed; WW-119 scenario 4/8 move is QA's (traceability.md).

## Differences between the review report and the register (2026-12-07)

Recorded as required by the brief; the register wins for cross-cutting items.

- **Eligibility vs counting:** the report lists RETIRED among the states that are not eligible for allocation. That is about eligibility, not about F; the register (XD-02) counts RETIRED vehicles that are still allocated. Both hold; the spec says "only `AVAILABLE` is eligible" and never "excludes RETIRED" for the count.
- **Organization orchestrator:** the original plan put allocation in an `organization` orchestrator calling `fleet.api`. The report keeps "one transaction" without saying where; Table 4.4 and the register's F12 option A (fleet implements the count port) make that a package cycle. The allocation moves into `fleet` (Engineering recommendation).
- **Margin arithmetic:** the report writes "allocated + additional ≤ 0.75 × effective capacity"; the register states it as `A × C ≥ F` with exact arithmetic. Same rule; the spec uses the register's form (4 × F ≤ 3 × C at A = 0.75).
- **Lock order:** the report says "organization before vehicles" (F12 of WW-105); the register XD-17 is the same; no difference.

## Escalations (not decided here)

- **E1 — HTTP for the existing creation endpoint:** XD-14 says validation errors are `422 VALIDATION_FAILED`; `POST /api/v1/organizations` on main answers `400 INVALID_REQUEST`. WW-13 reuses that endpoint unchanged, so the two codes coexist. Who decides: team (ADR 0016 owner) — whether a story should migrate existing provisioning endpoints.
- **E2 — "Idempotent repeat → 200" (XD-14) does not fit an additive operation.** "Allocate 10" sent twice allocates 20 if supply and BR23 allow. Proposed guard: optional `expectedAllocatedCount`, `409 ALLOCATION_CHANGED` on mismatch (no table). Needs developer agreement and a register note that XD-14's idempotency rule applies to state-setting operations only. The guard also relies on WW-105's `CapacityDecision.allocatedVehicles` being F before the addition, which WW-105's contract does not state yet.
  - **Coordinator note (2026-12-07):** the WW-105 dependency is resolved. WW-105 now states in `contracts/capacity-check.md` §4 (commit 4f4e0d3) that `CapacityDecision.allocatedVehicles` is F before the change (property 7, confirmed). The rest of E2 (the optional guard and the XD-14 register note) is unchanged by this note.
- **Note (not an escalation) — vehicle pick under contention:** the plain `ORDER BY id LIMIT k FOR UPDATE` form is expected not to give false shortages; concurrency test 5 checks it, and a single re-pick is added only if the test shows otherwise.
- **E3 — XD-07 option (b)** would make WW-13 lock and write a department (WW-23's quota column) inside the allocation transaction. Lock order organization → department → vehicle is consistent with XD-17, but the "Allocate N vehicles" row of XD-17 lists only organization → vehicles; the register would need updating if the PO picks (b).


## Coordinator decisions, batch A2 (2026-12-07)

Added after the consolidation; earlier text above is kept as history.

- **BR23 formula not restated.** WW-13 cites WW-105's `CapacityDecision` (`admitAllocation`) and margin A from `organization.hub_margin` instead of writing the formula; the arithmetic note in "Differences between the review report and the register" above stays as history. Test oracles in test-strategy.md keep their own worked numbers (independent oracles).
- **Allocation history:** Developer contract with WW-91. WW-91 owns the vehicle-history table and adds the history write into WW-13's allocation (cause `ALLOCATED`, organization at change time). Nothing to build in WW-13.
