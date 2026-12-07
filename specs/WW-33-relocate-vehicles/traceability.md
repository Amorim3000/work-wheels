> Status: Draft — review consolidated 2026-12-07; not approved.

# Traceability: WW-33 — Relocate vehicles between hubs

**Test designs only, not executed.** No Xray Test Execution exists for WW-33. Umbrella Test [WW-48](https://work-wheels-tqs.atlassian.net/browse/WW-48) "AT-US13 — Relocation authorization and atomic completion" (To Do, not executed, not split). Per-criterion Test keys are pending QA.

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
