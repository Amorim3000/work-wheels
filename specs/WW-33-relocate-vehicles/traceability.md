> Status: Draft for review, not approved. Prepared 2026-12-07.

# Traceability: WW-33 — Relocate vehicles between hubs

**These are test designs, not executed tests.** No Xray Test Execution exists for WW-33. Umbrella Test: [WW-48](https://work-wheels-tqs.atlassian.net/browse/WW-48) "AT-US13 — Relocation authorization and atomic completion" (To Do, not executed, not split). Per-criterion Tests are to be created by QA; their keys are pending.

| Jira AC | Requirements | Proposed Gherkin scenario | Umbrella Test | Proposed per-criterion Test (to be created by QA) | Tags |
| --- | --- | --- | --- | --- | --- |
| AC1 Relocation ticket (vehicle, origin, destination) created and assigned | FR-O8; UC8; Spec §3.3.3; spec FR-001–004, FR-012 | `Scenario: A fleet manager opens a relocation between two hubs of one organization and assigns it` | WW-48 (scenarios 1, 2) | "AT-US13-AC1 — Relocation ticket with route is created and assigned to a technician" | `@REQ_WW-33 @TEST_<pending>` |
| AC2 Vehicle stays at origin until completion | D-05 (tier b); spec FR-005 [NEEDS CLARIFICATION Q1] | `Scenario: Before completion the vehicle's current hub is still the origin` | WW-48 (scenario 3, see conflict) | "AT-US13-AC2 — Uncompleted relocation leaves the vehicle at its origin" | `@REQ_WW-33 @TEST_<pending>` |
| AC3 Completion moves atomically, respecting destination capacity | BR11, BR23, ADR 0011; spec FR-006–008, FR-011 | `Scenario: Completing moves the vehicle and both hub counts together` / `Scenario: Completion into a full hub is refused and nothing changes` / `Scenario: Concurrent completions into the last free place, exactly one succeeds` | WW-48 (scenario 4) | "AT-US13-AC3a — Atomic move"; "AT-US13-AC3b — Full destination refused"; "AT-US13-AC3c — Concurrent last place (concurrency)" | `@REQ_WW-33 @TEST_<pending>` (+ `@BR11` per BR table) |
| AC4 Vehicle in an active trip can't be relocated | UC8; ADR 0003; spec FR-009 | `Scenario: Relocation of a vehicle in an active trip is refused` / `Scenario: Completion is refused when the vehicle started a trip meanwhile` | WW-48 (scenario 5) | "AT-US13-AC4 — Active-trip vehicle cannot be relocated" | `@REQ_WW-33 @TEST_<pending>` |
| AC5 Completing twice doesn't move twice | spec FR-010 | `Scenario: Repeating a completion returns the completed relocation and moves nothing` | WW-48 (scenario 6) | "AT-US13-AC5 — Idempotent completion (sequential and concurrent)" | `@REQ_WW-33 @TEST_<pending>` |

## Where the umbrella Test conflicts with the story's scope

- Scenario 1 says "vehicles" (plural); Jira AC1 is one vehicle per ticket (I3).
- Scenario 2 ("their task list includes it") tests WW-34's technician list; here only the assignment is tested (I6).
- Scenario 3 checks "allocation … ownership is unchanged"; AC2 is about location (`currentHub`), and allocation never changes in an intra-organization relocation (I5).
- Scenario 5 mentions a "safety blocker" not in Jira; depends on Q5.
- Coverage refinement "distinguish intra-organization and cross-organization": cross-organization is out of scope (ADR 0017, I4).
- WW-119 (WW-105's umbrella) scenario 8 also covers "a completed relocation changes its current hub atomically"; it should reference WW-33's Test rather than duplicate it.
