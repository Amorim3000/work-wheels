> Status: Draft — review consolidated 2026-12-07, team answers incorporated 2026-12-11; not approved. Pending: human approval of this spec and its plan (QA Manual §2.3), XD-11 (P3/A no-equivalent policy, also on retirement), XD-09 (P4/A preserved type eligibility, BR4 clarification), Q16 (removal refused while tickets are unresolved, for PO confirmation), C4 developer contract with the WW-30 owner, Jira WW-91 sync of D-12/D-17 status.

# Feature Specification: WW-91 — Activate, deactivate and retire vehicles

**Feature branch:** `WW-91-vehicle-activation`
**Created:** 2026-12-07 | **Status:** Draft — review consolidated 2026-12-07; not approved
**Input:** Jira [WW-91](https://work-wheels-tqs.atlassian.net/browse/WW-91) (read 2026-12-07, last updated 2026-11-29), US22, gap N8, FR-O3, BR4, BR6, BR18, BR20, BR21, UC8, Product Specification §3.3.1 and Figure 3.3, [ADR 0013](../../doc/content/architecture/decisions/0013-vehicle-availability-faults-and-maintenance.md), [ADR 0010](../../doc/content/architecture/decisions/0010-booking-request-and-vehicle-assignment.md), [ADR 0003](../../doc/content/architecture/decisions/0003-booking-consistency.md). Umbrella Xray Test [WW-98](https://work-wheels-tqs.atlassian.net/browse/WW-98). Review report of 2026-12-07 and the cross-cutting decision register (XD-nn).

## How to read this spec

New vehicles are registered inactive (already true in the code). Operators need three actions: **activate**, **deactivate** and **retire**. Deactivating or retiring a vehicle must not strand the people who booked it: their bookings that have not started move to an equivalent vehicle. Every change of state or of the active flag is recorded so the business KPIs (WW-90) can be computed over active time.

WW-91 owns the behaviour of the whole story, including the reassignment. The reassignment itself runs inside the booking module, which belongs to WW-30 (Afonso Amorim as developer). Its interface is a **developer contract with the WW-30 owner** that is not agreed yet ([C4](contracts/booking-api-reassignment.PROPOSED.md)). No WW-30 branch exists on `origin` today (checked 2026-12-07), so C4 has **not been validated against booking code**.

### Provenance labels

Every decision below carries exactly one label:

- **Official requirement**: Product Specification, accepted ADRs, Jira AC.
- **PO decision**: recorded in WW-107 (PR #80 not merged yet). D-12, D-15 and D-17 were confirmed by the PO's WW-107 comment of 2026-12-01.
- **Reviewer decision**: taken by the story author during the 2026-12-07 review (P1–P5 and others). Not PO-approved.
- **Engineering recommendation**: technical choice; needs developer agreement only.
- **Pending PO approval**: changes or adds product behaviour; not an approved requirement.
- **Developer contract with <story/owner>**: needs agreement with another story's owner.

Cross-cutting items reference the register IDs XD-02, XD-09, XD-10, XD-11, XD-12, XD-13, XD-14, XD-15, XD-16, XD-17 and XD-20.

### Figure 3.3

Figure 3.3 is an image. Two text versions exist:
- **On main:** `doc/content/requirements/diagrams/vehicle-lifecycle.mmd`.
- **Working version, PR #80:** `doc/content/requirements/diagrams/i4/vehicle-lifecycle.mmd` (PO decisions D-04, D-05, D-16). This spec uses it (see [research.md](research.md#r1-figure-33-two-versions)).

## User scenarios and testing

### User story 1 — Activate a vehicle (P1)

Inês (operator) activates a registered vehicle so it can be offered for booking. Activation is a flag, not a state change. It never overrides a blocking condition.

**Why this priority:** a new vehicle is inactive until activated (ADR 0013), so no vehicle reaches users without this action. Demo data is the exception: the WW-105 seed creates active vehicles.

**Independent test:** register a vehicle, activate it, then read it back. The active flag is now true, the state is unchanged and one history entry exists besides the REGISTER entry.

**Acceptance scenarios:**
1. *(Jira AC1, Official requirement)* **Given** a newly registered vehicle (state Available, inactive), **When** an operator activates it, **Then** the vehicle becomes active **and** its operational state is still Available. **And Given** any inactive vehicle, **When** users search or book, **Then** that vehicle is never offered.
2. *(Jira AC2, Official requirement)* **Given** a vehicle in Maintenance (an unresolved blocking condition), **When** an operator activates it, **Then** it becomes active **and** stays in Maintenance, unavailable and not offered.
3. *(Reviewer decision, Q10)* **Given** an active vehicle, **When** an operator activates it again with the current version, **Then** the request succeeds with the current vehicle, **and** no history entry and no signal are produced.

---

### User story 2 — Deactivate a vehicle without stranding bookings (P1)

Inês deactivates a vehicle for planned downtime. Bookings that have not started move to an equivalent vehicle. A user whose booking cannot be moved sees a warning in the app.

**Why this priority:** this is the core of N8, and ADR 0013 rejects "flagging instead of reassigning".

**Independent test:**
- *Fleet side (testable without booking):* deactivate an active vehicle. It becomes inactive, its state is unchanged, one history entry exists and one `VehicleWithdrawn` signal is published after commit.
- *End-to-end:* needs the booking module (WW-30) and the agreed C4.

**Acceptance scenarios:**
1. *(Jira AC3 part 1, Official requirement)* **Given** an active vehicle with bookings not yet started and an equivalent vehicle free for each booking's interval, **When** an operator deactivates it, **Then** each booking is moved to an equivalent vehicle **and** no user is notified.
2. *(Jira AC3 part 2, Official requirement; the outcome for the booking is P3/A, Pending PO approval, XD-11)* **Given** an active vehicle with a booking not yet started and no equivalent vehicle for that booking, **When** an operator deactivates it, **Then** the booking's owner is notified in the app. *Proposed outcome:* the booking stays Confirmed with its id, interval, department and quota usage; a persistent warning is shown with it in My Bookings; a swap is tried again at trip start.
3. *(N8, ADR 0013, Official requirement)* **Given** an active, available vehicle with no bookings, **When** an operator deactivates it, **Then** it is not offered **and** its state stays Available (it does not become Maintenance).
4. *(P2/A, Reviewer decision, listed for PO confirmation (WW-153))* **Given** a Reserved vehicle whose booking window has opened but whose trip has not started, **When** an operator deactivates it, **Then** the deactivation is accepted **and** that booking is reassigned like any other booking not yet started.
5. *(P1/B, Reviewer decision, listed for PO confirmation (WW-153))* **Given** a vehicle In use, **When** an operator deactivates it, **Then** the request is refused with the current state (In use), the vehicle is unchanged and the trip is not interrupted. No deferred deactivation is scheduled.

---

### User story 3 — Retire a vehicle for good (P1)

Inês retires a vehicle that leaves the fleet. Retirement is final.

**Why this priority:** FR-O3 lists Retired. §3.3.1 says it is terminal.

**Independent test:** retire an available vehicle. It is Retired and inactive. Then try activate, deactivate, edit and retire again. Each attempt is refused and the error shows the current state.

**Acceptance scenarios:**
1. *(Jira AC4 part 1, Official requirement)* **Given** a vehicle In use, **When** an operator tries to retire it, **Then** the request is refused, the vehicle is unchanged **and** the error shows the current state (In use).
2. *(Jira AC4 part 2, Official requirement)* **Given** a Retired vehicle, **When** anyone tries any later change (activate, deactivate, retire, edit), **Then** it is refused **and** the error shows the current state (Retired).
3. *(Figure 3.3, Official requirement; Q7)* **Given** a Reserved vehicle, **When** an operator tries to retire it, **Then** the request is refused with the current state (Reserved). The operator can deactivate it instead.
4. *(Q8, Reviewer decision; XD-12)* **Given** an available active vehicle, **When** an operator retires it, **Then** it becomes Retired **and** inactive in one atomic change with one history entry. It stays allocated to its organization and keeps its current hub until its physical removal is confirmed (scenario 6; XD-12, PO decision 2026-12-09).
5. *(Reassignment on retirement: Official requirement, Jira intro "withdrawing a vehicle moves its future bookings"; only the no-candidate outcome is P3/A, Pending PO approval, XD-11)* **Given** a vehicle with bookings not yet started, **When** an operator retires it, **Then** those bookings are reassigned exactly as for deactivation.
6. *(XD-12, PO decision, [PR #107](https://github.com/Amorim3000/work-wheels/pull/107#issuecomment-7556478492), 2026-12-09; operation shape: Reviewer decision)* **Given** a Retired vehicle still allocated to Hospital da Ria and parked at hub North (North holds 10 of 10), **When** an operator confirms that it has physically left the hub, **Then** in one transaction the vehicle is deallocated and has no current hub, North holds 9 of 10, Hospital da Ria's allocated count `F` drops by one, one DEALLOCATED history entry is written, and the vehicle still counts in the global retired total; its trips, bookings, tickets and history are kept.
7. *(Q16, Reviewer decision listed for PO confirmation)* **Given** a Retired vehicle with an unresolved maintenance ticket, **When** an operator confirms its removal, **Then** it is refused with `409 VEHICLE_HAS_UNRESOLVED_TICKETS` and nothing changes, because a vehicle with unresolved tickets must not leave its organization ([PR #84](https://github.com/Amorim3000/work-wheels/pull/84#issuecomment-7556476102)).

---

### User story 4 — Lifecycle history (P1, needed by WW-90)

Every change of operational state or of the active flag is recorded with its time and who made it.

**Why this priority:** WW-90 computes KPIs over active time (ADR 0013). Without the history WW-90 cannot be built.

**Independent test:** perform activate, deactivate and retire, plus one system-driven state change (a blocking fault through the existing `FleetApi.markUnderMaintenance`). Each produces exactly one history entry with the time, the actor, and the before and after values.

**Acceptance scenarios:**
1. *(Jira AC5, Official requirement)* **Given** any vehicle, **When** its state or its active flag changes for any reason, **Then** one entry is recorded with the time of the change and the user (or the system actor) who made it.

---

### User story 5 — Only operators, never across organizations (P1)

**Acceptance scenarios:**
1. *(Jira AC6 part 1, Official requirement; XD-15)* **Given** a user without the `FLEET_MANAGER` role (client manager, employee, technician, admin), **When** they try to activate, deactivate or retire a vehicle, **Then** the request is refused with 403 and nothing changes.
2. *(Jira AC6 part 2, Official requirement; XD-14, XD-16)* **Given** a vehicle of organization B, **When** a user scoped to organization A tries to reach it or its history, **Then** it cannot be reached: lifecycle routes refuse with 403 (role), any organization-scoped read returns 404, and the history returns no B rows under A's scope (RLS). Fleet managers are cross-organization by design.

### Edge cases (all decided unless marked)

- **Repeated actions:** activating an active vehicle or deactivating an inactive one, with a valid version, is idempotent: 200 with the current vehicle, no history entry, no signal, version unchanged. A stale version is still a version conflict. *Reviewer decision (Q10); XD-14.* A retired vehicle is refused even if the flag already matches (deactivate on Retired → 409).
- **Deactivating a Reserved vehicle:** allowed; its open-window booking is reassigned while the trip has not started. *Reviewer decision, listed for PO confirmation (WW-153), P2/A.*
- **Deactivating an In use vehicle:** refused with the current state. *Reviewer decision, listed for PO confirmation (WW-153), P1/B.*
- **Retiring a Reserved vehicle:** refused with the current state (Figure 3.3 has no Reserved → Retired edge). *Official requirement.*
- **Retiring a vehicle with bookings not yet started:** reassigned like deactivation (*Official requirement*, Jira intro "withdrawing"); no candidate → P3/A, *Pending PO approval (XD-11)*.
- **Active flag of a retired vehicle:** false, set atomically with RETIRED. *Reviewer decision (Q8).*
- **System paths on a retired vehicle:** explicit operations are refused with the current state; old telemetry messages that would cause no change stay silent no-ops (`fleet/domain/Vehicle.java:118-121`). *Reviewer decision (Q9).*
- **Which bookings are reassigned:** Confirmed, trip not started, not expired (start deadline = min(start + no-show, end): Reviewer decision, Pending PO approval, XD-09), including those whose window is already open. *Reviewer decision, listed for PO confirmation (WW-153), P2/A; D-15 PO decision.*
- **A booking starting exactly now:** its window is open, so it is in scope.
- **Concurrent requests:**
  - Deactivation racing a new booking on the same vehicle: the booking locks the vehicle and re-checks `active`; if it commits first it is found by the reassignment (FR-012).
  - Two operators acting on the same vehicle: optimistic version, as in WW-25.
  - Retire or deactivate racing a trip start (FR-007).
  - Reactivation racing a pending reassignment: the reassignment re-reads the vehicle under lock and does nothing if the vehicle is offerable again (FR-019).
  - Cancellation or trip start racing a reassignment: the reassignment re-reads the booking under lock and skips it if it is no longer Confirmed and not started.
- **Reassignment target is taken meanwhile:** the exclusion constraint is the final guard; the booking side tries the next candidate (C4).
- **Unknown vehicle id or malformed id:** not found, as in WW-25 (`VehicleExceptionHandler.java:62-64`).
- **Unallocated vehicle** (no organization): may be activated. Allocation, activation and state are independent (Official requirement, `doc/content/requirements/po-divergences.md:7`, D-12). It is offered to nobody anyway.

## Requirements

### Lifecycle matrix (what each operation does)

| State | Activate | Deactivate | Retire |
| --- | --- | --- | --- |
| Available | allowed | allowed | allowed |
| Reserved | allowed | allowed (P2/A) | refused |
| In use | allowed, state unchanged | refused (P1/B) | refused (AC4) |
| Maintenance | allowed, stays Maintenance (AC2) | allowed | allowed |
| Retired | refused | refused | refused |

Provenance: Official requirement (Figure 3.3, AC2, AC4, §3.3.1) except the cells marked P1/B and P2/A (Reviewer decision, listed for PO confirmation in WW-153). The flag is independent of the operational state. A repeat that changes nothing is a 200 no-op before any state guard (Q10). Full 30-cell table: [data-model.md](data-model.md).

### Functional requirements

Lifecycle operations (provided by WW-91):

- **FR-001** The system MUST let an operator activate a vehicle. This sets the active flag and leaves the operational state unchanged. *Official requirement:* Jira AC1; §3.3.1; ADR 0013; FR-O3.
- **FR-002** Activation MUST NOT clear or bypass a blocking condition. A vehicle in Maintenance stays in Maintenance and unavailable. *Official requirement:* Jira AC2; BR18; US22 crosswalk. Reconfirmed by the PO: "activating a vehicle never removes a maintenance restriction on its own"; only the WW-35 release does, with no unresolved blocking ticket and confirmation that the fault is fixed ([PR #106](https://github.com/Amorim3000/work-wheels/pull/106#issuecomment-7556477692), 2026-12-09).
- **FR-003** The system MUST let an operator deactivate a vehicle in Available, Reserved or Maintenance. This clears the active flag and leaves the operational state unchanged (deactivation is never Maintenance). Deactivating an In use vehicle MUST be refused with the current state; no deactivation is scheduled for later. *Official requirement:* Jira AC3; ADR 0013; §3.3.1. *Reviewer decision:* P1/B (In use refused), P2/A (Reserved allowed).
- **FR-004** When a vehicle is deactivated or retired, every booking on it that is Confirmed, not started and not expired (including those whose start window is already open) MUST be reassigned to an equivalent vehicle by a single reassignment operation in the booking module, reused by WW-28 and WW-32. The reassignment:
  - keeps the booking id, user, organization, original department (BR19), hub, interval and quota usage; it never cancels and recreates the booking, and it keeps the booking even if the department quota was lowered since (BR2);
  - picks the candidate by D-17: "same organization, hub and type, allowed for the department, active and not in maintenance; ranked as in BR20" (*PO decision recorded in WW-107, PR #80 not merged yet; confirmed 2026-12-01*);
  - uses the vehicle-type eligibility accepted when the booking was confirmed (XD-09, XD-10; P4/A, *Pending PO approval* as a BR4 clarification);
  - considers only vehicles currently at the booking's hub (`currentHub` = hub, XD-13); it does not predict returns or arrivals (P5/A, *Reviewer decision*);
  - requires the candidate to be free for the whole interval including the turnaround buffer (BR1, BR22);
  - ranks by BR20 (most slack after the previous booking, then highest battery) with a deterministic tie-break defined by WW-30;
  - requires no minimum battery for a future booking; BR4 and D-02 apply at the start of use (*Reviewer decision*, from BR4 text "battery is checked at the start of use");
  - stays within the booking's organization (BR17).

  *Sources:* Jira AC3 and Design note; ADR 0013; ADR 0010; BR20; XD-11. Retirement in scope: Jira intro "withdrawing a vehicle moves its future bookings" (Official requirement) plus P3/A applied to retirement (*Pending PO approval*). Where it runs: *Developer contract with WW-30 (Afonso)*, C4.
- **FR-005** When the move succeeds, no notification is sent. When no equivalent vehicle exists for a booking, its owner MUST be notified in the app. *Official requirement:* Jira AC3; ADR 0013.
  - *Proposed (P3/A, Pending PO approval, XD-11):* the booking stays Confirmed on the withdrawn vehicle; My Bookings shows a warning on it, derived from current state when My Bookings is read (a Confirmed, not-started booking whose vehicle is inactive or retired and not yet swapped); no warning is stored, so it disappears when the vehicle is reactivated or the booking is swapped; the swap is tried again when the window opens and at trip start, through the same reassignment logic (WW-87). The user may cancel free of charge before (BR9).
  - *While the booking waits (window open, no swap yet):* on a deactivated vehicle, WW-87's normal edge applies and the vehicle becomes Reserved while still inactive; on a Retired vehicle the state never changes (Retired is terminal). In both cases the trip cannot start on that vehicle: the start is refused and the booking is released at the no-show deadline with no fee (BR21). These window-open behaviours are part of P3/A: *Pending PO approval (XD-11)*; implementation: *Developer contract with WW-87 and WW-30*.
  - The warning is computed by the booking module at read time, not stored and not a new notification module (*Developer contract with WW-30*; coordinator decision 2026-12-07, N1).
  - "No candidate" and a technical failure are different outcomes. A technical failure is not an outcome: the booking stays unhandled and recovery (FR-018) processes it again. Because the warning is derived from current state, the owner may see it until recovery swaps the booking.
- **FR-006** The system MUST let an operator retire a vehicle in Available or Maintenance. Retirement atomically sets the state to Retired and the active flag to false, in one change with one history entry. Retired is terminal. *Official requirement:* Jira AC4; §3.3.1; N8; Figure 3.3. *Reviewer decision:* `active=false` (Q8).
  - Retiring a Reserved vehicle MUST be refused with the current state (Figure 3.3, *Official requirement*).
  - Retirement itself does **nothing else**: the vehicle stays allocated (counted in `F`, XD-02) and keeps its `currentHub`, so it still occupies a place until FR-006a (XD-12, *PO decision* 2026-12-09).
- **FR-006a** The system MUST let an operator confirm that a Retired vehicle has physically left its hub. The confirmation, in one transaction, sets the vehicle's organization and current hub to none and writes one DEALLOCATED history entry; trips, bookings, tickets and history are kept, and the vehicle still counts in the global retired total. A vehicle that is not Retired is refused with `409 VEHICLE_LIFECYCLE_CONFLICT` and its current state; a repeat on an already deallocated vehicle returns 200 with nothing written; a vehicle with an unresolved maintenance ticket is refused with `409 VEHICLE_HAS_UNRESOLVED_TICKETS` (Q16). *PO decision:* XD-12 ([PR #107](https://github.com/Amorim3000/work-wheels/pull/107#issuecomment-7556478492)). *Reviewer decision:* the operation shape. Q16 is an *Engineering recommendation (Francisco Correia, 2026-12-11), proposal for PO confirmation*, the same rule as WW-13 FR-014 for allocation from the pool. Locks (XD-17): maintenance advisory lock of the vehicle, then the vehicle row; the ticket check goes through the `fleet.api.VehicleTicketGuard` port that `maintenance` implements, shared with WW-13 (`fleet` must not call `MaintenanceApi`: `maintenance` already depends on `fleet`, Table 4.4). Developer contract with the WW-116 developer; [WW-153 register, "Engineering review and integration contracts"](https://github.com/Amorim3000/work-wheels/blob/WW-153-consolidated-review-decisions/doc/content/requirements/review-decisions-i4.md#engineering-review-and-integration-contracts-2026-12-11).
- **FR-007** Retiring or deactivating a vehicle In use MUST be refused, leaving the vehicle unchanged. The check and the change MUST be one atomic decision, so a trip starting at the same moment cannot slip through. *Official requirement:* Jira AC4; ADR 0003. Deactivation part: P1/B.
- **FR-008** After retirement, every later administrative change of the vehicle MUST be refused with an error that states the current state. This covers activate, deactivate, retire and the existing edit. Telemetry messages that would change nothing may still be ignored silently. *Official requirement:* Jira AC4. *Reviewer decision:* telemetry no-op (Q9). The existing edit refusal `409 VEHICLE_NOT_EDITABLE` gains the current state.
- **FR-009** Any refusal caused by the current state MUST return 409 and tell the caller the current operational state and active flag. *Official requirement:* Jira AC4; XD-14.
- **FR-017** Repeated activate or deactivate with a valid version MUST succeed without change: 200 with the current vehicle, no history entry, no signal. *Reviewer decision* (Q10); XD-14.

History (provided by WW-91, consumed by WW-90):

- **FR-010** Every change of operational state or active flag MUST be recorded in the same transaction as the change, with:
  - vehicle id and the organization at the time of the change;
  - time (injected clock);
  - actor kind (USER or SYSTEM) and the OIDC subject when USER; never a fake user for automated paths;
  - cause (ACTIVATE, DEACTIVATE, RETIRE, or the cause from another story, for example BLOCKING_FAULT, TRIP_START);
  - previous and new state; previous and new active flag;
  - the vehicle version after the change, for deterministic ordering.

  This covers every path that changes these fields, including paths owned by other stories (WW-87 Reserved/In use, WW-28/WW-32 Maintenance, WW-35 restore, WW-30 open-window swap). *Official requirement:* Jira AC5; ADR 0013. Field list: *Reviewer decision*.
  - WW-35 restore: `FleetApi.releaseFromMaintenance(vehicleId, cause)`, where the cause carries the ticket id, the actor and the time, so Fleet writes its own history row in the release transaction and Maintenance never writes to the history table. The signature changes when this story adds the history table. *Developer contract with the WW-35 developer* ([PR #106](https://github.com/Amorim3000/work-wheels/pull/106#discussion_r4874721691), 2026-12-10).
- **FR-010a** A newly registered vehicle gets a REGISTER entry; each vehicle existing before the migration gets one BASELINE entry with its current values. No earlier history is invented. REGISTER and BASELINE are initial entries, not transitions. *Reviewer decision* (Q11).
- **FR-011** History entries MUST be append-only, tenant-isolated like the vehicle (BR17, ADR 0016, XD-16) and readable by WW-90 through a public `fleet.api` query with half-open periods `[from, to)` and the last known entry before a period. *Official requirement:* Jira AC5, AC6; ADR 0001/0016; Table 4.4. Query shape: *Developer contract with WW-90* (C3).
- **FR-011a** The history MUST support the ADR 0013 formulas unchanged: utilization = time in use during active periods ÷ time active; availability = time available during active periods ÷ time active; uses per vehicle-day = trips started ÷ active vehicle-days. Unknown data is never shown as zero. These KPIs are not WW-24's quota usage. *Official requirement:* ADR 0013. Per-organization attribution of active periods when a vehicle changes organization needs allocation history: *Developer contract with WW-13 and WW-90*.

Consistency and boundaries:

- **FR-012** A booking created concurrently with a deactivation or retirement MUST either see the vehicle as inactive and not use it, or be included in the reassignment. *Official requirement:* Jira AC1, AC3; ADR 0003. The booking half (re-check `active` after locking the vehicle) is *Developer contract with WW-30*.
- **FR-013** The fleet module MUST NOT depend on booking types. Fleet publishes `VehicleWithdrawn` after its transaction commits; booking reacts in its own transaction. Fleet never holds the vehicle lock while booking rows are locked. *Official requirement:* Table 4.4; ADR 0001. Mechanism: XD-11, XD-17 (*Engineering recommendation*).
- **FR-014** Only `FLEET_MANAGER` MAY change the lifecycle. ADMIN has no business permissions by itself; TECHNICIAN gets no lifecycle permission from its cross-organization scope. *Official requirement:* Jira AC6. Role reading: XD-15.
- **FR-015** A user scoped to one organization MUST NOT reach or change another organization's vehicles or history (403 for the role on lifecycle routes; 404 for organization-scoped reads; RLS on history). Reassignment never picks a vehicle of another organization. *Official requirement:* Jira AC6; BR17; XD-14, XD-16.
- **FR-016** Concurrent changes to the same vehicle MUST NOT be lost. A stale change is refused as `409 VEHICLE_VERSION_CONFLICT`, as in WW-25. *Official requirement:* vehicle contract H13; ADR 0003.
- **FR-018** Reassignment MUST be recoverable: if the process stops after the fleet commit and before the booking side finishes, the affected bookings are still processed later. Handling is idempotent; a duplicate or stale signal does no harm. *Reviewer decision* (report §5, XD-11); mechanism *Engineering recommendation* (persisted state plus a booking-side recovery sweep, no Kafka, no outbox unless the WW-30 owner prefers one), *Developer contract with WW-30*.
- **FR-019** The booking side MUST re-check the vehicle and the booking under its own locks before acting, so a reactivation, cancellation, trip start or concurrent swap that happened meanwhile turns the handling into a no-op. *Reviewer decision* (report §5); *Developer contract with WW-30*.
- **FR-020** Deactivation and retirement MUST NOT free hub capacity or change the allocated-vehicle count. A deactivated or retired vehicle still at a hub keeps occupying its place until its removal is confirmed (FR-006a) or, for a deactivated vehicle, it leaves the hub (XD-02, XD-12, XD-13). Example: a hub of capacity 10 with 10 parked vehicles stays full after one of them is retired; BR23 still counts that vehicle in `F`. *Official requirement* (BR11, BR23 as defined in XD-01/XD-02).

Interface (provided by WW-91):

- **FR-021** The operator's Vehicles page (PR #79, WW-25) MUST be extended, not duplicated: the "Offered to clients" column becomes "Activation status", separate from the operational state column; each row shows only the actions its state allows; retirement asks for confirmation; refusals show the current state. *Reviewer decision* (Q12). Gated on PR #79 merging (still open on 2026-12-07).

Consumed (enforced by other stories, cited here, not built here):

- **FR-C1** "Inactive vehicles are never offered" is enforced by availability search and booking (WW-29, WW-30), which filter `active = true`.
- **FR-C2** Setting Reserved and In use is WW-87 (In use only after the deposit hold is accepted, D-16). Blocking faults putting the vehicle in Maintenance are WW-28 and WW-32; a blocking fault during a trip keeps the trip active and the vehicle goes to Maintenance after the return (D-04). Restoring to Available is WW-35, and it never changes the active flag. They are not built here, but their state changes are recorded by FR-010.
- **FR-C3** When an open-window booking is reassigned, the old vehicle goes Reserved → Available and the new one Available → Reserved in the booking's transaction. These are WW-87's transitions reached through `fleet.api` and recorded by FR-010. WW-87's window-open edge must try the swap first, and must never move a Retired vehicle to Reserved. *Developer contract with WW-30 and WW-87.*
- **FR-C4** The trip-start swap (WW-87) reuses the same reassignment logic for one booking. *Developer contract with WW-87 and WW-30.*

### Key entities

- **Vehicle** (existing): operational state (Available, Reserved, InUse, Maintenance, Retired), active flag, organization, optimistic version. `currentHub` comes from WW-105 (D-05, XD-13).
- **Vehicle lifecycle change** (new): one entry per change, plus REGISTER and BASELINE initial entries. Fields in FR-010.
- **VehicleWithdrawn signal** (new, `fleet.api`): published after a deactivation or retirement commits. It carries the vehicle, the organization at the time, the reason, the time, and the vehicle version after the change as the unambiguous transition id (C2).
- **Booking, equivalent vehicle, booking warning** (booking side, WW-30): see [C4](contracts/booking-api-reassignment.PROPOSED.md).

### Out of scope / owned by other stories

| Concern | Owner |
| --- | --- |
| Booking module, bookings, availability query, refusal codes, `booking.api`; implementation of the reassignment inside booking | WW-30 (Afonso). WW-91 owns the behaviour and the acceptance tests; C4 is a developer contract |
| "Inactive never offered" in search and booking | WW-29, WW-30 |
| Reserved when the window opens; In use at trip start; trip-start swap | WW-87 |
| Blocking/cosmetic faults to Maintenance; reuse of reassignment | WW-28, WW-32 |
| Ticket workflow, `maintenance` module, `FleetApi.findById`/`VehicleSnapshot` | WW-116 (PR #84, open) |
| Restore to Available when no blocker remains | WW-35 |
| `currentHub`, physical capacity, seed of active demo vehicles | WW-105 |
| Vehicle-type eligibility per department; snapshot fields | WW-23, WW-30 (XD-09) |
| KPIs computed from the history | WW-90 |
| Vehicle register/edit screens | WW-25 (PR #79, open) |
| Allocation to organizations | WW-13. The ALLOCATED history write inside WW-13's allocation operation is WW-91's (T003a; WW-91 owns the history table) |
| Deallocation of a retired vehicle | In scope since the PO decision on XD-12 (FR-006a) |
| Account deactivation cancelling bookings (D-10) | WW-86 with WW-30/WW-31 |
| Timing of reassignment after a blocking fault during a trip (D-04, PR #80 review point 4) | WW-28/WW-32; mentioned only |
| External notification channels (e-mail, push) | Extension (ADR 0017) |

### Dependencies

**Provided by WW-91 (producer):**
- C1 lifecycle REST operations: [contracts/vehicle-lifecycle-api.md](contracts/vehicle-lifecycle-api.md).
- C2 `fleet.api` `VehicleWithdrawn` signal: [contracts/fleet-api-vehicle-withdrawn.md](contracts/fleet-api-vehicle-withdrawn.md).
- C3 `fleet.api` lifecycle history query, for WW-90: [contracts/fleet-api-lifecycle-history.md](contracts/fleet-api-lifecycle-history.md).
- C4 booking reassignment: **PROPOSED, developer contract with the WW-30 owner** ([contracts/booking-api-reassignment.PROPOSED.md](contracts/booking-api-reassignment.PROPOSED.md)).

**Consumed:**

| What | Owner | Status |
| --- | --- | --- |
| Bookings, booking module, vehicle row lock, reassignment (C4), booking warning, recovery sweep | WW-30 | Not started; no branch on origin; Jira link "WW-30 blocks WW-91" |
| Accepted-conditions snapshot incl. type eligibility | WW-30, WW-23 (XD-09) | Developer contract |
| `active = true` filter in search/booking | WW-29, WW-30 | Not started |
| `currentHub` (same hub, currently present) | WW-105 (XD-13) | Spec in progress |
| Department type eligibility (deny-list) | WW-23 (XD-10) | Spec in progress |
| Reserved/Available moves in an open-window swap; trip-start swap | WW-87 | Developer contract |
| Allocation history for per-organization KPIs | WW-91 writes ALLOCATED entries inside WW-13's allocation operation (merge after WW-13); WW-90 reads them | Developer contract with WW-13 and WW-90 |
| Seed vehicles written through the history path or with BASELINE rows | WW-105 | Developer contract |
| `FleetApi` extension (`findById`, `VehicleSnapshot`), next migration | WW-116 / PR #84 | Open PR |
| Vehicles screen | WW-25 / PR #79 | Open PR |

## Success criteria

- **SC-001** Each Jira AC (1–6) has at least one automated scenario at the level in [test-strategy.md](test-strategy.md), tagged `@REQ_WW-91` and with its `@TEST_` key. Execution evidence is recorded in Xray against the reviewed commit. AC3 is not marked done until the reassignment has been tested with the real booking module.
- **SC-002** Every combination of the five operational states and the two flag values is covered by a decision-table test against the three operations. Results match the lifecycle matrix.
- **SC-003** Across all automated tests, the number of effective state/active changes equals the number of history entries with a cause other than REGISTER or BASELINE; each registered vehicle has exactly one REGISTER entry and each pre-existing vehicle exactly one BASELINE entry. No change without an entry, no entry without a change.
- **SC-004** In the two-tenant test, a user of organization A obtains no data about organization B's vehicles or history, causes no change to them, and no reassignment of an A booking picks a B vehicle.
- **SC-005** In the concurrency tests, every run ends with exactly one outcome: retire (or deactivate) wins or the trip start wins, never both; and a deactivation racing a booking creation leaves no Confirmed, not-started booking on an inactive vehicle unprocessed.
- **SC-006** For a deactivation with N bookings in scope and enough equivalent vehicles, N bookings end on equivalent vehicles and no warning is created. With no candidate, every affected booking keeps its id and My Bookings shows exactly one warning for it (outcome subject to P3/A PO approval).
- **SC-007** After a simulated crash between the fleet commit and the booking handling, recovery processes every affected booking exactly once.

## Decisions (consolidated 2026-12-07)

| Id | Decision | Provenance | Source |
| --- | --- | --- | --- |
| D-12 | New and pre-V5 vehicles start inactive; activation, state and allocation are independent; unknown fault codes block; V5 is not repeated | Official requirement | `po-divergences.md:7`, `vehicle-contract.md:66`, ADR 0013, WW-107 comment 2026-12-01 |
| D-17 | Equivalent vehicle: same organization, hub and type, allowed for the department, active and not in maintenance; ranked as in BR20 | PO decision recorded in WW-107, PR #80 not merged yet | Earlier WW-107 description; PO comment 2026-12-01 |
| D-15 | Start window from booking start to start + no-show; vehicle Reserved when it opens | PO decision recorded in WW-107, PR #80 not merged yet | WW-107 |
| D-04, D-16 | Fault during trip: trip continues, Maintenance after return; trip active only after deposit hold accepted | PO decision recorded in WW-107, PR #80 not merged yet | `product-decisions-i4.md` |
| P1/B | Deactivating In use is refused; nothing scheduled; trip not interrupted | Reviewer decision, listed for PO confirmation (WW-153) | Review 2026-12-07 |
| P2/A | Deactivating Reserved is allowed; open-window booking reassigned while trip not started | Reviewer decision, listed for PO confirmation (WW-153) | Review 2026-12-07 |
| P3/A | No candidate: keep booking, warning in My Bookings derived from current state, retry at window open and trip start, window-open behaviours of FR-005; also for retirement | Pending PO approval | Review 2026-12-07; XD-11 |
| P4/A | Preserve type eligibility accepted at confirmation | Pending PO approval | Review 2026-12-07; XD-09 |
| P5/A | Only vehicles currently at the hub are candidates | Reviewer decision | Review 2026-12-07; XD-11 |
| Q8 | Retire sets RETIRED + active=false atomically | Reviewer decision | Review 2026-12-07; XD-12 |
| XD-12 | Retirement keeps the vehicle allocated; after the operator confirms its physical removal it is deallocated and its `currentHub` cleared in one transaction; it still counts in the global retired total | PO decision | [PR #107](https://github.com/Amorim3000/work-wheels/pull/107#issuecomment-7556478492), 2026-12-09 |
| Q16 | Removal confirmation refused while the vehicle has an unresolved ticket (`409 VEHICLE_HAS_UNRESOLVED_TICKETS`) | Engineering recommendation (Francisco Correia, 2026-12-11), proposal for PO confirmation; same rule as WW-13 FR-014 for the pool | PO rule on ticket organization, [PR #84](https://github.com/Amorim3000/work-wheels/pull/84#issuecomment-7556476102) |
| AC2 reading | Activation never removes a maintenance restriction | PO decision (reconfirmation) | [PR #106](https://github.com/Amorim3000/work-wheels/pull/106#issuecomment-7556477692), 2026-12-09 |
| WW-35 history | `releaseFromMaintenance(vehicleId, cause)`; Fleet writes the history row | Developer contract with the WW-35 developer | [PR #106](https://github.com/Amorim3000/work-wheels/pull/106#discussion_r4874721691), 2026-12-10 |
| Q9 | Explicit operations on Retired refused; silent telemetry no-ops kept | Reviewer decision | Review 2026-12-07 |
| Q10 | Repeats are idempotent (200, no history, no signal) | Reviewer decision | Review 2026-12-07; XD-14 |
| Q11 | History fields, REGISTER/BASELINE, SYSTEM actor, version ordering | Reviewer decision | Review 2026-12-07 |
| Q12 | Extend PR #79 Vehicles page; "Activation status" column | Reviewer decision | Review 2026-12-07 |
| Q13 (mechanism) | After-commit `VehicleWithdrawn` + persistent recovery; vehicle lock never held while locking bookings | Engineering recommendation | XD-11, XD-17 |
| Q13 (booking handling) | Booking handler, recovery sweep and warning derivation | Developer contract with WW-30 (Afonso) | XD-11 |
| Q15 | `FLEET_MANAGER` only | Reviewer decision | XD-15 |
| C4 | Reassignment in booking, one operation for WW-91/28/32 | Developer contract with WW-30 (Afonso) | XD-11 |

## Assumptions

- "Operator" means the `FLEET_MANAGER` role (XD-15).
- Booking and notification do not exist on `main` (checked 2026-12-07: no `booking` package, no notification code). AC3 can only be verified end to end after WW-30.
- No `WW-30` branch exists on `origin` (checked 2026-12-07). C4 is a draft that must be validated against the booking code that actually exists before implementation starts.
