> Status: Draft — review consolidated 2026-12-07; not approved.

# Traceability: WW-105

**These are test designs, not executed tests.** No Xray execution exists for WW-105. Umbrella Test [WW-119](https://work-wheels-tqs.atlassian.net/browse/WW-119) (To Do, labels `not-executed`, `split-per-ac`) is to be split by QA into one Test per criterion before implementation; per-criterion Test keys are "pending". Tags follow the QA Manual: `@REQ_WW-105` on every scenario, `@TEST_WW-<key>` once QA creates the Test.

| Jira AC | FR / BR / UC (spec) | Proposed Gherkin scenario | Umbrella Test | Proposed per-criterion Test (to be created by QA) | Tags |
| --- | --- | --- | --- | --- | --- |
| AC1 register, visible to that organization only | FR-001, FR-002, FR-018; FR-O2, UC8, N1 | "Operator registers a hub for a client organization and only that organization sees it" | WW-119 (scenario 1) | AT-US23-01 Hub registration visible to its organization only | `@REQ_WW-105 @TEST_pending` |
| AC2 capacity 5 refuses a 6th | FR-006; BR11, N1 | "A full hub refuses another vehicle" (5 held, 6th refused, still 5) | WW-119 (scenario 2) | AT-US23-02 Hub at capacity refuses another vehicle | `@REQ_WW-105 @TEST_pending` |
| AC3 BR23 refusal and margin warning | FR-007, FR-007a, FR-008, FR-009, FR-012, FR-014; BR23, ADR 0011; XD-01, XD-02, XD-03 | Scenario Outline "Capacity change against 60 allocated vehicles": 80 accepted / 79 warning / 70 warning / 60 warning / 59 refused | WW-119 (scenarios 3, 4) | AT-US23-03 Capacity change respects fleet size and margin | `@REQ_WW-105 @TEST_pending` |
| AC4 invalid input, nothing saved | FR-003 | Scenario Outline "Invalid hub input shows field errors" (missing name, capacity 0, latitude out of range, unknown organization: 422, Jira AC4); duplicate name in the organization: 409 `HUB_NAME_TAKEN`, nothing saved | WW-119 (scenario 5) | AT-US23-04 Invalid hub input rejected with field errors | `@REQ_WW-105 @TEST_pending` |
| AC5 other organization cannot see or use the hub | FR-002; BR17, ADR 0016 | "A user of another organization gets not found for the hub, even by id" | WW-119 (scenario 6) | AT-US23-05 Hub isolated from other organizations | `@REQ_WW-105 @TEST_pending` |
| AC6 last free place, only one succeeds | FR-010, FR-011, FR-013; BR11; XD-17 | "Two placements on the last free place at the same time": Given a hub with capacity 5 holding 4 vehicles, When two operators place two different vehicles at it at the same time, Then exactly one placement succeeds, the other is refused as hub full, and the hub holds 5 vehicles. The concurrency itself is proven by `VehiclePlacementConcurrencyIT` (50 + 1 runs) | WW-119 (scenario 7) | AT-US23-06 Concurrent placements on the last place | `@REQ_WW-105 @TEST_pending` (tag the IT via the Xray JUnit mapping, `doc/content/development/jira-xray.md`) |

## Conflicts between the umbrella WW-119 and the story's scope

- **Scenario 4** ("checked for all three operations": capacity change, allocation, relocation). In WW-105 only capacity changes are an operation of this story; allocation is WW-13 and relocation WW-33 (out of scope in Jira). WW-105 verifies the shared check directly; the allocation and relocation cases belong to WW-36/WW-15 (WW-13) and WW-48 (WW-33). Also, a same-organization relocation does not change either side of BR23, so it can only fail on BR11 at the destination (XD-01).
- **Scenario 4 cites D-07** as a source of the invariant; D-07 was discarded by the PO as covered by BR23. The source is BR23 / ADR 0011.
- **Scenario 8** (current hub; "a completed relocation changes its current hub atomically") has no Jira AC in WW-105, and its wording does not match XD-13: the vehicle leaves the origin when the technician starts (currentHub null) and reaches the destination at completion, two separate transactions. The semantics are a contract here ([contracts/vehicle-current-hub.md](contracts/vehicle-current-hub.md)); the relocation test is WW-33's, and the scenario wording needs QA/PO alignment.
- **Scenario 1** says "listed for that organization only"; operator roles also see all hubs (ADR 0016). Wording to align.
- **Scenario 3** gives 80/70/59 only; this design adds 79 and 60 as boundary values of the same rule (not new criteria).

## Consumer-owned tests (not WW-105 Xray Tests)

Allocation (WW-13), rule capacity (WW-23), relocation (WW-33), trip start (WW-87) and return (WW-88) each trace their own call of the capacity contract to their own Jira ACs and Tests (see [test-strategy.md](test-strategy.md)).

## Not traced to a Jira AC

- `currentHub` read in `fleet.api` (FR-021, Developer contract with WW-34): unit test, no Xray Test proposed. The two-hub technician scenario agreed in PR #105 belongs to WW-34/WW-33 acceptance.
- Seed with four real hubs (Jira design note): planned `SyntheticDatasetTest` / `SyntheticDataLoaderIT`, no Xray Test proposed.
- Hub page accessibility (Jira "Playwright hub page with axe"): evidence for the QA Manual accessibility gate, not an AC.
