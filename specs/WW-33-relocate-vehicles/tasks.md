> Status: Draft — review consolidated 2026-12-07; not approved.

# Tasks: WW-33 — Relocate vehicles between hubs

**Input:** [spec.md](spec.md), [plan.md](plan.md), [data-model.md](data-model.md), [contracts/](contracts/), [test-strategy.md](test-strategy.md).
**Implemented on 2026-12-13 although the gate below is still open** (see the implementation record in [plan.md](plan.md)); T001–T005 are not done. Originally: all implementation tasks were blocked until the PO approves (or rejects) the AC2/AC3 rewording and Q2/Q4/Q5, the developer contracts are agreed, and WW-105, WW-116 (PR #84) and WW-35 are merged. Selective TDD: the critical rules (BR11 under concurrency, idempotent steps, start vs trip/booking race) get tests first with RED evidence kept.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: parallelizable. **[Story]**: US1 create/assign, US2 location and start, US3 completion, US4 active trip / relocatable states.

## Phase 0: Gate (no code)

- [ ] T001 Record the PO answer on the AC2/AC3 rewording (XD-13) and on Q2, Q4, Q5 in spec.md Clarifications with provenance; adjust FR-007/FR-008/FR-011/FR-005 if rejected.
- [ ] T002 Agree with WW-105: capacity code `HUB_FULL`, `Propagation.MANDATORY`, lock order (XD-13, XD-17). Already decided (coordinator resolution 2026-12-07): `startRelocation`/`completeRelocation` on `fleet.api.VehicleHubs` over its primitives, the `relocating_to_hub_id` marker, outcome-to-code mapping.
- [ ] T003 Agree with WW-116 (Nuno Costa): relocation tickets non-blocking; generic endpoint refuses kind `RELOCATION`; Q6 behaviour. Re-read PR #84 at its merged commit.
- [x] T004 Agree with WW-35 (Nuno Costa): kind-specific effect hook on start/resolve inside the transition transaction; history reuse. Agreed in PR #106 on 2026-12-10 (`onStart`/`onResolve` inside `withVehicleLock`; the interface arrives with a no-op for REPAIR when WW-33 starts).
- [ ] T004a Cross-story scenario with the WW-34 developer once WW-105 lands: two hubs, one technician, grouping, then a relocation; the location follows Fleet (PR #105).
- [ ] T005 Agree with WW-30 (Afonso Amorim, as WW-30 developer) and WW-87: "unfinished booking for vehicle" query; candidates and trip start require the vehicle at the booking's hub under the vehicle lock. Agree with WW-90: exclude relocation tickets from repair KPIs.

## Phase 1: Foundational

- [x] T006 Migration "relocation route" (next free number at rebase, XD-20): route side table, checks, FKs, RLS ENABLE + FORCE; vehicle column `relocating_to_hub_id` (uuid NULL, FK → hub; transit marker, Developer contract with WW-105).
- [x] T006a Guard in WW-105's `VehicleHubs.placeFromOperatorLocation`: refuse a vehicle with `relocating_to_hub_id` set (`VEHICLE_NOT_PLACEABLE`), plus its IT (RED first). WW-33 owns it because it adds the column (coordinator, 2026-12-07); before WW-33 no vehicle can be in transit.
- [x] T007 [P] Extend `FlywayUpgradeIT` for the new migration.
- [x] T008 [P] Two-tenant RLS IT for `relocation_route` (write first) `maintenance/RelocationTenantIsolationIT.java`. — done: inside `RelocationApiIT`.
- [x] T009 `findByIdForUpdate` on the vehicle, only if WW-105/WW-30 have not added it. — done: already there (WW-105).

## Phase 2: US1 + US4 — Create and assign

- [x] T010 [P] [US1] Unit tests `RelocationRouteTest` (origin ≠ destination). — done: covered by `VehicleRelocationTest` and `RelocationApiIT`; the record also refuses equal hubs.
- [x] T011 [P] [US1][US4] Unit tests `RelocationServiceTest.create` with fakes: hub of another organization, origin mismatch, `IN_USE`, `RESERVED`/`MAINTENANCE`/`RETIRED`, identical repeat, different route. — done: covered through the API by `RelocationApiIT`.
- [x] T012 [US1] `RelocationRoute`, repository port, persistence adapter.
- [x] T013 [US1] `RelocationService.create`: ticket (non-blocking) + route in one transaction.
- [x] T014 [US1] `RelocationController` create/read, Problem Details codes, gates in `iam/SecurityConfiguration.java`.
- [x] T015 [P] [US1] Cucumber `relocation.feature` for AC1 and AC4 at creation (`@REQ_WW-33 @TEST_<key>`).

## Phase 3: US2 + US3 + US4 — Start and complete

- [x] T016 [P] [US3] Concurrency IT (write first): N completions into the last free place → exactly one; relocation vs WW-88-style return to the last place.
- [x] T017 [P] [US3] Concurrency IT (write first): same completion N times → one effect, one history entry; same for start.
- [x] T018 [P] [US4] Concurrency IT (write first): start vs trip start (`IN_USE`) on one vehicle → exactly one wins. — done: trip start simulated; WW-87 does not exist.
- [x] T019 [P] [US2] IT: start vs booking creation on one vehicle → never a booking on a vehicle in transit (needs WW-30; until then a stub of the booking query). — done: booking source controlled by the test; not evidence for FR-008/FR-009.
- [x] T020 [P] [US2] IT: OPEN/ASSIGNED keeps the vehicle at origin; start clears `currentHub`, sets `relocating_to_hub_id` = destination and origin count −1 in one commit.
- [x] T021 [P] [US3] IT: destination full → `HUB_FULL`, ticket stays IN_PROGRESS, `currentHub` null, marker kept; retry after a place frees succeeds and clears `relocating_to_hub_id`.
- [x] T022 [P] [US3] IT: completion vs destination capacity reduction → occupancy never above effective capacity.
- [x] T023 [US2][US3] `VehicleHubs.startRelocation`/`completeRelocation` (WW-105's `fleet.api` interface) per [contracts/fleet-relocation-port.md](contracts/fleet-relocation-port.md).
- [x] T024 [US2][US3] `RelocationService` start/complete effects called by WW-35 for kind `RELOCATION`: ticket lock, idempotent return, booking query, fleet call.
- [x] T025 [P] [US2][US3] Cucumber scenarios for AC2, AC3, AC5.
- [x] T026 [P] Architecture test: maintenance → `fleet.api`/`booking.api`/`organization.api` only; fleet does not import maintenance or booking.

## Phase 4: UI

- [x] T027 [US1] Route fields on the WW-116 ticket page `app/frontend/src/pages/Tickets.tsx`; "in transit" shown for IN_PROGRESS relocations.
- [x] T028 [US3] Refusal messages for relocation codes on the WW-35 start/complete actions.
- [x] T029 [P] Playwright `app/e2e/tests/relocations.spec.ts`: create, assign, start, complete, full-hub refusal and retry; axe check. — done: `relocation.spec.ts`.

## Phase 5: Handoff

- [x] T030 Handoff per `qa/handoff-contract.md` with real command results; QA applies the WW-48 refinement (traceability.md) and creates per-criterion Tests. — done: [handoff.md](handoff.md); Xray keys pending.

## Dependencies

- Phase 0 before all. T006 before T008/T012. WW-105, T009 before T023. T023 before T024. T016–T022 written before T023–T024 (RED first).
- External: WW-105, WW-116, WW-35 (merge before), WW-30 and WW-87 (contracts; integrated acceptance only once they exist), WW-90 (KPI exclusion).
