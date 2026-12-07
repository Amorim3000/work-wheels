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
