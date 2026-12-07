> Status: Draft for review, not approved. Prepared 2026-12-07.

# Feature Specification: WW-91 — Activate, deactivate and retire vehicles

**Feature branch:** `WW-91-vehicle-activation`
**Created:** 2026-12-07 | **Status:** Draft for review, not approved
**Input:** Jira [WW-91](https://work-wheels-tqs.atlassian.net/browse/WW-91) (read 2026-12-07, last updated 2026-11-29), US22, gap N8, FR-O3, BR6, BR18, BR20, UC8, Product Specification §3.3.1 and Figure 3.3, [ADR 0013](../../doc/content/architecture/decisions/0013-vehicle-availability-faults-and-maintenance.md), [ADR 0010](../../doc/content/architecture/decisions/0010-booking-request-and-vehicle-assignment.md), [ADR 0003](../../doc/content/architecture/decisions/0003-booking-consistency.md). Umbrella Xray Test [WW-98](https://work-wheels-tqs.atlassian.net/browse/WW-98).

## How to read this spec

New vehicles are registered inactive (already true in the code). Operators need three actions: **activate**, **deactivate** and **retire**. Deactivating a vehicle must not strand the people who booked it: their future bookings move to an equivalent vehicle. Every change of state or of the active flag is recorded so the business KPIs (WW-90) can be computed over active time.

The story touches the booking module, which belongs to WW-30 (Afonso). WW-91 builds the fleet side. The booking side of "move future bookings" is proposed here as a contract **to agree with the WW-30 owner**. It is not decided ([review question Q1](review-questions.md#q1-who-builds-the-bookingapi-reassignment)).

Decision tiers used below (shared brief):
- **(a)** on `main`: ADRs 0001–0018, product baseline, Product Specification.
- **(b)** decided by the PO in Jira WW-107 and recorded only in unmerged PR #80.
- **(c)** still open. These are marked `[NEEDS CLARIFICATION]` and listed in [review-questions.md](review-questions.md).

Figure 3.3 is an image. Two text versions are used:
- **Approved, on main:** `doc/content/requirements/diagrams/vehicle-lifecycle.mmd`.
- **Pending, PR #80 (tier b):** `doc/content/requirements/diagrams/i4/vehicle-lifecycle.mmd` on `origin/WW-107-open-product-decisions-for-i-4`. It differs only on the D-04 edges, a blocking fault during a trip (see [research.md](research.md#r1-figure-33-two-versions)).

## User scenarios and testing

### User story 1 — Activate a vehicle (P1)

Inês (operator) activates a registered vehicle so it can be offered for booking. Activation is a flag, not a state change. It never overrides a blocking condition.

**Why this priority:** a new vehicle is inactive until activated (ADR 0013), so no vehicle reaches users without this action. Demo data is the exception: the WW-105 seed creates active vehicles.

**Independent test:** register a vehicle, activate it, then read it back. The active flag is now true, the state is unchanged and one history entry exists.

**Acceptance scenarios:**
1. *(Jira AC1)* **Given** a newly registered vehicle (state Available, inactive), **When** an operator activates it, **Then** the vehicle becomes active **and** its operational state is still Available. **And Given** any inactive vehicle, **When** users search or book, **Then** that vehicle is never offered.
2. *(Jira AC2)* **Given** a vehicle in Maintenance (an unresolved blocking condition), **When** an operator activates it, **Then** it becomes active **and** stays in Maintenance, unavailable and not offered.

---

### User story 2 — Deactivate a vehicle without stranding bookings (P1)

Inês deactivates a vehicle for planned downtime. Its future bookings move to an equivalent vehicle. A user whose booking cannot be moved is told in the app.

**Why this priority:** this is the core of N8, and ADR 0013 rejects "flagging instead of reassigning".

**Independent test:**
- *Fleet side (testable without booking):* deactivate an active vehicle. It becomes inactive, its state is unchanged, one history entry exists and one "vehicle withdrawn" signal is emitted.
- *End-to-end:* needs the booking module (WW-30).

**Acceptance scenarios:**
1. *(Jira AC3, part 1)* **Given** an active vehicle with future bookings and an equivalent vehicle free for each booking's interval, **When** an operator deactivates it, **Then** each future booking is moved to an equivalent vehicle **and** no user is notified.
2. *(Jira AC3, part 2)* **Given** an active vehicle with a future booking and no equivalent vehicle free for that booking's interval, **When** an operator deactivates it, **Then** the booking's owner is notified in the app. What happens to that booking is [NEEDS CLARIFICATION: Q3].
3. *(N8, tier a; restates AC1 for deactivation)* **Given** an active, available vehicle with no future bookings, **When** an operator deactivates it, **Then** it is not offered **and** its state stays Available (it does not become Maintenance, per ADR 0013).

---

### User story 3 — Retire a vehicle for good (P1)

Inês retires a vehicle that leaves the fleet. Retirement is final.

**Why this priority:** FR-O3 lists Retired. §3.3.1 says it is terminal.

**Independent test:** retire an available vehicle. Then try activate, deactivate, edit and retire again. Each attempt is refused and the error shows the current state.

**Acceptance scenarios:**
1. *(Jira AC4, part 1)* **Given** a vehicle In use, **When** an operator tries to retire it, **Then** the request is refused, the vehicle is unchanged **and** the error shows the current state (In use).
2. *(Jira AC4, part 2)* **Given** a Retired vehicle, **When** anyone tries any later change (activate, deactivate, retire, edit), **Then** it is refused **and** the error shows the current state (Retired).

---

### User story 4 — Lifecycle history (P1, needed by WW-90)

Every change of operational state or of the active flag is recorded with its time and who made it.

**Why this priority:** WW-90 computes KPIs over active time (ADR 0013: utilization, availability and uses per vehicle-day all divide by active time). Without the history WW-90 cannot be built.

**Independent test:** perform activate, deactivate and retire, plus one system-driven state change (a blocking fault through the existing `FleetApi.markUnderMaintenance`). Each produces exactly one history entry with the time, the actor, and the before and after values.

**Acceptance scenarios:**
1. *(Jira AC5)* **Given** any vehicle, **When** its state or its active flag changes for any reason, **Then** one entry is recorded with the time of the change and the user (or the system actor) who made it.

---

### User story 5 — Only operators, never across organizations (P1)

**Acceptance scenarios:**
1. *(Jira AC6, part 1)* **Given** a user without the operator role (client manager, employee, technician, admin), **When** they try to activate, deactivate or retire a vehicle, **Then** the request is refused and nothing changes.
2. *(Jira AC6, part 2)* **Given** a vehicle of organization B, **When** a user scoped to organization A tries to reach it, **Then** it cannot be reached. The lifecycle routes refuse with 403 (operator-only), and the history query returns no B rows under A's scope (RLS). Operators are cross-organization by design; this reading is to be confirmed in Q15.

### Edge cases

- **Repeated actions:** activating an active vehicle, or deactivating an inactive one: no-op or refusal? Is a history entry written? [NEEDS CLARIFICATION: Q10]
- **Deactivating a Reserved vehicle** (booking window open, D-15 tier b) **or an In use vehicle:** [NEEDS CLARIFICATION: Q6]
- **Retiring a Reserved vehicle:** both diagrams allow retire only from Available or Maintenance. AC4 forbids only In use. [NEEDS CLARIFICATION: Q7]
- **Retiring a vehicle with future bookings:** reassign them like deactivation, or refuse? The Jira intro says "withdrawing" moves bookings; §3.3.1 and AC3 name only deactivation. [NEEDS CLARIFICATION: Q7]
- **Active flag of a retired vehicle** (affects KPIs over active time): [NEEDS CLARIFICATION: Q8]
- **System paths on a retired vehicle:** today `markUnderMaintenance` silently ignores a retired vehicle (`fleet/domain/Vehicle.java:118-121`). AC4 says "any later change is refused" ([Q9](review-questions.md#q9-retired-is-final-versus-the-existing-silent-no-op)).
- **Which bookings count as "future":** start after now? What about a booking whose window has opened but whose trip has not started? [NEEDS CLARIFICATION: Q5]
- **A booking starting exactly now** at deactivation (boundary of Q5).
- **Concurrent requests:**
  - Deactivation racing a new booking on the same vehicle: the booking must see the new flag, or be included in the reassignment (FR-012).
  - Two operators acting on the same vehicle (optimistic version, as in WW-25).
  - Retire racing a trip start (FR-007).
- **Reassignment target is taken meanwhile:** another booking takes the equivalent vehicle between selection and commit (booking-side, contract C4).
- **Unknown vehicle id or malformed id:** not found, as in WW-25 (`VehicleExceptionHandler.java:150-154`).
- **Unallocated vehicle** (no organization): may it be activated? Allocation, activation and state are independent (tier a, `doc/content/requirements/po-divergences.md:7`). An unallocated vehicle is offered to nobody anyway.

## Requirements

### Functional requirements

Lifecycle operations (provided by WW-91):

- **FR-001** The system MUST let an operator activate a vehicle. This sets the active flag and leaves the operational state unchanged. *Source:* Jira AC1; §3.3.1 ("activation is a separate operator action, not a state transition"); ADR 0013; FR-O3 (tier a).
- **FR-002** Activation MUST NOT clear or bypass a blocking condition. A vehicle in Maintenance stays in Maintenance and unavailable. *Source:* Jira AC2; BR18; US22 crosswalk "no activation can clear a blocking condition" (tier a).
- **FR-003** The system MUST let an operator deactivate a vehicle. This clears the active flag and leaves the operational state unchanged (deactivation is never Maintenance). *Source:* Jira AC3; ADR 0013 (deactivation as Maintenance rejected); §3.3.1 (tier a). Allowed source states: [NEEDS CLARIFICATION: Q6].
- **FR-004** When a vehicle is deactivated, its future bookings MUST be moved to an equivalent vehicle. Moving respects:
  - BR1/BR22: no overlap, including the turnaround buffer;
  - BR2: department quota;
  - BR20: the system chooses, using the assignment ranking.

  Each booking is handled in its own transaction. *Source:* Jira AC3 and Design note; ADR 0013; ADR 0010; BR20 (tier a).
  - Which bookings count as future: [NEEDS CLARIFICATION: Q5].
  - What "equivalent" means: D-17, tier (b): "same organization, hub and type, allowed for the department, active and not in maintenance; ranked as in BR20". Because WW-91's Jira still lists D-17 as open, confirmation is requested in Q2.
  - Who builds the booking side: [NEEDS CLARIFICATION: Q1].
- **FR-005** When no equivalent vehicle is available for an affected booking, its owner MUST be notified in the app. No notification is sent when the move succeeds. *Source:* Jira AC3; ADR 0013 "notified only when none exists" (tier a).
  - Fate of that booking: [NEEDS CLARIFICATION: Q3].
  - Notification channel, storage and owner: [NEEDS CLARIFICATION: Q4]. No notification mechanism exists in the code.
- **FR-006** The system MUST let an operator retire a vehicle. Retired is terminal. *Source:* Jira AC4; §3.3.1 "Retired is terminal"; N8 "a retired vehicle never returns"; Figure 3.3 (`Available → Retired`, `Maintenance → Retired`) (tier a).
  - Retire from Reserved: [NEEDS CLARIFICATION: Q7].
  - Effect on future bookings: [NEEDS CLARIFICATION: Q7].
  - Effect on the active flag: [NEEDS CLARIFICATION: Q8].
- **FR-007** Retiring a vehicle In use MUST be refused, leaving the vehicle unchanged. The check and the change MUST be one atomic decision, so a trip starting at the same moment cannot slip through. *Source:* Jira AC4 (tier a); atomicity per ADR 0003.
- **FR-008** After retirement, every later change of the vehicle MUST be refused with an error that states the current state. This covers activate, deactivate, retire and the existing edit. *Source:* Jira AC4 (tier a). The existing edit refusal is `VehicleNotEditableException`, 409 `VEHICLE_NOT_EDITABLE` (`VehicleExceptionHandler.java:129-132`), which does not yet state the current state. System paths: [NEEDS CLARIFICATION: Q9].
- **FR-009** Any refusal caused by the current state MUST tell the caller the current operational state and active flag. *Source:* Jira AC4 ("the error shows the current state").

History (provided by WW-91, consumed by WW-90):

- **FR-010** Every change of operational state or active flag MUST be recorded with:
  - time;
  - actor (user, or an explicit system actor for automated paths);
  - previous and new state;
  - previous and new active flag.

  This covers every path that changes these fields, including those owned by other stories (WW-87 Reserved/In use, WW-28/WW-32 Maintenance, WW-35 restore). The record is written in the same transaction as the change. *Source:* Jira AC5; Jira scope note "feeds the KPIs in WW-90"; ADR 0013 KPIs over active time (tier a).
  - Identifying the system actor, a starting entry at registration and backfill for existing vehicles: [NEEDS CLARIFICATION: Q11].
- **FR-011** History entries MUST be append-only. They MUST be tenant-isolated like the vehicle (BR17, ADR 0016) and readable by WW-90 through a public `fleet.api` query. *Source:* Jira AC5, AC6; ADR 0001/0016; Table 4.4 (reporting reads public APIs only) (tier a).

Consistency and boundaries:

- **FR-012** A booking created concurrently with a deactivation MUST either see the vehicle as inactive and not use it, or be included in that deactivation's reassignment. *Source:* Jira AC1 ("inactive vehicles are never offered") + AC3; ADR 0003 (vehicle row lock) (tier a). The booking half is WW-30's.
- **FR-013** The fleet module MUST NOT depend on booking types. The trigger for reassignment crosses the boundary in the allowed direction (booking depends on fleet). *Source:* Jira Design; Spec Table 4.4; ADR 0001; AGENTS.md (tier a).
- **FR-014** Only the operator role (`FLEET_MANAGER`) MAY change the lifecycle. Every other role is refused. *Source:* Jira AC6 (tier a); `organization/api/Role.java`. Whether TECHNICIAN or ADMIN are ever "operators": [NEEDS CLARIFICATION: Q15].
- **FR-015** A user scoped to one organization MUST NOT reach or change another organization's vehicles or history. The lifecycle routes refuse every non-operator with 403, and the history is filtered by RLS so no rows of another organization are visible (ADR 0016). *Source:* Jira AC6; BR17 (tier a).
- **FR-016** Concurrent changes to the same vehicle MUST NOT be lost. A stale change is refused as a version conflict, as in WW-25 (`VehicleVersionConflictException`). *Source:* vehicle contract H13 (tier a); ADR 0003.

Consumed (enforced by other stories, cited here, not built here):

- **FR-C1** "Inactive vehicles are never offered" is enforced by availability search and booking (WW-29, WW-30), which filter `active = true`. *Source:* WW-30 Design; Jira AC1.
- **FR-C2** Setting Reserved and In use is WW-87. Blocking faults putting the vehicle in Maintenance are WW-28 and WW-32. Restoring to Available is WW-35. They are not built here, but their state changes are recorded by FR-010.

### Key entities

- **Vehicle** (existing): operational state (Available, Reserved, InUse, Maintenance, Retired), active flag, organization, optimistic version. Hub placement (`currentHub`) comes from WW-105 (D-05, tier b).
- **Vehicle lifecycle change** (new): one entry per change. It holds the vehicle, the organization at the time, when, who, why (operation or system cause), and the before and after values of state and active flag.
- **Vehicle withdrawn signal** (new, fleet side): emitted when a vehicle stops being offerable for future bookings, here by deactivation. It carries the vehicle, organization, reason and time.
- **Future booking, equivalent vehicle, in-app notice** (booking side; owner WW-30 or to agree): see [contracts/booking-api-reassignment.PROPOSED.md](contracts/booking-api-reassignment.PROPOSED.md).

### Out of scope / owned by other stories

| Concern | Owner |
| --- | --- |
| Booking module, bookings, availability query, refusal codes, booking.api | WW-30 (Afonso). The reassignment operation is proposed here, to agree |
| "Inactive never offered" in search and booking | WW-29, WW-30 |
| Reserved when the window opens; In use at trip start | WW-87 |
| Blocking/cosmetic faults to Maintenance; reuse of reassignment | WW-28, WW-32 |
| Ticket workflow, `maintenance` module, `FleetApi.findById`/`VehicleSnapshot` | WW-116 (PR #84, open) |
| Restore to Available when no blocker remains | WW-35 |
| Vehicle hub placement `currentHub`; seed of active demo vehicles | WW-105 |
| Type eligibility per department (part of "equivalent") | WW-23 |
| KPIs computed from the history | WW-90 |
| Vehicle register/edit screens | WW-25 (PR #79, open) |
| Allocation to organizations | WW-13 |
| Account deactivation cancelling bookings (D-10) | WW-86 with WW-30/WW-31 |
| Timing of reassignment after a blocking fault during a trip (D-04, PR #80 review point 4) | WW-28/WW-32; only mentioned here |
| External notification channels (e-mail, push) | Extension (ADR 0017) |

### Dependencies

**Provided by WW-91 (producer):**
- C1 lifecycle REST operations: [contracts/vehicle-lifecycle-api.md](contracts/vehicle-lifecycle-api.md).
- C2 `fleet.api` vehicle withdrawn signal: [contracts/fleet-api-vehicle-withdrawn.md](contracts/fleet-api-vehicle-withdrawn.md).
- C3 `fleet.api` lifecycle history query, for WW-90: [contracts/fleet-api-lifecycle-history.md](contracts/fleet-api-lifecycle-history.md).
- C4 `booking.api` reassignment: **PROPOSED, to agree with the WW-30 owner** ([contracts/booking-api-reassignment.PROPOSED.md](contracts/booking-api-reassignment.PROPOSED.md)).

**Consumed:**

| What | Owner | Status |
| --- | --- | --- |
| Bookings, booking module, vehicle row lock in booking | WW-30 | Not started; Jira link "WW-30 blocks WW-91" |
| `active = true` filter in search/booking | WW-29, WW-30 | Not started |
| Vehicle `currentHub` (same hub in D-17) | WW-105 | Spec in progress |
| Department type eligibility (D-17 "allowed for the department") | WW-23 | Spec in progress |
| Seed of active demo vehicles must go through the history path, or write BASELINE rows, so AC5 holds for them | WW-105 | To agree (Q11) |
| `FleetApi` extension (`findById`, `VehicleSnapshot`), migration V9 | WW-116 / PR #84 | Open PR |
| Vehicles screen, if UI is in scope ([Q12](review-questions.md#q12-are-operator-screens-in-scope)) | WW-25 / PR #79 | Open PR |
| In-app notification mechanism | Unknown ([Q4](review-questions.md#q4-the-in-app-notice-channel-storage-and-owner)) | Does not exist |

## Success criteria

- **SC-001** Each Jira AC (1–6) has at least one passing automated scenario at the level in [test-strategy.md](test-strategy.md), tagged `@REQ_WW-91`. Execution evidence is recorded in Xray against the reviewed commit.
- **SC-002** Every combination of the five operational states and the two flag values is covered by a decision-table test against the three operations. Results match this spec, or the scenario stays pending a named open question.
- **SC-003** Across all automated tests, the number of state/active changes equals the number of history entries (no change without an entry, no entry without a change).
- **SC-004** In the two-tenant test, a user of organization A obtains no data about organization B's vehicles or history, and causes no change to them.
- **SC-005** In the concurrency tests, every run ends with exactly one outcome: either retire wins or the trip start wins, never both; and a deactivation racing a booking creation leaves no booking on an inactive vehicle unprocessed.
- **SC-006** For a deactivation with N future bookings and enough equivalent vehicles, N bookings end on equivalent vehicles and 0 notices are created. With none available, every affected owner gets exactly one notice.

## Clarifications

Only approved decisions are recorded here.
- **Tier (a), on main:** new and pre-V5 vehicles are inactive; activation, operational state and allocation are independent. Decided 2026-11-27 (`doc/content/requirements/po-divergences.md:7`, `doc/content/qa/ww-25-acceptance.md:42`, `vehicle-contract.md:66`; H1–H15 approved).
- **Tier (a), on main:** activation is a flag separate from state; inactive is never offered; deactivation is not Maintenance; deactivation reassigns future bookings and notifies only when none exists (ADR 0013).
- **Tier (b), PR #80 only:** D-04 (a blocking fault during a trip: the trip continues, Maintenance after return, future bookings reassigned where possible). It changes Figure 3.3 for the InUse edges. It does not change WW-91's operations.
- **Tier (b), PO comment on WW-107 of 2026-12-01; text only in the earlier WW-107 description** (PR #80 lists it as "previously answered" without restating it): D-15, "a booked trip can start from the booking start until start + 15 min (no-show); no early start. The vehicle becomes reserved when this window opens." It bears on Q5 and Q6.
- **Tier (b), same source:** D-17 (equivalent vehicle), "same organization, hub and type, allowed for the department, active and not in maintenance; ranked as in BR20". WW-91's Jira (updated 2026-11-29) still lists D-17 as open. This is reported as an inconsistency, and confirmation is requested in [Q2](review-questions.md#q2-is-d-17-equivalent-vehicle-decided). Not approved on main.

## Assumptions

- "Operator" means the `FLEET_MANAGER` role (the security configuration and the WW-25/WW-116 routes use it for operator actions). Pending confirmation in Q15.
- Booking and notification do not exist on `main` (checked 2026-12-07: no `booking` package, no notification code). AC3 can only be verified end to end after WW-30.
