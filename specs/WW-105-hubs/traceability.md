> Status: Draft — review consolidated 2026-12-07; not approved.

# Traceability: WW-105

**Update 2026-12-11:** the scenarios of the test design now run in `AcceptanceIT` (`app/backend/src/test/resources/features/organization/hubs.feature`, 92 scenarios, all passing locally) and the integration cases in `hub/HubCapacityIT` and `hub/HubConcurrencyIT`; results in [handoff.md](handoff.md). These are local and CI runs, **not Xray executions**: no Xray execution exists for WW-105 and the tags stay `@TEST_pending` until QA creates the per-criterion Tests.

Originally: **these are test designs, not executed tests.** Umbrella Test [WW-119](https://work-wheels-tqs.atlassian.net/browse/WW-119) (To Do, labels `not-executed`, `split-per-ac`) is to be split by QA into one Test per criterion before implementation; per-criterion Test keys are "pending". Tags follow the QA Manual: `@REQ_WW-105` on every scenario, `@TEST_WW-<key>` once QA creates the Test.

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

## Test design 2026-12-11 (independent agent)

Designed from the requirements before implementation; not executed, not approved. Scenarios are in [test-design/WW-105.feature](test-design/WW-105.feature); integration-level concurrency and isolation cases in [test-design/concurrency-and-isolation.md](test-design/concurrency-and-isolation.md); findings in [test-design/README.md](test-design/README.md). One Xray Test per criterion, several scenarios under the same `@TEST_` key (jira-xray conventions, PR #104). Titles reuse the per-criterion Tests proposed above.

| AC id | Scenarios in WW-105.feature | Integration cases | Proposed Xray Test title |
| --- | --- | --- | --- |
| AC1 | "Operator registers a hub for a client organization and only that organization sees it"; "Boundary values of a valid hub are accepted" (outline, 5 rows); "The same hub name may exist in two organizations" | I-1, I-4 (read columns) | AT-US23-01 Hub registration visible to its organization only |
| AC2 | "Placing a vehicle at a hub respects its capacity" (outline 4/5, 5/5); "A full hub refuses the sixth vehicle and still holds five (Jira AC2 verbatim)"; "The limit is the effective capacity when a client rule capacity is set"; "Occupancy counts every vehicle at the hub whatever its state, and no vehicle in a trip"; `@pending_po` "No exceptional capacity: a hub at its effective capacity refuses another vehicle while physical space exists" (XD-05) | C-1, C-3, C-4 | AT-US23-02 Hub at capacity refuses another vehicle |
| AC3 | "Physical capacity change against 60 allocated vehicles" (outline 80/79/70/60/59); "Hub registration against 60 allocated vehicles" (outline 80/79/70/60/59); "The margin warning reports the numbers it was computed from"; "Every allocated vehicle counts, whatever its state or active flag"; "An organization without vehicles registers a hub with no warning"; "A capacity decrease never goes below the vehicles parked at the hub" (outline 15/14/10); "Physical capacity never goes below an explicit client rule capacity, and never edits it" (outline 15/14/25); "A capacity change with a stale version is refused and the other change is kept"; "An organization already below BR23 may register one hub that covers its fleet"; `@pending_po` "An organization already below BR23 cannot register a hub that still leaves it below (literal BR23)" (XD-04) | C-2, C-5, C-7, C-8, C-9, C-10 | AT-US23-03 Capacity change respects fleet size and margin |
| AC4 | "Invalid hub registrations fail with field errors and store nothing" (outline, 18 rows); "Several invalid fields are all reported at once"; "A duplicate name in the same organization, also by case or whitespace, is refused" (outline, 3 rows); "Invalid capacity changes fail with field errors and change nothing" (outline, 5 rows); `@pending_po` "An unknown organization in the registration body is a field error (Jira AC4)" | C-6, I-5 | AT-US23-04 Invalid hub input rejected with field errors |
| AC5 | "A user of another organization reading a hub by id gets the same not found as for a random id" (outline, 2 roles); "A user of another organization never sees the hub in a list, also when filtering by its organization" (outline, 4 rows); "A user of another organization cannot change a hub or place a vehicle at it, and learns nothing" (outline, 4 rows; 403, see README F-01) | I-1, I-2, I-3, I-4, I-6 | AT-US23-05 Hub isolated from other organizations |
| AC6 | "Two placements on the last free place at the same time" (`@concurrency`; proof in C-1) | C-1 | AT-US23-06 Concurrent placements on the last place |
| (no AC) FR-010, FR-016 placement rules | `@RULE_PLACEMENT`: "Initial placement accepts only an allocated vehicle at the operator's location" (outline, 4 rows); "Repeating a placement at the same hub changes nothing, even when the hub is now full"; "Placement with an unknown vehicle or hub is not found" (outline, 2 rows) | C-4, I-5, I-6 | Proposed for QA: fold into AT-US23-02, or a separate "AT-US23 Initial placement preconditions" (QA decides) |
| (no AC) FR-017 | `@RULE_TELEMETRY`: "Telemetry reporting a hub never changes the current hub" | I-7 | none proposed (unit/integration evidence only) |
| (no AC) authorization matrix (D-WW105-17) | `@RULE_AUTHZ`: "Only the fleet manager registers hubs, changes physical capacity and places vehicles" (outline, 10 rows) | I-4 | Proposed for QA: fold into AT-US23-05 or keep as evidence for the QA Manual security gate |

## Where each design case runs (2026-12-11)

| Design | Executable test |
| --- | --- |
| AC1–AC6, `@RULE_PLACEMENT`, `@RULE_TELEMETRY`, `@RULE_AUTHZ` scenarios | `features/organization/hubs.feature` via `AcceptanceIT` (steps in `acceptance/HubSteps.java`) |
| C-1 … C-10 (concurrency) | `hub/HubConcurrencyIT.java` |
| I-1 … I-7 (isolation, contract) | `hub/HubCapacityIT.java` (RLS per scope, MANDATORY, fail closed, foreign hub = random id) |
| BR11/BR23 boundaries | `organization/domain/CapacityRuleTest.java`, `HubTest.java`, `fleet/domain/VehicleHubTest.java` |
| FR-018 hub views, FR-021 current-hub read | `hub/HubCapacityIT.java` |
| Seed with real hubs (FR-019, SC-005) | `seed/SyntheticDatasetTest.java`, `seed/SyntheticDataLoaderIT.java` |
| Hub page (FR-020) | `app/frontend/src/pages/Hubs.test.ts`, `app/e2e/tests/hubs.spec.ts` (no axe yet: team dependency decision) |
| OpenAPI | `api/OpenApiIT.java` |
