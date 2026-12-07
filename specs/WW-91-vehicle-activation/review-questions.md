> Status: Draft — review consolidated 2026-12-07; not approved. This file is history: original questions are kept as written; each has an "Outcome (2026-12-07)" block.

# WW-91 — Review questions and inconsistencies

Each section is one open decision. Recommendations are proposals for the decider; none of them is approved. Blocking levels:
- **spec:** the spec cannot be approved without an answer.
- **implementation:** the spec can be approved, but the affected tasks cannot start.
- **non-blocking.**

| # | Topic | Blocks | Who decides |
| --- | --- | --- | --- |
| Q1 | Who builds the booking.api reassignment | implementation (AC3) | Team with Afonso (WW-30 owner) |
| Q2 | Confirm D-17 "equivalent vehicle" (tier b) | implementation (AC3); sub-points non-blocking | PO |
| Q3 | Booking with no equivalent vehicle: what happens to it | spec (AC3) | PO |
| Q4 | In-app notice: channel, storage, owner | spec (AC3) | PO (what the user sees), team (owner) |
| Q5 | Which bookings are "future" | spec (AC3) | PO |
| Q6 | Deactivating a Reserved or In use vehicle | spec (FR-003) | PO |
| Q7 | Retiring a Reserved vehicle; retiring with future bookings | spec (FR-006) | PO |
| Q8 | Active flag of a retired vehicle | implementation | PO with WW-90 owner |
| Q9 | "Retired is final" versus the existing silent no-op | implementation | Team (PO confirms the reading) |
| Q10 | Repeated activate/deactivate | non-blocking | Team |
| Q11 | History details: system actor, first entry, backfill, allocation, readers | implementation (AC5, WW-90) | Team with WW-90 owner; PO for readers |
| Q12 | Are operator screens in scope? | implementation (UI tasks only) | PO / team |
| Q13 | How the withdrawn signal crosses to booking, and its reliability | implementation | Engineering, with WW-30 and WW-28 owners |
| Q14 | Timing of reassignment after a blocking fault during a trip (D-04) | non-blocking for WW-91 | PO (PR #80 review point 4) |
| Q15 | Who is an "operator"; what AC6 "other organizations" means for operators | non-blocking (recommendation available) | PO |

**Status after the 2026-12-07 review** (details in each Outcome block):

| # | Outcome | Provenance | Still blocking? |
| --- | --- | --- | --- |
| Q1 | Reassignment in booking; WW-91 owns behaviour and tests | Reviewer decision + Developer contract with WW-30 (Afonso) | Yes, AC3 implementation |
| Q2 | D-17 decided | PO decision (WW-107, PR #80 not merged yet) | No; Jira sync pending |
| Q3 | P3/A keep + warning + retry at start | Pending PO approval (XD-11) | AC3 part 2 acceptance only |
| Q4 | Warning on the booking in My Bookings | Pending PO approval + Developer contract with WW-30 | AC3 part 2 acceptance only |
| Q5 | Confirmed, not started, not expired, open windows included | Reviewer decision (P2/A) | No |
| Q6 | In use refused (P1/B); Reserved allowed (P2/A) | Reviewer decision | No |
| Q7 | Retire from Available/Maintenance only; reassign on retire | Official requirement + Pending PO approval (XD-11, XD-12) | No |
| Q8 | RETIRED + active=false atomically | Reviewer decision | No |
| Q9 | Explicit ops refused; telemetry no-op kept | Reviewer decision | No |
| Q10 | Idempotent repeats | Reviewer decision | No |
| Q11 | History fields, REGISTER/BASELINE | Reviewer decision; Developer contracts with WW-13, WW-90, WW-105 | WW-90 integration only |
| Q12 | Extend PR #79 page | Reviewer decision | UI tasks, until PR #79 merges |
| Q13 | After-commit event + persistent recovery | Engineering recommendation; Developer contract with WW-30 | AC3 implementation |
| Q14 | Open, not WW-91's | PO (PR #80) | No |
| Q15 | FLEET_MANAGER only | Reviewer decision (XD-15) | No |

*Coordinator correction (2026-12-07):* Q1 placement is a Developer contract with WW-30 (no PO approval). Q5, Q6 (P1/B, P2/A: Reviewer decision, listed for PO confirmation (WW-153)), Q8–Q12 and Q15 are Reviewer decisions; some Outcome blocks below said "pending PO approval" and carry a dated correction. Only P3/A (with its window-open behaviours), P4/A and the XD-12 deallocation proposal are Pending PO approval.

Cross-cutting IDs used: XD-02, XD-09, XD-10, XD-11, XD-12, XD-13, XD-14, XD-15, XD-16, XD-17, XD-20.

---

## Q1 Who builds the booking.api reassignment

**Context and source.**
- Jira WW-91 scope note: "the reassignment built here is exposed in `booking.api` and reused by WW-28 and WW-32".
- Jira WW-91 says: "The booking module (WW-30) belongs to Afonso: agree the `booking.api` reassignment operation with him first."
- The shared ownership matrix makes WW-30 the owner of `booking.api`; WW-91 only proposes.
- WW-116 says reassignment "comes later through booking.api (WW-91)".

**Why it matters.** AC3 cannot be implemented or tested end to end without it. WW-28 and WW-32 are blocked by it too (Jira links "WW-91 blocks WW-28, WW-32").

**Alternatives.**
1. **WW-91 builds it inside the booking module, following WW-30's conventions.** Matches the Jira text.
   - Cost: a second person writes in Afonso's module while WW-30 is still being built, with a risk of conflicting migrations and transaction code.
   - WW-91 must wait for WW-30's booking schema anyway.
2. **WW-30 (or a follow-up booking story) builds it; WW-91 builds only the fleet side** (operations, history, withdrawn signal) and the integration test once both exist.
   - Cleaner ownership: the person who owns quota and overlap locking also owns the swap that must respect them (BR1/BR2/BR20, ADR 0003).
   - Cost: the Jira scope of WW-91 and WW-30 changes, and someone must re-plan the estimate.
3. **Pair on it:** WW-91 writes the proposed contract and the acceptance tests; WW-30's owner implements and reviews.

**Recommendation (proposal).** Option 2 or 3. The reassignment is a booking transaction (lock, overlap, quota, ranking), and ADR 0003 puts its correctness in one place. WW-91 keeps the fleet side, the signal and the end-to-end test. The contract draft in [contracts/booking-api-reassignment.PROPOSED.md](contracts/booking-api-reassignment.PROPOSED.md) is written so that either option can use it.

**Blocking:** implementation of AC3. **Who decides:** the team, with Afonso.

**Outcome (2026-12-07).**
- **Decision:** the reassignment lives in the booking module as one operation reused by WW-91, WW-28 and WW-32. WW-91 keeps functional responsibility (behaviour, acceptance tests, end-to-end test); the implementation inside booking is coordinated with Afonso as WW-30 developer. Fleet → Booking only through `VehicleWithdrawn` after commit, with persistent recovery; the vehicle lock is never held while locking bookings.
- **Provenance (placement in booking, WW-91 functional ownership):** Reviewer decision (report §5 C4; XD-11).
- **Provenance (who writes which part, C4 shape):** Developer contract with WW-30 (Afonso, developer role). XD-17 for locks.
- **Evidence:** Table 4.4; ADR 0003; review report §4–§5; register XD-11.
- **Status:** Decided by reviewer, pending PO approval (placement); Open, **blocking AC3 implementation**, owner Afonso (WW-30 developer) with the WW-91 author (contract). No WW-30 branch exists on `origin` (checked 2026-12-07), so C4 has not been validated against booking code.
- **Coordinator correction (2026-12-07, after independent review).** Placement of the reassignment code is a **Developer contract with WW-30**, not a PO question; it needs no PO approval. Still open and blocking AC3 implementation until agreed with Afonso as WW-30 developer.


## Q2 Is D-17 "equivalent vehicle" decided?

**Context and source.**
- WW-91 Jira, *Open decisions*: "D-17 what counts as an equivalent vehicle (WW-107)" (Jira updated 2026-11-29).
- The PO's WW-107 comment of 2026-12-01 says D-12, D-13, D-15 and D-17 "are decided and need no new validation" (tier b).
- PR #80 records D-17 only as "Previously answered" and does not restate it.
- The text survives only in an earlier version of the WW-107 description: "same organization, hub and type, allowed for the department, active and not in maintenance; ranked as in BR20."

**Why it matters.** It defines which vehicle a booking moves to (AC3 / FR-004), and it is the core of contract C4.

**Alternatives.**
1. **Confirm the earlier text as the decision** and copy it into the decision record (PR #80) and into WW-91's Jira.
2. **Confirm with changes.** For example, does "active and not in maintenance" also exclude Reserved or In use vehicles whose interval is free? Is battery deliberately left out, since BR4 checks it only at start?
3. **Leave it open:** AC3 stays blocked.

**Recommendation (proposal).** Option 1, plus one clarifying sentence:
- "free for the booking's whole interval including the turnaround buffer (BR1/BR22)" is already implied by BR20 assignment;
- battery is not part of equivalence (BR4: checked at start).

Also ask the PO to update the WW-91 Jira text so it no longer lists D-17 as open.

**Blocking:** implementation of AC3, until confirmed. The two refinements (free interval, battery) are non-blocking. The spec already uses D-17 as tier (b). **Who decides:** PO.

**Outcome (2026-12-07).**
- **Decision:** D-17 is decided: "same organization, hub and type, allowed for the department, active and not in maintenance; ranked as in BR20". Refinements: the candidate must be free for the whole interval including the turnaround buffer (BR1/BR22, already implied); no minimum battery for future bookings (BR4 checks it at start; D-02 at start); "hub" means currently at the hub (P5/A).
- **Provenance:** PO decision recorded in WW-107, PR #80 not merged yet (D-17, confirmed by the PO comment of 2026-12-01). Refinements: Reviewer decision (battery, P5/A).
- **Evidence:** earlier WW-107 description; PO comment 2026-12-01; `product-decisions-i4.md` line 23; review report §1.
- **Status:** Resolved by source. The redundant blocker is removed. External sync: WW-91 Jira still lists D-12 and D-17 as open; the PO is asked to update it (we never edit Jira). Not blocking.


## Q3 Booking with no equivalent vehicle: what happens to it

**Context and source.** Jira AC3 and ADR 0013 say only that "the user is notified in the app only if none is available". Nothing says whether the booking:
- stays on the inactive vehicle;
- is cancelled;
- or waits for a later swap.

BR20 allows swaps "until the trip starts". D-10 (tier b) cancels bookings free with quota released, but for account deactivation, a different case.

**Why it matters.** It decides the booking state after a failed move, quota usage (BR2), what the user sees, and the contract C4 outcome.

**Alternatives.**
1. **Keep the booking on the inactive vehicle and notify.**
   - The user can cancel for free (BR9).
   - A later activation, or a later swap at start (WW-87, BR20), may still save it.
   - Risk: a booking that can never start, since inactive vehicles are never offered and WW-87 would try a swap at start and refuse if none.
2. **Cancel automatically (free, quota released) and notify.**
   - Clear outcome.
   - Risk: loses the booking even if the vehicle is reactivated before the start.
3. **Keep and retry.** Keep it, notify, and retry the swap until the start, for example when the vehicle is reactivated or another vehicle frees up.
   - Best for users.
   - Cost: needs a scheduled job and more states.

**Recommendation (proposal).** Option 1. It needs no new booking state, the user keeps control (free cancellation), and WW-87 already swaps or refuses at start (D-02 tier b, BR20). This is a product decision.

**Blocking:** the spec (AC3). **Who decides:** PO.

**Outcome (2026-12-07).**
- **Decision (P3/A):** the booking stays Confirmed on the withdrawn vehicle with its id, interval, department and quota usage; a persistent warning is shown with it in My Bookings; the swap is retried at trip start (WW-87). If still no swap at start, the start is refused and the booking is released at the no-show deadline with no fee (BR21). The user can cancel free of charge before (BR9). Same policy for retirement.
- **Provenance:** Reviewer decision → **Pending PO approval** (extends D-17). XD-11.
- **Evidence:** review report §2, §4; BR9, BR20, BR21.
- **Status:** Decided by reviewer, pending PO approval. Not blocking the fleet side; blocks marking AC3 part 2 as accepted.
- **Question for the PO:** "When a vehicle is deactivated or retired and no equivalent vehicle exists, may the booking stay confirmed with a warning and a new attempt at trip start?" Example: Marta booked a van for Friday 10:00–12:00 at Hub Norte. On Wednesday her van is deactivated; the only other van of Hub Norte is in Maintenance, so there is no candidate. Marta's booking stays confirmed and she sees "Your vehicle was withdrawn; we will try to find another before your trip" in My Bookings. On Thursday the other van is repaired and free on Friday 10:00–12:00, so at the window opening on Friday the swap succeeds and the warning disappears. If it were still in Maintenance, her start would be refused and the booking released at 10:15 without a fee.
  - *Corrected example (2026-12-07, coordinator): read "van" as a cargo bike (CARGO_BIKE); the catalogue has only ELECTRIC_BIKE and CARGO_BIKE. Use this wording with the PO.*


## Q4 The in-app notice: channel, storage and owner

**Context and source.** "The user is notified in the app" (Jira AC3, ADR 0013).
- **Code:** no notification mechanism exists. A search of `app/` for "notif" on `main` (2026-12-07) found nothing.
- **Docs:** ADR 0012 and ADR 0017 say only that user warnings are "shown in the app" and that push/e-mail are extensions. Product specification line 72 adds that "until notifications exist, user warnings (BR13) are shown in the app".

No source defines where the notice appears, whether it persists, whether it is marked read, or which module owns it.

**Why it matters.** AC3 part 2 and SC-006 cannot be tested without a defined observable outcome. WW-32 has the same need ("its owner is told in the app"), and so does WW-87/WW-88 for BR13 warnings.

**Alternatives.**
1. **The booking itself carries the notice** (for example a "needs attention: vehicle withdrawn, no replacement" flag shown in "my bookings", WW-30/WW-31).
   - Smallest change. Owned by booking. No new module.
2. **A small in-app notice store** (per user, with read status), owned by a module to agree, shown as a list or banner.
   - Reusable for WW-32 and the BR13 warnings.
   - Cost: a new table, endpoint and UI.
3. **A transient message only at the next sign-in.**
   - Easy to miss. Hard to test.

**Recommendation (proposal).** Option 1 for I4, since the notice is about a booking and is shown with the booking. Revisit option 2 if WW-32 or BR13 need a shared store. Who builds it follows Q1.

**Blocking:** the spec (AC3 part 2). **Who decides:** PO (what the user sees); team (owner module).

**Outcome (2026-12-07).**
- **Decision:** option 1. The warning is carried by the booking and shown in My Bookings; no notification module. "No candidate" and a technical failure are distinct: a technical failure never produces the warning, the booking stays unhandled for recovery. A reactivation of the original vehicle makes the warning stale: the warning should be derived from current state (booking still on a non-offerable vehicle), not stored as a permanent message.
- **Provenance (what the user sees):** Pending PO approval (part of P3/A, XD-11).
- **Provenance (storage and ownership):** Developer contract with WW-30 (Afonso, developer role).
- **Evidence:** review report §4; ADR 0013; ADR 0017.
- **Status:** Decided by reviewer, pending PO approval; Open (developer contract, not blocking the fleet side, owner Afonso as WW-30 developer).
- **Coordinator correction (2026-12-07, after independent review).** No stored warning. The warning is derived from current state when My Bookings is read: a Confirmed, not-started booking whose vehicle is inactive or retired and not yet swapped. What the user sees stays part of P3/A (Pending PO approval); how booking derives it is a Developer contract with WW-30. See N1.


## Q5 Which bookings are "future"

**Context and source.**
- §3.3.1: "deactivation reassigns future bookings".
- D-15 (tier b): "a booked trip can start from the booking start until start + 15 min (no-show); no early start. The vehicle becomes reserved when this window opens."
- BR20: a swap is allowed "until the trip starts".

**Why it matters.**
- It defines the set of bookings to move.
- It decides the boundary test (a booking starting exactly now).
- It decides whether a vehicle in Reserved also has a booking to move.

**Alternatives.**
1. **Bookings in Confirmed status whose trip has not started**, including those whose window is open. Consistent with BR20 "until the trip starts".
2. **Only bookings with start strictly after the deactivation time.** Simpler, but a booking in its open window stays on an inactive vehicle.

**Recommendation (proposal).** Option 1, consistent with BR20.

**Blocking:** the spec (AC3). **Who decides:** PO.

**Outcome (2026-12-07).**
- **Decision (P2/A):** bookings in scope are Confirmed, trip not started and not expired, including those whose start window is already open. Expiry = start deadline min(start + no-show, end) (XD-09). A booking starting exactly now is in scope.
- **Provenance:** Reviewer decision (P2/A); D-15 is a PO decision recorded in WW-107, PR #80 not merged yet; deadline from XD-09 (reviewer decision, WW-87 contract).
- **Evidence:** BR20 "until the trip starts"; D-15; review report §2, §4.
- **Status:** Decided by reviewer, pending PO approval (non-blocking).
- **Coordinator correction (2026-12-07, after independent review).** Provenance: **Reviewer decision, listed for PO confirmation (WW-153)** (P2/A), not pending PO approval. Status: Decided by reviewer (non-blocking).


## Q6 Deactivating a Reserved or In use vehicle

**Context and source.**
- ADR 0013: deactivation is a flag, never Maintenance.
- Jira and Figure 3.3 say nothing about deactivating a vehicle in Reserved or In use.
- Setting Reserved and In use is WW-87.

**Why it matters.** It decides FR-003's guard, and whether WW-91 must undo Reserved. Undoing Reserved is WW-87's transition.

**Alternatives.**
1. **Allow in any non-retired state.**
   - The flag changes; the state does not.
   - A Reserved vehicle's booking is moved (per Q5). Who returns the vehicle to Available then is WW-87's no-show/cancel edge.
   - An In use trip continues; the vehicle is simply not offered after return.
2. **Allow only in Available and Maintenance.** Refuse Reserved and In use with the current state; the operator retries later.
3. **Allow in Reserved but refuse in In use.**

**Recommendation (proposal).** Option 1. It matches "flag independent of state", needs no new transitions and keeps WW-87's edges untouched. PO to confirm that an In use trip is never interrupted by deactivation.

**Blocking:** the spec (FR-003). **Who decides:** PO.

**Outcome (2026-12-07).**
- **Decision:** In use → refused with the current state, nothing scheduled, the trip is never interrupted (P1/B). Reserved → allowed; its open-window booking is reassigned while the trip has not started (P2/A). Available and Maintenance → allowed.
- **Provenance:** Reviewer decision (P1/B, P2/A), XD-11.
- **Evidence:** review report §2–§3.
- **Status:** Decided by reviewer, pending PO approval (non-blocking). Note: this differs from this question's original recommendation (option 1 allowed In use).
- **Coordinator correction (2026-12-07, after independent review).** Provenance: **Reviewer decision, listed for PO confirmation (WW-153)** (P2/A, P1/B), not pending PO approval. Status: Decided by reviewer (non-blocking).


## Q7 Retiring a Reserved vehicle; retiring with future bookings

**Context and source.**
- Both Figure 3.3 versions (main and PR #80) allow `Available → Retired` and `Maintenance → Retired` only.
- Jira AC4 forbids only "in use".
- The Jira intro says "Withdrawing a vehicle moves its future bookings to an equivalent vehicle". "Withdrawing" may cover retirement.
- §3.3.1 and AC3 name only deactivation.

**Why it matters.** It decides the retire guard and whether retire emits the withdrawn signal.

**Alternatives.**
1. **Follow the diagram.** Retire only from Available or Maintenance (Reserved and In use refused with the current state). Future bookings are moved as for deactivation.
2. **Follow AC4 literally.** Retire from any state except In use, and move future bookings.
3. **Retire only when no future booking exists.** Otherwise refuse, and the operator deactivates first.

**Recommendation (proposal).** Option 1. The diagram is the approved state machine. Moving bookings on retire follows from "withdrawing" and avoids bookings on a vehicle that never returns.

**Blocking:** the spec (FR-006). **Who decides:** PO.

**Outcome (2026-12-07).**
- **Decision:** retire only from Available or Maintenance; Reserved and In use are refused with the current state (option 1). Bookings not yet started on a retired vehicle are reassigned like deactivation; with no candidate, P3/A applies. Retirement does not deallocate the vehicle nor clear its `currentHub` until the PO decides XD-12.
- **Provenance:** guard: Official requirement (Figure 3.3, AC4). Reassignment on retirement: Official requirement (Jira intro "withdrawing") plus P3/A extension → **Pending PO approval** (XD-11). Deallocation: **Pending PO approval** (XD-12).
- **Evidence:** both Figure 3.3 versions; review report §2–§3; register XD-12.
- **Status:** Resolved by source (guard, reassignment on retirement); Decided by reviewer, pending PO approval (P3/A on retirement; XD-12). Not blocking the fleet side.


## Q8 Active flag of a retired vehicle

**Context and source.** ADR 0013 KPIs divide by "time active". A retired vehicle that stays `active=true` would still count as active time.

**Alternatives.**
1. Retire also sets `active=false`.
2. Retire leaves the flag; KPIs exclude Retired explicitly (WW-90 rule).

**Recommendation (proposal).** Option 1. It keeps one meaning of "active time" and needs no extra rule in WW-90. It records two changes (state and flag) in one history entry.

**Blocking:** implementation. **Who decides:** PO with the WW-90 owner.

**Outcome (2026-12-07).**
- **Decision:** option 1. Retire sets RETIRED and `active=false` in one atomic change with one history entry. Side effect: a retired vehicle is never a reassignment candidate (D-17 "active").
- **Provenance:** Reviewer decision (XD-12 fixes "nothing else" until the PO decides on deallocation).
- **Evidence:** review report §3; ADR 0013 KPIs over active time.
- **Status:** Decided by reviewer, pending PO approval (non-blocking).
- **Coordinator correction (2026-12-07, after independent review).** Provenance per the register: **Reviewer decision**, not pending PO approval. Status: Decided by reviewer (non-blocking).


## Q9 "Retired is final" versus the existing silent no-op

**Context and source.**
- Jira AC4: "any later change is refused, and the error shows the current state".
- `Vehicle.markUnderMaintenance()` returns the vehicle unchanged for RETIRED (`app/backend/src/main/java/pt/ua/workwheels/fleet/domain/Vehicle.java:114-121`).
- The `FleetApi` contract documents "no-op for MAINTENANCE and RETIRED" (`fleet/api/FleetApi.java`).
- PR #84 keeps this pattern (`markUnderMaintenanceUnlessInUse`) and refuses tickets for retired vehicles (`maintenance/domain/VehicleRetiredException`, "Decision D4").

**Alternatives.**
1. **User operations refuse; system paths stay idempotent no-ops.** Nothing changes, so nothing is "refused", and telemetry is not made to fail on old messages.
2. **Every path throws for RETIRED.** Telemetry and maintenance callers must handle a new exception.

**Recommendation (proposal).** Option 1, and document it in `FleetApi`. The AC's observable meaning (the retired vehicle never changes) holds.

**Blocking:** implementation. **Who decides:** team; PO confirms the reading.

**Outcome (2026-12-07).**
- **Decision:** option 1. Explicit operations on a Retired vehicle are refused with the current state; old telemetry messages that would change nothing may still be ignored silently. Document it in the `FleetApi` javadoc at implementation.
- **Provenance:** Reviewer decision.
- **Evidence:** review report §3; `Vehicle.java:114-121`; PR #84 Decision D4.
- **Status:** Decided by reviewer, pending PO approval (non-blocking).
- **Coordinator correction (2026-12-07, after independent review).** Provenance per the register: **Reviewer decision**, not pending PO approval. Status: Decided by reviewer (non-blocking).


## Q10 Repeated activate or deactivate

No source. **Alternatives:**
1. **Idempotent success:** 200, no history entry.
2. **Refusal:** 409 with the current state.

**Recommendation (proposal).** Option 1. Safe to retry, and SC-003 stays exact (no entry without a change). **Non-blocking. Who decides:** team.

**Outcome (2026-12-07).**
- **Decision:** option 1. Repeated activate/deactivate with a valid version → 200 with the current vehicle, no history entry, no signal, version unchanged. A stale version is still `409 VEHICLE_VERSION_CONFLICT`. A Retired vehicle is always refused, even when the flag already matches.
- **Provenance:** Reviewer decision; XD-14 (idempotent repeat → 200).
- **Evidence:** review report §3.
- **Status:** Decided by reviewer, pending PO approval (non-blocking).
- **Coordinator correction (2026-12-07, after independent review).** Provenance per the register: **Reviewer decision**, not pending PO approval. Status: Decided by reviewer (non-blocking).


## Q11 History details

**Context.** AC5: "every state or active change is recorded with time and user". WW-90 needs active-time denominators.

**Open points.**
- **(a) Actor for automated changes:** telemetry, WW-87 scheduled no-show, maintenance. Proposal: an explicit `SYSTEM` actor kind plus the cause; never a fake user.
- **(b) First entry at registration** (inactive, Available), so a vehicle's time can be measured from its creation. Proposal: yes.
- **(c) Backfill for vehicles that exist before the migration.** Proposal: one baseline entry per existing vehicle, actor `SYSTEM`, cause `BASELINE`, time of migration. It is labelled as a baseline, not a real change. The alternative is no backfill, with WW-90 starting at first change.
- **(d) Allocation changes (WW-13).** These are not in AC5. They matter if KPIs are per client and a vehicle moves between organizations. Proposal: store the organization at the time of each entry, and leave allocation history to WW-13/WW-90.
- **(f) Seed vehicles.** The WW-105 seed creates active demo vehicles, possibly before WW-91 lands. They must be activated through the same history path, or get BASELINE rows; otherwise AC5 and WW-90's active time fail for them.
- **(e) Who may read the history** (only `fleet.api` for WW-90, or also an operator or client manager screen). Proposal: `fleet.api` only in this story.

**Blocking:** implementation of AC5 and the WW-90 contract. **Who decides:** team with the WW-90 owner; PO for (e).

**Outcome (2026-12-07).**
- **Decision:**
  - (a) explicit `SYSTEM` actor plus a cause; OIDC subject only for USER;
  - (b) a REGISTER entry at registration;
  - (c) one BASELINE entry per pre-existing vehicle, no invented earlier history;
  - (d) organization stored per entry; allocation history for per-organization KPIs is coordinated with WW-13 and WW-90;
  - (e) readers: `fleet.api` only in this story;
  - (f) seed vehicles get history through the same path or BASELINE rows;
  - ordering by the vehicle version after the change; REGISTER/BASELINE counted apart from transitions in SC-003; C3 supports half-open periods and the last known entry before a period.
- **Provenance:** (a)–(c) and ordering: Reviewer decision. (d): Developer contract with WW-13 and WW-90. (e): Engineering recommendation. (f): Developer contract with WW-105.
- **Evidence:** review report §6; ADR 0013.
- **Status:** Decided by reviewer, pending PO approval ((a)–(c), ordering); Engineering decision ((e)); Open, blocking the WW-90 integration only, owners WW-90/WW-13 ((d)) and WW-105 ((f)).
- **Coordinator correction (2026-12-07, after independent review).** (a)–(c) and ordering are **Reviewer decisions**, not pending PO approval. The rest of the status is unchanged.


## Q12 Are operator screens in scope?

**Context.** Jira ACs describe behaviour, not screens.
- PR #79 (WW-25, open) adds `app/frontend/src/pages/Vehicles.tsx`. It shows "Offered to clients" (the active flag) and hides Edit for retired vehicles.
- PR #79 tells users "New vehicles are available but not offered to clients until they are activated", so there is an implied expectation of an activation control.

**Alternatives.**
1. **Backend only.** Operators use the API until a later story.
2. **Add Activate / Deactivate / Retire actions on PR #79's Vehicles page.** Playwright + axe needed; blocked until PR #79 merges.

**Recommendation (proposal).** Option 2, after PR #79 merges. Without it, N8 is not usable by Inês in the demo.

**Blocking:** UI tasks only. **Who decides:** PO / team.

**Outcome (2026-12-07).**
- **Decision:** option 2. Extend PR #79's Vehicles page (no separate page): "Offered to clients" becomes "Activation status", separate from the operational state column; per-state actions; confirmation for retire; conflict messages with the current state.
- **Provenance:** Reviewer decision.
- **Evidence:** review report §7.
- **Status:** Decided by reviewer, pending PO approval. UI tasks blocked until PR #79 merges (still open on 2026-12-07).
- **Coordinator correction (2026-12-07, after independent review).** Provenance per the register: **Reviewer decision**, not pending PO approval. UI tasks remain blocked until PR #79 merges.


## Q13 How the withdrawn signal crosses to booking, and its reliability

**Context.**
- Spec Table 4.4: fleet may depend only on organization; booking depends on fleet. Telemetry depends only on fleet.
- Jira Design: "Use a domain event, or let the application service call `booking.api`".
- A call from `fleet.application` to `booking.api` would reverse the allowed direction.
- `ArchitectureTest` has no rule yet that forbids fleet → booking.

**Alternatives.**
1. **Event type in `fleet.api`, published by fleet after commit, handled by a booking listener** that calls its own reassignment.
   - Respects Table 4.4.
   - Also serves WW-28: telemetry → fleet → event → booking, because telemetry may not call booking.
   - Risk: an in-memory after-commit event is lost if the process stops between commit and handling.
2. **Option 1 plus a recovery sweep.** Booking periodically (or at start-up) reassigns Confirmed bookings on inactive, retired or maintenance vehicles. The handler is idempotent, so a duplicate does no harm.
3. **Transactional outbox table in fleet, polled by booking.** Most robust, but more code.
4. **An orchestrating application service outside fleet** (for example in booking or a web adapter) that calls fleet, then booking.api. It works for the operator path but not for telemetry paths.

**Recommendation (proposal).** Option 2. Add an ArchUnit rule "fleet must not depend on booking, maintenance, billing, reporting or telemetry".

**Blocking:** implementation. **Who decides:** engineering, with the WW-30 and WW-28 owners.

**Outcome (2026-12-07).**
- **Decision:** option 1 with persistent recovery. Fleet publishes `VehicleWithdrawn` after commit (tx 1 locks the vehicle only). Booking handles it in its own transaction (tx 2: booking → vehicles in ascending id, XD-17), binding the event's organization before the transaction starts (XD-16). Recovery: a booking-side sweep finds Confirmed, not-started bookings on vehicles that are not offerable and not yet handled, so the persisted vehicle state is the durable record; no outbox table and no Kafka unless the WW-30 owner prefers an outbox. The handler re-checks under lock, so duplicate or stale events are no-ops. Add the ArchUnit rule "fleet must not depend on booking, maintenance, billing, reporting or telemetry".
- **Provenance (mechanism):** Engineering recommendation (XD-11, XD-17).
- **Provenance (booking handler and sweep):** Developer contract with WW-30 (Afonso, developer role) and WW-28.
- **Evidence:** Table 4.4; review report §5.
- **Status:** Engineering decision (mechanism); Open, blocking AC3 implementation only, owner Afonso as WW-30 developer (booking-side contract).


## Q14 Timing of reassignment after a blocking fault during a trip (mention only)

D-04 (tier b) says the trip continues and future bookings are reassigned "where possible" after the return. The user's PR #80 review (2026-12-07, point 4) leaves open *when* reassignment happens: at the fault, or at the return. This belongs to WW-28/WW-32. WW-91's contract only needs a trigger with a reason, which either timing can use. **Non-blocking for WW-91. Who decides:** PO, in PR #80.

**Outcome (2026-12-07).**
- **Decision:** none for WW-91. D-04 is included in the state machine (trip continues; Maintenance after the return; trip start only after deposit acceptance per D-16). The timing of reassignment after a fault during a trip stays with WW-28/WW-32.
- **Provenance:** PO decision recorded in WW-107, PR #80 not merged yet (D-04, D-16); timing open.
- **Status:** Open, non-blocking for WW-91; owner PO (PR #80 review point 4) with WW-28/WW-32.


## Q15 Who is an "operator", and AC6 for operators

**Context.**
- Roles: ADMIN, FLEET_MANAGER, CLIENT_MANAGER, EMPLOYEE, TECHNICIAN (`organization/api/Role.java`).
- ADMIN "grants no business permissions by itself".
- FLEET_MANAGER and TECHNICIAN both get cross-organization scope (`iam/TenantContextFilter.java:37-38`, V7 policy).
- So for an operator, every organization's vehicles are reachable by design. AC6's "other organizations' vehicles can't be reached" can only apply to organization-scoped users.

**Recommendation (proposal).**
- Lifecycle operations for FLEET_MANAGER only.
- 403 for every other role, including TECHNICIAN and ADMIN.
- Read AC6 part 2 as: a client-scoped user gets "not found" for other organizations' vehicles and history, and never changes them.

**Non-blocking** (the tests can be written to this reading). **Who decides:** PO confirms.

**Outcome (2026-12-07).**
- **Decision:** lifecycle operations for `FLEET_MANAGER` only; 403 for every other role including ADMIN and TECHNICIAN. AC6 part 2 read as: organization-scoped users get 404 on organization-scoped reads of another organization's vehicles and no rows of its history; reassignment stays within the booking's organization.
- **Provenance:** Reviewer decision (XD-15; ADMIN has no business permissions); HTTP mapping XD-14.
- **Evidence:** review report §7; `TenantContextFilter.java:37-38`.
- **Status:** Decided by reviewer, pending PO approval (non-blocking).
- **Coordinator correction (2026-12-07, after independent review).** Provenance per the register: **Reviewer decision**, not pending PO approval. Status: Decided by reviewer (non-blocking).


---

## Inconsistencies found (reported, not resolved)

1. **D-12 and D-17 status.** WW-91 Jira (updated 2026-11-29) lists D-12 and D-17 as open. The PO's WW-107 comment of 2026-12-01 says they are decided. PR #80 records them only as "previously answered".
   *Outcome (2026-12-07):* resolved by source. The PO's WW-107 comment of 2026-12-01 confirms D-12, D-13, D-15 and D-17 as decided; redundant blockers removed from the spec. The WW-91 Jira text still needs a sync by the PO (not edited by us).
2. **D-12 has three different meanings:**
   - WW-91 Jira: "vehicle-contract hypotheses (moving existing vehicles to inactive)".
   - Earlier WW-107 description: "unknown fault codes block the vehicle; confirm H1–H15 during WW-25 acceptance".
   - On main, H1–H15 and the V5 inactive migration are already approved (2026-11-27: `doc/content/requirements/po-divergences.md:7`, `doc/content/qa/ww-25-acceptance.md:42`, `vehicle-contract.md:66`). ADR 0013 records the unknown-code table as approved 2026-11-27.

   For WW-91 the V5 point is therefore settled on main (tier a).

   *Outcome (2026-12-07):* resolved by source (D-12: H1–H15 approved, new and pre-V5 vehicles start inactive, unknown fault codes block, V5 not repeated). Official requirement on main and PO decision confirmed 2026-12-01.
3. **Figure 3.3, main vs PR #80:**
   - Main has `InUse → Maintenance : blocking fault reported or detected during use`. PR #80 replaces it with `InUse → InUse` (trip continues) and `InUse → Maintenance` after return (D-04, tier b).
   - Main's first edge "register (inactive) and activate" reads as if activation were part of entering Available. §3.3.1 says activation is not a state transition.
   - Neither diagram shows retire from Reserved (see Q7).

   *Outcome (2026-12-07):* the PR #80 diagram (D-04, D-05, D-16) is the working version for this spec; retire from Reserved is refused (Q7).
4. **AC4 "any later change is refused" vs code.** `Vehicle.markUnderMaintenance` and `FleetApi` treat RETIRED as a silent no-op. PR #84 continues this (Q9).
   *Outcome (2026-12-07):* Q9 option 1 (Reviewer decision).
5. **Jira test note "state-transition tests for every valid and invalid edge in Figure 3.3".** Most edges are owned by other stories: WW-87 (Reserved/In use), WW-28/WW-32 (Maintenance), WW-35 (restore). This spec tests only the edges and flag changes WW-91 implements, and lists the others under their owners.
   *Outcome (2026-12-07):* kept as stated: WW-91 tests its own edges and flag changes and checks that other stories' changes are recorded.
6. **Umbrella Xray Test WW-98** ("Independent active flag, equivalent reassignment, retired terminal"):
   - It covers no history (AC5) and no authorization or tenant isolation (AC6).
   - It does not separate "activation doesn't clear a blocking condition" (AC2) or "in use can't be retired" (AC4 part 1).
   - Its "equivalent reassignment" case runs largely in booking (WW-30).

   *Outcome (2026-12-07):* WW-98 is to be split per criterion, including AC5 and AC6, in coordination with QA (review report §9). AC3 is not marked done without reassignment tested with the real booking module.
7. **Jira design text "let the application service call `booking.api`"** contradicts Spec Table 4.4 if that service is in fleet (Q13).
   *Outcome (2026-12-07):* resolved by Q13 (signal after commit; fleet never calls booking).
8. **Jira intro "Withdrawing a vehicle moves its future bookings"** is broader than AC3 and §3.3.1, which name deactivation only (Q7).
   *Outcome (2026-12-07):* retirement reassigns too (Q7); the no-candidate policy on retirement is Pending PO approval (XD-11).
9. **AC6 "other organizations' vehicles can't be reached"** vs operator cross-organization scope by design (Q15).
   *Outcome (2026-12-07):* resolved by Q15 / XD-15.
10. **Shared brief says PR #84 "adds `fleet.api.FleetApi`".** `FleetApi` already exists on main (`fleet/api/FleetApi.java`). PR #84 extends it with `findById`, `VehicleSnapshot`, `markUnderMaintenanceUnlessInUse` and `VehicleBusyException`.
11. **WW-91 Jira "Development" panel** shows one open pull request (cached, marked stale). No open PR uses a `WW-91` branch (`gh pr list`, 2026-12-07). It is probably a PR that mentions WW-91 in its text. Not verified further.

## Cross-story review (2026-12-07)

Recorded after all nine I4 specs were drafted. These are coherence notes. None is a decision; each needs review with the stories named.

- C7: **Requests to the booking owner (WW-30/WW-31/WW-87, another developer), to agree as one package:**
  - `reassignFutureBookings(vehicleId, reason, requestedAt)` (WW-91 C4);
  - cancel a person's future bookings free of charge with quota released, plus a `FOR SHARE` on the account row in booking and trip start (WW-86);
  - simultaneous use per department with the same predicate as quota enforcement (WW-24 Q9);
  - booking stores `department_id` at acceptance and never changes it, and reads membership `FOR SHARE` (WW-22, BR19);
  - which rule values a booking snapshots and when (WW-23 RQ-10);
  - booking calls `UseRulesApi.lockQuota` (WW-23);
  - trip start calls `VehicleHubs.leaveHub` (WW-105, D-05).
- C10: **`fleet.api` is extended by four drafts and PR #84:**
  - WW-105 `VehicleHubs`;
  - WW-13 `allocateUnallocated`;
  - WW-33 `relocate`;
  - WW-91 `VehicleWithdrawn` event and history query;
  - PR #84 (WW-116) `FleetApi` changes and Flyway V9.
  Merge order and Flyway numbers are set at merge time; rebase each branch on the previous one.
- C13: **Seed transition.** WW-105's seed change (real hubs, placed and active vehicles) breaks databases already seeded by WW-77, because the loader refuses changed vehicle attributes (WW-105 RQ-10). WW-91's history needs a first entry for seeded vehicles (WW-91 Q11).
- *Outcome (2026-12-07) for this section:* C7's WW-91 item is now the C4 developer contract (XD-11) and the lock order of XD-17; C10's merge order follows XD-20 (migrations named by purpose, next free number at rebase); C13 is the WW-105 developer contract in Q11 (f).

## Differences between the review report and the cross-cutting register (2026-12-07)

The register wins for cross-cutting items. Differences found while consolidating:

1. **Reassignment owner wording.** Report §5 says WW-91 keeps functional responsibility and coordinates the implementation with Afonso; the register (XD-11) says only "one reassignment operation in `booking`". Compatible: the spec keeps both (WW-91 owns behaviour and tests; implementation is a developer contract).
2. **Retirement.** Report §3 says retirement sets RETIRED + active=false; the register (XD-12) adds that nothing else happens until the PO decides on deallocation. The spec follows XD-12 and does not assert deallocation.
3. **Open-window swap.** Report §4 asks for consistent Reserved/Available states of both vehicles when an open-window booking is reassigned. The register (XD-11, XD-17) does not say who performs these transitions. The spec records them as WW-87 transitions reached through `fleet.api` inside the booking transaction (booking → vehicles in ascending id), a developer contract with WW-30 and WW-87. **Escalated to the coordinator** as a register gap.
4. **Recovery mechanism.** Report §5 asks for "persistent recovery proportional to the project"; the register says "persistent, idempotent recovery (no Kafka)". The spec recommends a booking-side recovery sweep over persisted vehicle state (no outbox table) as an engineering recommendation; the WW-30 owner may prefer an outbox.

## New items raised during consolidation (2026-12-07)

- **N1 Reactivation with kept bookings.** If a deactivated vehicle is reactivated while some of its bookings carry the no-candidate warning, the warning should disappear. Proposal: derive the warning from current state (booking still on a non-offerable vehicle). Developer contract with WW-30. Non-blocking.
  - *Outcome (2026-12-07, coordinator):* adopted. The warning is derived at read time from current state (booking whose vehicle is inactive or retired and not yet swapped); nothing is stored, so reactivation removes it. spec FR-005 and C4 rule 6 now say the same.
- **N3 P4/A question for the PO (XD-09).** "When a booking is reassigned, should vehicle-type eligibility be the one accepted when the booking was confirmed, even if the department's deny-list changed since?" Example: Ana (Research) books an SUV for Monday. On Friday the Client Manager adds SUVs to Research's deny-list. On Saturday the SUV is deactivated. Under P4/A her booking moves to another SUV at the same hub, because SUVs were allowed when she booked; without P4/A it could only move to an allowed type, and with none it would be kept with a warning. Pending PO approval as a BR4 clarification; also needs the WW-30/WW-23 snapshot (developer contract).
- **N4 Kept booking on a withdrawn vehicle at window opening.** See spec FR-005: swap first; otherwise a deactivated vehicle becomes Reserved while inactive and a Retired vehicle never changes state; the trip never starts on it. Developer contract with WW-87 and WW-30. Escalated to the coordinator because XD-11/XD-12 do not say it.
  - *Outcome (2026-12-07, coordinator):* these window-open behaviours (vehicle Reserved while inactive, start refused and booking released at the no-show deadline with no fee, swap retried at window open) are part of P3/A and therefore **Pending PO approval** (XD-11). Implementation remains a Developer contract with WW-87 and WW-30.
  - *Corrected example (2026-12-07, coordinator): use this text with the PO; the catalogue has only ELECTRIC_BIKE and CARGO_BIKE.* Ana (Research) books a cargo bike (CARGO_BIKE) for Monday. On Friday the Client Manager adds CARGO_BIKE to Research's deny-list. On Saturday that cargo bike is deactivated. Under P4/A her booking moves to another cargo bike at the same hub, because cargo bikes were allowed when she booked; without P4/A cargo bikes are no longer allowed for Research, so there is no candidate (D-17 needs the same type) and the booking would be kept with a warning.
- **N2 Capacity neutrality.** Deactivation and retirement never free hub capacity nor change `F` (XD-02, XD-12, XD-13). Example for the PO (XD-12): Hub Norte has capacity 10 and 10 parked vehicles; an operator retires one; the hub still counts 10 occupied places until the vehicle is physically removed and (if the PO approves XD-12) deallocated. Official requirement as read through the register; no question for WW-91.

