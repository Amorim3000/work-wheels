> Status: independent test design, 2026-12-11. Not executed, not approved. Nothing here changes the requirements.

# WW-33 — Independent test design

Designed by an independent agent in the QA role, before any implementation, from the requirements only. Expected counts are computed from the fixture (North 10 of 10, South 7 of 8, East 0 of 4), never from code.

| File | What |
| --- | --- |
| [WW-33-relocate-vehicles.feature](WW-33-relocate-vehicles.feature) | 35 Cucumber scenarios (outlines counted once) for AC1–AC5 and the decided rules |
| [concurrency-and-isolation.md](concurrency-and-isolation.md) | 14 concurrency cases, 12 tenant-isolation cases, technique and invariants |
| [../traceability.md](../traceability.md) | AC → scenarios → proposed Xray Test table (section "Test design 2026-12-11") |

The feature stays under `specs/` as a design; it moves to `app/backend/src/test/resources/features/maintenance/` at implementation, with real `@TEST_` keys and `@wip` on what is not implemented yet.

## Derivation sources

- `spec.md` (clarifications Q1–Q13, US1–US4, edge cases, FR-001…FR-019, SC-001…SC-005), `contracts/relocation-api.md`, `contracts/fleet-relocation-port.md`, `data-model.md`, `test-strategy.md`.
- Register `review-decisions-i4.md`: XD-01, XD-03, XD-13, XD-14, XD-16, XD-17 (maintenance advisory lock → ticket → vehicle → hub), story items Q2/Q4/Q5, and the answers of 2026-12-09/10 (mandatory `ASSIGNED → IN_PROGRESS → RESOLVED`, hook inside `withVehicleLock`, full destination rolls back with no history row, SLA defaults).
- `product-baseline.md` BR11, BR17, BR23; ADR 0003 (booking and relocation lock the same vehicle row), ADR 0011, ADR 0013.
- Step wording aligned (read only) with the WW-116/WW-34/WW-35 features on `origin/WW-35-update-and-resolve-maintenance-tickets`; e.g. another technician's ticket is `404 TICKET_NOT_FOUND` and a resolve without start is `409 TICKET_TRANSITION_INVALID` there.

## Scenario counts per criterion

| AC | Scenarios | `@pending_po` | Other markers |
| --- | ---: | ---: | --- |
| AC1 create and assign (incl. validation, authorization, reads) | 12 | 0 | — |
| AC2 location before and during the move | 7 | 3 (XD-13 start, Q2 bookings, XD-13/Q2 candidates) | 1 shared with AC5 (repeat start) |
| AC3 atomic completion with capacity | 10 | 1 (XD-13/Q4 location during refusal) | 2 `@concurrency`, 1 `@open_question` (Q11) |
| AC4 active trip | 3 | 1 (Q5 other states) | — |
| AC5 twice | 4 | 0 | 2 `@concurrency`; 1 shared with AC2 |
| **Total (unique)** | **35** | **5** | |

All scenarios need WW-105 and WW-116/WW-35; 30 need nothing else, 5 also need WW-30, WW-87, WW-88, WW-23 or WW-91.

## How pending PO items are written

XD-13 (AC2/AC3 rewording) and Q2, Q4, Q5 have separate `@pending_po` scenarios. Their executable steps follow Jira as written (the vehicle stays at the origin until completion; only `IN_USE` is refused); the proposal is in `# PROPOSAL:` comments. The regular AC3 scenario for a full destination asserts only what holds under both readings: `409 HUB_FULL`, ticket still `IN_PROGRESS`, history unchanged ("OPENED, ASSIGNED, IN_PROGRESS"), South still 8 of 8, and the retry succeeds. The rollback with no history row is the developer contract agreed in PR #106, not a pending PO item.

## Genuine open questions

1. Q11 (open, non-blocking): a vehicle retired while in transit. The design follows the reviewer proposal (placed at the destination, stays RETIRED) under `@open_question`.
2. What counts as a booking that "has not ended" for `VEHICLE_HAS_BOOKINGS` (released no-show, booking ending exactly at the start instant)? Waiting for the WW-30 contract.
3. Which endpoint exposes hub occupancy for the "hub X holds n of m" steps (WW-105)?
4. Which code does the generic `POST /api/v1/tickets` return for kind `RELOCATION`? The contract says only "refuses".

## Findings (untestable, ambiguous or contradictory)

| # | Kind | Where | Finding | Effect on the tests |
| --- | --- | --- | --- | --- |
| F-01 | Contradiction (known, XD-13) | `spec.md:19`, `spec.md:36-43`, `spec.md:119-120` | Jira AC2/AC3 ("stays at its origin until completed") vs D-05 / Q1=B (no current hub while in transit). Until the PO decides, the official text is Jira | Location assertions split into regular (true under both) and `@pending_po` |
| F-02 | Ambiguity | `contracts/relocation-api.md:18-29`, `spec.md:101-103` | No precedence between refusals. An unallocated vehicle is both "hub not of the vehicle's organization" and `ORIGIN_MISMATCH`; an `IN_USE` vehicle away from the origin is both `VEHICLE_IN_TRIP` and `ORIGIN_MISMATCH` | Scenarios use single-fault inputs, except the unallocated row that follows the edge-case text; T6 accepts either code |
| F-03 | Ambiguity | `spec.md:24`, `contracts/relocation-api.md:21` | "Identical request" is "same vehicle and route"; a repeat with another priority or description is not covered (returns the existing ticket unchanged?) | Q6 scenario repeats with the same priority |
| F-04 | Dependency / product impact | `spec.md:121`, `test-strategy.md:26` | Any confirmed booking that has not ended blocks the start, including one 30 days ahead, so a vehicle with a far-future booking can never be relocated unless the booking is cancelled. The exact "ended" rule is deferred to WW-30 | Boundary kept in the `@pending_po` comment; worth showing the PO with Q2 |
| F-05 | Untestable through the API | `spec.md:125` (FR-012) | `VEHICLE_IN_TRIP` at completion is "defensive; cannot happen if FR-009 holds": only reachable by writing `IN_USE` through a fixture | Unit / fixture-level only; no Cucumber scenario |
| F-06 | Cross-story dependency | `spec.md:105`; WW-91 `spec.md:85`, `spec.md:169` | Protection against deallocating a vehicle in transit relies on WW-91 Q16 counting *relocation* tickets as "unresolved maintenance tickets", which WW-91 does not state; Q16 is itself pending | K11 asserts the invariant; flagged in both READMEs |
| F-07 | Pending-scope note | register "Story-level items" vs `spec.md:22` | The register words Q4 as "a refused completion leaves it at no hub until retried". The spec's Q4 also covers "ticket stays IN_PROGRESS"; that part is the PR #106 developer contract and the PO-decided mandatory workflow, so it is tested as a regular scenario | Recorded so the PO answer on Q4 is not read as also deciding the rollback |
| F-08 | Isolation gap by design | `spec.md:129`; WW-24 spec note on `TenantContextFilter` | Technicians have cross-organization scope, so RLS does not isolate them; only the WW-35 "assigned technician" rule does | T4 is the only guard for technicians; keep it as a regression test |
| F-09 | Contract dependency | `contracts/fleet-relocation-port.md:36` | If the PO rejects XD-13, `relocating_to_hub_id` and the placement guard become unnecessary, and K8/K13 change meaning | Cases marked "proposal" in the concurrency file |
| F-10 | Unspecified code | `contracts/relocation-api.md:16` | Generic ticket endpoint refuses kind `RELOCATION` without a stated status/code | No scenario until WW-116 states it |
| F-11 | Read path missing | `spec.md:70` | "Both hub counts are unchanged" needs a read of hub occupancy; owned by WW-105, not named | Steps "hub X holds n of m" assume a WW-105 read |

## What waits for dependencies

| Dependency | What waits |
| --- | --- |
| WW-105 (hubs, `currentHub`, capacity check, `VehicleHubs`) | Every scenario; K3–K6, K13 |
| WW-116 / WW-35 (ticket model, transitions, history, hook in `withVehicleLock`, advisory lock) | Every scenario; K1, K2, K9, K11, K12 |
| WW-30 (bookings, "unfinished booking" query, candidates at the hub) | Q2 scenarios; K8 |
| WW-87 (trip start, `IN_USE`) | Candidate scenario; K6, K7 (emulated by a fixture until then) |
| WW-88 (trip end at a hub) | Completion vs return; K5, K14 |
| WW-23 (rule capacity) | Capacity lowered in transit; K4 |
| WW-91 (retirement, removal confirmation) | Q11 scenario; K10, K11 |
| WW-90 | Exclusion of relocation tickets from repair KPIs: owned by WW-90, not designed here |
