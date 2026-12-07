> Status: Draft for review, not approved. Prepared 2026-12-07.

# Tasks: WW-13 — Create client organizations and allocate vehicles

**Input:** spec.md, plan.md, contracts/, test-strategy.md. **Prerequisites:** RQ-1, RQ-2, RQ-4 answered; WW-105 BR23 check and F12 published.
**Implementation tasks are blocked until the spec is approved.** Tests come before code for the critical rules (all-or-nothing, no double allocation, BR23 on allocation), with RED and GREEN evidence kept (QA Manual, selective TDD).

Format: `[ID] [P?] [Story] Description` — `[P]` = can run in parallel (different files, no dependency).

## Phase 0: Decisions (not code)

- [ ] T001 [US1] PO answers RQ-1 (order with hubs) and RQ-2 ("Q10", count bounds); update spec.md ACs and remove the markers.
- [ ] T002 [US2] PO/QA answer RQ-4 (administrator role and timing) and RQ-5; QA adjusts WW-15/WW-36 wording or confirms.
- [ ] T003 [US1] PO answers RQ-3 (eligibility).
- [ ] T004 Add the missing Jira link WW-105 blocks WW-13 and resolve the comment/description conflict (Jira owner).
- [ ] T005 QA splits WW-36 per criterion (proposed titles in traceability.md) and creates the TEST keys.

## Phase 1: Setup — blocked until spec approved

- [ ] T010 Confirm WW-105's published check and lock (F12) and PR #84's `FleetApi` changes are on main; rebase.

## Phase 2: Foundational (fleet port) — blocked until spec approved

- [ ] T020 [P] [US1] Unit tests for the eligibility predicate (RQ-3 cases incl. RETIRED/MAINTENANCE) in `fleet/domain` — RED first.
- [ ] T021 [US1] Integration test `FleetAllocationIT` (Testcontainers): k ≤ available allocates exactly k previously NULL vehicles; k = available + 1 returns `Shortage(available)` and changes nothing; state/active/current hub unchanged; version incremented — RED first.
- [ ] T022 [US3] Integration test: concurrent allocations (N threads, demand > supply, repeated) never share a vehicle, total ≤ supply, each all-or-nothing — RED first.
- [ ] T023 [US3] Integration test: a vehicle edit (WW-25 path) with a version read before allocation fails with 409 and does not reset `organization_id` (risk R2).
- [ ] T024 [US1] Implement `FleetApi.allocateUnallocated` / `countAllocated` per contracts/fleet-allocation-port.md (GREEN for T020–T023).

## Phase 3: User Story 1 — create and allocate (P1) — blocked until spec approved

- [ ] T030 [US1] Cucumber feature `features/organization/organization-allocation.feature` (`@REQ_WW-13`): AC1, AC2 scenarios with boundary data (2 available / 2 and 3 requested).
- [ ] T031 [US1] Integration test: allocation that breaks BR23 is refused and rolls back (uses WW-105's check, two hubs fixture); margin warning returned when below 25 % — RED first.
- [ ] T032 [US1] Implement the organization orchestrator (lock per F12 → allocate → BR23 check) and the REST variant chosen in RQ-1; Problem codes per contract.
- [ ] T033 [US1] Frontend: `CreateOrg` (or allocation form) with count field, shortage message showing the available number, BR23 refusal and warning; field errors.

## Phase 4: User Story 2 — first client administrator (P2) — blocked until spec approved

- [ ] T040 [US2] Cucumber/IT: after creation, `FLEET_MANAGER` invites a `CLIENT_MANAGER` into the new organization; target department is the new default department (existing `InvitationService`, no new endpoint under RQ-4 A).
- [ ] T041 [US2] Frontend: after success, offer the invite form preset with the new organization.

## Phase 5: User Story 3 — invalid input and access (P1) — blocked until spec approved

- [ ] T050 [P] [US3] Controller/IT tests: blank name, name > 120, duplicate name, count below bound / not a number → 400/409, nothing saved (counts before/after).
- [ ] T051 [P] [US3] Security tests: CLIENT_MANAGER, EMPLOYEE, TECHNICIAN, ADMIN → 403 on creation/allocation; client A cannot see B's organization or vehicles (two tenants).
- [ ] T052 [US3] Route gate for any new endpoint in SecurityConfiguration (`FLEET_MANAGER`).

## Phase 6: Polish

- [ ] T060 [P] Playwright spec `organizations.spec.ts` with axe (WCAG 2.2 AA): happy path and shortage message.
- [ ] T061 Update the OpenAPI description and the handoff (qa/handoff-contract.md) with real command results.

## Dependencies

Phase 0 → everything. T010 needs WW-105 merged. T020–T023 before T024. T024 before Phase 3. US2 needs only organization creation (already on main) and can proceed in parallel with US1 once RQ-4 is answered.
