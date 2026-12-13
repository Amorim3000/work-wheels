> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-06, XD-07, XD-04 (PO); XD-01/XD-02/XD-17 (WW-105 developer contract); WW-15/WW-36 (QA).

# Tasks: WW-13 — Create client organizations and allocate vehicles

**Input:** spec.md, plan.md, contracts/, test-strategy.md.
**Prerequisites:** PO approves the staged AC wording (XD-06); WW-105 publishes `HubCapacity.admitAllocation` and `HubOccupancy` on main (XD-01, XD-02); developers agree the lock order (XD-17) and the optional double-submit guard.
Implemented on 2026-12-12 although the spec is **not approved** (§2.3 deviation, see handoff.md). Phase 0 stays open: those are decisions of other people. Critical rules are test-first with RED and GREEN evidence (QA Manual, selective TDD).

Format: `[ID] [P?] [Story] Description` — `[P]` = can run in parallel.

## Phase 0: Decisions and sync (not code)

- [ ] T001 PO approves or amends the AC1, AC2, AC3, AC6 rewording (XD-06) and the "Q10" reference fix in Jira.
- [ ] T002 PO decides the General-quota consequence (XD-07: option a or b). If (b), agree a developer contract with WW-23.
- [ ] T003 QA applies or amends the WW-15 / WW-36 corrections in traceability.md, keeping history; creates per-criterion Test keys; decides the WW-119 scenario 4/8 move.
- [ ] T004 Jira owner adds "WW-105 blocks WW-13".
- [ ] T005 Developer agreement with WW-105 on the properties listed in contracts/fleet-allocation-port.md, and with WW-105/WW-23 on the lock order; agreement on the `expectedAllocatedCount` guard.

## Phase 1: Setup

- [ ] T010 Not on main yet: the branch is stacked on WW-91 (#114), which carries WW-105, WW-23 and the integration base. Rebase when they merge. No migration expected; if one appears, take the next free number at rebase time.

## Phase 2: Foundational (fleet)

- [x] T020 [P] [US1] Unit tests for the eligibility predicate (AVAILABLE with/without `active`; MAINTENANCE, RESERVED, IN_USE, RETIRED not eligible; allocated not eligible) — RED first.
- [x] T021 [US1] IT `VehicleAllocationIT`: exact k allocated; state/`active`/`current_hub_id` unchanged; version +1; shortage → `available`, zero rows changed — RED first.
- [x] T022 [US1] IT: BR23 path with WW-105's real check (C = 80, F = 50: +10 silent, +11 warning, +31 refused; new organization C = 0 refused; BR23 wins over shortage) — RED first.
- [x] T023 [US3] IT concurrency tests 1–5 of test-strategy.md — RED first.
- [x] T024 [US3] IT: stale vehicle edit vs allocation (risk R2) — RED first.
- [x] T024a [US1] Unit and IT for FR-014: a vehicle with an unresolved ticket (blocking or not) is skipped and not counted in `available`; concurrency test 7 of test-strategy.md — RED first. Needs the `VehicleTicketGuard` port agreed with the WW-116 developer (plan.md, "Unresolved tickets").
- [x] T025 [US1] Implement `VehicleAllocationService` per plan.md "Transaction steps" (GREEN for T020–T024a).

## Phase 3: User Story 1 — allocate (P1)

- [x] T030 [US1] Endpoint `POST /api/v1/organizations/{id}/vehicle-allocations` in fleet's web adapter; Problem codes per contract; route gate `FLEET_MANAGER`.
- [x] T031 [US1] Cucumber `features/organization/organization-allocation.feature` (`@REQ_WW-13`): AC1, margin, BR23, AC2 (WW-15 data).
- [x] T032 [US1] Frontend allocation form: count, current F, shortage message with available number, BR23 refusal, `HUB_MARGIN_LOW` warning, links to hub registration (WW-105).

## Phase 4: User Story 2 — first `CLIENT_MANAGER` (P2)

- [x] T040 [US2] IT/Cucumber: after creation, `FLEET_MANAGER` invites a `CLIENT_MANAGER`; target is the new "General" department; provider down → 502, organization and allocation unchanged. No new endpoint.
- [x] T041 [US2] Frontend: after creation, offer the invite form preset with the new organization.

## Phase 5: User Story 3 — invalid input and access (P1)

- [x] T050 [P] [US3] Validation tests: count missing/0/negative/non-integer/above 10 000 → 422, nothing changed; organization creation keeps its current tests.
- [x] T051 [P] [US3] Security tests: CLIENT_MANAGER, EMPLOYEE, TECHNICIAN, ADMIN → 403 on create/allocate; two-tenant visibility via RLS; ADMIN organization list has no allocation data.
- [x] T052 [US3] ArchUnit: no `organization` class imports `fleet` (allocation stays in fleet).

## Phase 6: Polish

- [x] T060 [P] Playwright `allocation.spec.ts` with axe (WCAG 2.2 AA): create → (hubs fixture) → allocate → warning/shortage messages → invite.
- [ ] T061 (OpenAPI and handoff done; the Xray import runs in CI and has no Test keys) OpenAPI description; handoff (qa/handoff-contract.md) with real command results; Cucumber JSON imported to Xray by CI.

## Dependencies

Phase 0 → everything. T010 needs WW-105 on main. T020–T024 before T025; T025 before Phase 3. US2 needs only existing creation and invitations; it can proceed once AC3 wording is agreed.
