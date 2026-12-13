> Status: Draft — review consolidated 2026-12-07; not approved.

# Traceability: WW-33 — Relocate vehicles between hubs

**The design below was written before implementation; the implemented tests are listed at the end.** No Xray Test Execution exists for WW-33. Umbrella Test [WW-48](https://work-wheels-tqs.atlassian.net/browse/WW-48) "AT-US13 — Relocation authorization and atomic completion" (To Do, not executed, not split). Per-criterion Test keys are pending QA.

| Jira AC | Requirements | Proposed Gherkin scenarios | Umbrella | Proposed per-criterion Test | Tags |
| --- | --- | --- | --- | --- | --- |
| AC1 created and assigned | FR-O8; UC8; §3.3.3; FR-001–005, FR-014, FR-016 | `A fleet manager opens a relocation between two hubs of one organization and assigns it` / `Repeating an identical request returns the existing relocation` | WW-48 sc. 1, 2 | AT-US13-AC1 | `@REQ_WW-33 @TEST_<pending>` |
| AC2 at origin (proposed: until start) | D-05; XD-13; FR-006–009 | `Before the start the vehicle is at its origin` / `Starting puts the vehicle in transit and frees its origin place` / `A vehicle with an unfinished booking cannot start a relocation` | WW-48 sc. 3 | AT-US13-AC2 | `@REQ_WW-33 @TEST_<pending>` |
| AC3 atomic, capacity | BR11; ADR 0011; XD-01, XD-03; FR-010, FR-011 | `Completing places the vehicle at the destination` / `Completion into a full hub is refused and can be retried` / `Concurrent completions into the last free place, exactly one succeeds` | WW-48 sc. 4 | AT-US13-AC3a/b/c | `@REQ_WW-33 @TEST_<pending> @BR11` |
| AC4 active trip | UC8; ADR 0003; FR-005, FR-012 | `Relocation of a vehicle in an active trip is refused` / `Start is refused when the vehicle started a trip meanwhile` / `Reserved, in-maintenance or retired vehicles cannot be relocated` | WW-48 sc. 5 | AT-US13-AC4 | `@REQ_WW-33 @TEST_<pending>` |
| AC5 twice | FR-013 | `Repeating a completion returns the resolved relocation and moves nothing` | WW-48 sc. 6 | AT-US13-AC5 | `@REQ_WW-33 @TEST_<pending>` |

## Proposed WW-48 refinement (text only; QA applies it in Xray, keeping all historical Test Runs)

Text to propose for the WW-48 description, replacing the scenario list (the old list stays in the Xray history):

> Xray acceptance scenarios for WW-33 (intra-organization only; one vehicle per ticket; cross-organization relocation is out of scope per ADR 0017). Split into one Test per criterion.
>
> 1. AC1 — Given a fleet manager, an available vehicle at hub A and hub B of the same organization, when she creates a relocation A→B and assigns it to a technician, then a relocation ticket with that route is stored and assigned to the technician. (Technician task list: WW-34, not here.)
> 2. AC2 — Given an open or assigned relocation A→B, when the vehicle's location is read, then its current hub is A. Given the technician starts it, then the vehicle is in transit (no current hub) and A counts one fewer. *(Start step depends on the PO-approved AC2 rewording.)*
> 3. AC3 — Given a started relocation to B with a free place, when completed, then the vehicle is at B and B counts one more, in one step. Given B full, then completion is refused with HUB_FULL and the relocation stays in progress until retried. Given two completions for B's last place, then exactly one succeeds (concurrency test, real PostgreSQL).
> 4. AC4 — Given a vehicle in an active trip, or reserved, in maintenance or retired, when relocation is requested or started, then it is refused and nothing changes.
> 5. AC5 — Given a completed relocation, when completion is repeated, then the vehicle is not moved again and no duplicate history entry is created.
>
> Unexecuted test specification; no run evidence exists.

Changes against the current WW-48 text and why:

- Sc. 1 "vehicles" → one vehicle (Jira AC1; I3).
- Sc. 2 "their task list includes it" → assignment only; task list is WW-34 (I6).
- Sc. 3 "allocation … ownership unchanged" → location (`currentHub`); allocation never changes intra-organization (I5).
- Sc. 5 "safety blocker" → `MAINTENANCE` refusal (Q5).
- "Distinguish intra- and cross-organization" → intra only (ADR 0017; I4, I11).
- WW-119 (WW-105 umbrella) sc. 8 "a completed relocation changes its current hub atomically" should move to or reference WW-48 (C14; QA decides).

## Test design 2026-12-11 (independent agent)

Independent test design written from the requirements before any implementation, by an agent in the QA role. Not executed; Test keys pending (`@TEST_pending`). Files: [test-design/WW-33-relocate-vehicles.feature](test-design/WW-33-relocate-vehicles.feature), [test-design/concurrency-and-isolation.md](test-design/concurrency-and-isolation.md), findings in [test-design/README.md](test-design/README.md). The table above is kept. One Xray Test per criterion; the earlier proposal "AT-US13-AC3a/b/c" is folded into one AC3 Test with several scenarios, as the PR #104 convention allows.

| AC id | Scenarios in the feature (titles abbreviated) | Concurrency / isolation cases | Proposed Xray Test (QA to create) | Tags |
| --- | --- | --- | --- | --- |
| AC1 | Relocation stored and assigned (North 10/10, South 7/8 unchanged); priority SLA 4/24/72 h, never blocking (outline ×3); client cannot make it blocking; inactive Available vehicle allowed; identical request 200 / other route `RELOCATION_ALREADY_OPEN` (Q6); validation 422 (outline ×3); hub of another organization 409; `ORIGIN_MISMATCH` (outline ×3); unknown ids 404 (outline ×2); only fleet manager creates (outline ×4); technician reads only own, also resolved; client roles cannot read (outline ×3) | K12; T1–T3, T5–T10, T12 | AT-US13-AC1 Relocation created and assigned (incl. authorization) | `@REQ_WW-33 @TEST_pending @AC1` |
| AC2 | At origin while Open/Assigned; start (`@pending_po` XD-13: North 10/10 official, 9/10 proposed); unfinished booking (`@pending_po` Q2); vehicle in transit not used (`@pending_po` XD-13/Q2); repeat start (also AC5); only the assigned technician starts (404 / 403); start refused `ORIGIN_MISMATCH` | K2, K7, K8, K13; T4, T11 | AT-US13-AC2 Vehicle stays at its origin until the move starts (proposed) / completes (Jira) | `@AC2` |
| AC3 | Completion: South 7/8 → 8/8, North 9/10, RESOLVED; full destination 409 `HUB_FULL`, ticket IN_PROGRESS, no history row, retry succeeds; location during refusal (`@pending_po` XD-13/Q4); effective capacity boundaries (outline ×4: 7/8 ok, 8/8 refused, rule 6: 5 ok, 6 refused); capacity lowered in transit; blocking fault kept; resolve without start refused; two completions into the last place; completion vs return; retired in transit (`@open_question` Q11) | K3–K6, K9–K11, K14 | AT-US13-AC3 Atomic completion respecting destination capacity | `@AC3 @BR11` |
| AC4 | Creation refused `VEHICLE_IN_TRIP`; start refused after a trip started; Reserved / Maintenance / Retired (`@pending_po` Q5, outline ×3) | K7, K9 | AT-US13-AC4 Vehicle in an active trip cannot be relocated | `@AC4` |
| AC5 | Repeat completion moves nothing; 5 concurrent completions → one effect, one RESOLVED row; 5 concurrent starts → one IN_PROGRESS row; repeat start (shared with AC2) | K1, K2 | AT-US13-AC5 Completing twice has no further effect | `@AC5` |

## Implemented tests (2026-12-13)

Run locally by the implementing agent; no Xray Test Execution exists and no result here is a Xray result. The table
above is the design. AC2 and AC3 are tested as the **proposed** rewording (XD-13), not as written in Jira.

| AC | Cucumber (`relocation.feature`) | Integration tests | Not covered |
| --- | --- | --- | --- |
| AC1 | creates and assigns | `RelocationApiIT` (creation, refusals, authorization, isolation, old route-less tickets) | client-sent `blocking`; P1/P3 SLA for relocations |
| AC2 | start frees the origin | `RelocationApiIT`, `RelocationConcurrencyIT` (start vs trip, fault, repeats), `RelocationBookingIT` | real bookings and trips (WW-30, WW-87); start-first against a trip |
| AC3 | arrival; full destination and retry | `RelocationApiIT`, `RelocationConcurrencyIT` (last place, capacity reduction, placement, retirement, removal) | free-race repetitions; five simultaneous arrivals; return of a real trip |
| AC4 | unavailable vehicle outline | `RelocationApiIT`, `RelocationConcurrencyIT` (trip first) | a real trip |
| AC5 | completing twice | `RelocationConcurrencyIT` (repeated starts and arrivals) | — |

Browser journey (AC1–AC3 with accessibility and a narrow screen): `app/e2e/tests/relocation.spec.ts`.

