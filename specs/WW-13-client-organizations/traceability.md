> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-06 (AC rewording, PO); WW-15/WW-36 correction (QA); per-criterion Test keys (QA).

# WW-13 — Traceability

**These are test designs, not executed tests.** Per-criterion Tests do not exist yet; QA creates them. TEST keys are "pending". Jira and Xray are not edited by this spec.

| Jira AC (official) | Staged wording | FR / BR / UC | Proposed Gherkin scenario | Existing Xray Test | Proposed per-criterion Test (QA) | Tags |
| --- | --- | --- | --- | --- | --- | --- |
| AC1 | allocate to existing organization (Pending PO approval) | FR-002–FR-008; FR-O7, BR23, UC8 | "Operator allocates k eligible vehicles to a client organization within its hub capacity" | WW-36 case 1 (to correct) | AT-US01-AC1 — Allocate the requested number of eligible unallocated vehicles | `@REQ_WW-13 @TEST_<pending>` |
| AC2 | + "organization and hubs unchanged" (Pending PO approval) | FR-003, FR-005 | "Allocation above the eligible vehicles is refused and shows the available number" | **WW-15** (to correct) | WW-15 (kept, atomic) | `@REQ_WW-13 @TEST_WW-15` |
| AC3 | `CLIENT_MANAGER` via existing invitation (Pending PO approval) | FR-010; ADR 0014 | "Operator invites the first client manager of the new organization" | WW-36 case 1 (part, to correct) | AT-US01-AC3 — Invite the first client manager | `@REQ_WW-13 @TEST_<pending>` |
| AC4 | unchanged | FR-012, FR-013; ADR 0016 | "Invalid allocation or organization input saves nothing" (outline) | WW-36 case 2 (part, to split) | AT-US01-AC4 — Invalid input saves nothing | `@REQ_WW-13 @TEST_<pending>` |
| AC5 | unchanged | FR-009; ADR 0003 | (IT, not Gherkin) "Concurrent allocations never assign the same vehicle twice" | WW-36 case 3 | AT-US01-AC5 — Concurrent allocations never share a vehicle | `@REQ_WW-13 @TEST_<pending>` |
| AC6 | clarified (Pending PO approval) | FR-011; BR17, ADR 0002/0014/0016 | "Non-operator roles cannot create organizations, allocate vehicles or read other organizations" | WW-36 case 4 (to correct) | AT-US01-AC6 — Non-operators cannot create, allocate or read other organizations | `@REQ_WW-13 @TEST_<pending>` |
| (BR23 on allocation) | — | FR-007; BR23, ADR 0011, D-07 | "Allocation beyond total hub capacity is refused; below the margin it warns" | WW-36 case 2 (part, to split); WW-119 scenarios 4/8 (WW-105 umbrella) | AT-US01-BR23 — Allocation respects hub capacity | `@REQ_WW-13 @BR23 @TEST_<pending>` |

## Proposed Xray corrections for QA (text only; not applied in Jira/Xray)

Preserve every existing Test Run and the original text in each Test's history (QA Manual: "Preserve all historical Test Runs and refine atomic cases"). The corrections depend on the PO approving the staged AC wording (XD-06); until then QA may keep the current text and mark it "pending AC sync".

### WW-15 — "AT-US01 — Reject organization allocation above available fleet"

Current (2026-11-27):

> **Given** a fleet manager and exactly 2 available, unallocated vehicles
> **When** the manager attempts to create a client organization requesting 3 vehicles
> **Then** creation is rejected with the reason and current available count (2)
> **And** no organization, vehicle assignment or administrator is persisted.

Proposed:

> **Given** a fleet manager, an existing client organization whose hubs can hold at least 3 more vehicles, and exactly 2 eligible unallocated vehicles (state AVAILABLE, no organization)
> **When** the manager allocates 3 vehicles to that organization
> **Then** the allocation is refused with code INSUFFICIENT_VEHICLES and available count 2
> **And** no vehicle is allocated, and the organization and its hubs are unchanged.

Suggested title: "AT-US01 — Reject vehicle allocation above available fleet". Why: under BR23 a new organization has no capacity, so "create requesting 3 vehicles" is refused by BR23 before supply is checked; the administrator is a separate invitation step (RQ-1, RQ-4, RQ-5).

### WW-36 — "AT-US01 — Create and allocate a client organization" (umbrella)

| Case | Current | Proposed |
| --- | --- | --- |
| 1 | "Given an authorized fleet manager and sufficient unallocated vehicles, when a client organization is created, then the organization, allocation and administrator are persisted consistently" | Split. 1a: "Given a fleet manager, when a client organization is created with a valid name, then it exists with its General department and no hubs or vehicles." 1b (AC1): "Given a client organization with hubs of total effective capacity 80, 50 allocated vehicles and 20 eligible unallocated vehicles, when the fleet manager allocates 10, then exactly 10 previously unallocated vehicles belong to it and no warning is returned." 1c (AC3): "Given a new client organization, when the fleet manager invites a person as CLIENT_MANAGER of it, then an invitation scoped to that organization is issued." |
| 2 | "Given insufficient capacity or invalid fields, when creating, then no partial changes are persisted" | Split into: 2a (AC2) → covered by WW-15. 2b (BR23): "Given a client organization with total effective capacity 80 and 50 allocated vehicles, when the fleet manager allocates 31, then the request is refused with HUB_CAPACITY_BELOW_FLEET and nothing changes; when the fleet manager allocates 11, then it succeeds with warning HUB_MARGIN_LOW." 2c (AC4): "Given invalid input (blank or duplicate name; vehicle count missing, 0, negative or not whole), when submitted, then it is refused and nothing is saved." |
| 3 | "Given concurrent allocations for the last available vehicles, when executed, then at most the available quantity is allocated" | Keep; add: "and no vehicle is allocated to two organizations, and each request receives all its vehicles or none." |
| 4 | "Given a user without platform permission, when requesting another organization's data, then access is denied." | "Given a user who is not a fleet manager (client manager, employee, technician or platform admin), when they try to create an organization or allocate vehicles, then access is denied (403); and given a client manager of organization A, when they list organizations, then organization B and unallocated vehicles are not visible." Why: "platform permission" reads as `ADMIN`, which has no business permission (ADR 0014); AC6 says "operator rights". |

### WW-119 (WW-105 umbrella), scenarios 4 and 8

These test "allocation refused by BR23". Proposal (C14): WW-105 keeps the rule tests; the allocation path moves to the WW-13 BR23 Test above (QA decides).

## Other links to fix in Jira (Jira owner; not done here)

- Add "WW-105 blocks WW-13".
- Replace "Q10 optional allocation semantics" in WW-13's "Open decisions" with Appendix B / D-05 / BR23 (RQ-2).

## Test design 2026-12-11 (independent agent)

Designed from the requirements before implementation; not executed, not approved. Scenarios are in [test-design/WW-13.feature](test-design/WW-13.feature); integration-level concurrency and isolation cases in [test-design/concurrency-and-isolation.md](test-design/concurrency-and-isolation.md); findings in [test-design/README.md](test-design/README.md). One Xray Test per criterion, several scenarios under the same `@TEST_` key. Titles reuse the per-criterion Tests proposed above.

| AC id | Scenarios in WW-13.feature | Integration cases | Proposed Xray Test title |
| --- | --- | --- | --- |
| AC1 | "Operator allocates k eligible vehicles to a client organization within its hub capacity"; "The system picks the eligible vehicles itself in ascending id order" (design wording, see FR-006 as amended: lock-key order); "Allocating exactly the eligible supply leaves none"; "Only AVAILABLE unallocated vehicles are eligible, whatever their active flag" (outline, 2 rows); "A vehicle with an unresolved maintenance ticket is not eligible and not counted" (`@needs_WW-116`); `@pending_po` "Creating an organization with a name and a vehicle count allocates that many unallocated vehicles (Jira AC1 verbatim)" (XD-06); `@pending_po @needs_WW-23` "Allocation never changes a department quota" (XD-07) | C-5, C-6, C-7 | AT-US01-AC1 — Allocate the requested number of eligible unallocated vehicles |
| BR23 | "Allocation against hubs of total effective capacity 80 with 50 allocated vehicles" (outline 10/11/30/31); "The BR23 refusal reports the numbers it was computed from"; "A new organization without hubs cannot receive vehicles"; "An organization already below BR23 receives no further vehicles"; "Every allocated vehicle counts in F, whatever its state or active flag"; "The capacity used is the effective capacity, not the physical one"; "When BR23 and the supply both fail, the capacity refusal is reported" | C-3, C-4 | AT-US01-BR23 — Allocation respects hub capacity |
| AC2 | "Allocation above the eligible vehicles is refused and shows the available number" (outline 2/3, 0/1) | C-1, C-2, C-5 | WW-15 (kept, text correction proposed above) |
| AC3 | "Operator invites the first client manager of a new organization"; "An identity provider failure changes neither the organization nor its vehicles" | — | AT-US01-AC3 — Invite the first client manager |
| AC4 | "An invalid vehicle count is refused with a field error and nothing changes" (outline, 6 rows); "Allocation to an unknown or non-client organization is not found" (outline, 2 rows); "Invalid organization creation saves nothing (existing validation, unchanged)" (outline, 4 rows); "Organization names are unique case-sensitively"; `@pending_contract` "A repeated allocation with a stale expected count is refused" | I-3 | AT-US01-AC4 — Invalid input saves nothing |
| AC5 | "Two organizations competing for the same supply" (`@concurrency`); "Two allocations to the same organization never break BR23 together" (`@concurrency`) | C-1, C-2, C-3, C-8, C-9 | AT-US01-AC5 — Concurrent allocations never share a vehicle |
| AC6 | "Users without operator rights cannot create organizations or allocate vehicles" (outline, 8 rows); "A client manager sees neither other organizations nor unallocated vehicles"; "The platform admin sees organization names to invite client managers, but no allocation data"; "Allocated vehicles become visible to their organization only" | I-1, I-2, I-4, I-5 | AT-US01-AC6 — Non-operators cannot create, allocate or read other organizations |

## Executable tests (2026-12-12)

Automated, run locally; no Test keys and no Xray result exist yet.

| Jira AC | What runs | Not demonstrated |
| --- | --- | --- |
| AC1 (staged wording) | `VehicleAllocationIT`, `VehicleAllocationEligibilityTest`, `organization-allocation.feature`, `allocation.spec.ts` | The literal Jira AC1 (create with a count), which BR23 makes impossible; waits for the PO (XD-06) |
| AC2 | `VehicleAllocationIT`, the shortage scenario, `Allocation.test.ts` | — |
| AC3 | `VehicleAllocationIT` (invitation and provider failure), the staged set-up scenario and browser journey | Delivery of the e-mail for the new organization is covered by `invitations.spec.ts`, not repeated here |
| AC4 | `VehicleAllocationIT` (invalid bodies, unknown or operator organization) | — |
| AC5 | `VehicleAllocationConcurrencyIT` (real PostgreSQL) | Allocation against initial placement and a mixed load watch (design C-8, C-9) |
| AC6 | `VehicleAllocationIT` (role matrix, visibility before and after) | — |
| BR23 on allocation | `VehicleAllocationIT`, the outline 10/11/30/31 | Rule capacity and already-below-BR23 cases are covered at WW-105's level (`HubCapacityIT`), not through this route |

The design scenario "in ascending id order" and case I-3 "lowest eligible" no longer match FR-006 as amended (lock-key order).
