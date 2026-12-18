> Status: **Draft / Pending independent approval.** Approver: none. Written for Francisco Correia by an AI agent on 2026-12-13. Not written by, and not approved by, Afonso Amorim (assignee of WW-88). Nothing in this package has been executed.

# Feature Specification: WW-88 — End a trip at a hub

**Feature Branch**: `WW-88-end-use` (base `origin/main` 20e7711)

**Created**: 2026-12-13

**Input**: Jira WW-88 (To Do, I4, assignee Afonso Amorim, umbrella Test WW-95). Product Specification (Google Doc, live copy read 2026-12-13): FR-U4, FR-P1, BR10, BR11, BR12, BR13 (warnings only), BR14, BR18, BR24, BR25, UC4, gaps N2 and N4, §3.2.4 Table 3.4, §3.2.6 Table 3.6, §3.3.2, Table 3.8, Table 4.4. ADR 0011, 0012, 0013, 0016 (on `main`). WW-107 / PR #80 (open, branch `WW-107-open-product-decisions-for-i-4`, head a1670bd): D-03, D-04, D-05, D-06, D-07, D-08, P-1, P-2, P-4, ADR 0019, ADR 0020. PR #102 (open, branch `WW-153-consolidated-review-decisions`, head c1d6ae5): XD-03, XD-05, XD-13, XD-14, XD-16, XD-17, XD-19, XD-20, XD-22. Code facts verified on branch `WW-33-relocate-vehicles` (head a797945), which carries the WW-105 hub code (branch `WW-105-hubs`, PR #109, head 88539de).

## Plain summary

An employee ends a trip by choosing a hub of their organization. If the hub has a free place, the trip is completed in one step: the vehicle is parked at that hub (available, or in maintenance if it has a blocking problem), the trip records its real end, and the deposit release is recorded for the payment provider. If the hub is full, nothing is parked, the trip stays active, the employee gets 15 extra minutes of free grace (once per trip), and the app shows the nearest hubs with space. Two people returning to the last place at the same moment cannot both succeed, and pressing "end" twice completes once and releases once.

This story does **not** invent a second capacity rule. The "is there a place" decision stays in the hub capacity service that WW-105 already built (`organization.api.HubCapacity.admitVehicle`). WW-88 adds the missing return operation on the fleet side (`parkAtReturn`), the trip completion, the full-hub extension, the alternative-hub list, the time warnings and the hand-off to Nuno's overtime story (WW-118).

Published PO decisions in PRs #126 and #115 resolve XD-05, XD-19, XD-22, Q88-1, Q88-3, Q88-5, Q88-11, PO-24-2, and PR #80 Q2/Q3. They are recorded in `decisions.md`; independent QA approval remains pending. Other open questions are listed below.

## Provenance labels

**Official** = Product Specification or ADR on `main`. **PO decision** = recorded in published PR #126/#115 comments or WW-107 / PR #80 (recorded by Afonso Amorim, no independent QA approval). **Pending PO** = an unresolved question in `review-questions.md`. **Engineering decision** = proposed here, needs developer agreement. **Developer contract** = needs the named developer's "yes" on the PR.

## Actors and permissions

| Actor | Can | Cannot |
| --- | --- | --- |
| Employee (owner of the trip) | End own trip; read own trip with warnings | End or read another person's trip (404, ADR 0016) |
| Other employee, same organization | nothing on this trip | 404 |
| Client Manager / Fleet Manager | nothing in this story (recovery and closure of overdue trips are WW-118) | `POST .../end` returns 403 (role check) |
| Deactivated account | nothing: the role gate gives no authority (403 `ACCESS_DENIED`; the 409 `ACCOUNT_DEACTIVATED` of the booking routes needs an account lock, which `end` does not take) | see "Security" and XD-15b/c |
| System (clock, billing worker) | compute warnings from the clock, send the deposit release to the provider after commit | decide capacity, complete a trip without the user |

Roles: only `EMPLOYEE` may call the endpoint; every request carries the caller's organization scope bound before the transaction (XD-16).

## User Scenarios & Testing

Each Jira acceptance criterion is kept as written (AC1–AC6). "Added" scenarios are not Jira ACs; they close gaps in the sources and are marked.

### User Story 1 — Return the vehicle at a hub with a free place (Priority: P1)

**Why**: it is the end of every trip; without it the deposit is never released and the vehicle never becomes available again (FR-U4, BR12).

**Independent test**: one trip in progress, one hub with a free place, one call.

1. *(AC1)* **Given** a trip in progress and a hub of my organization with a free place, **When** I end the trip there, **Then** the trip is completed with its real end time and end hub, the vehicle is at that hub and available, and the deposit release is recorded once.
2. *(AC1, maintenance branch)* **Given** the vehicle has an unresolved blocking ticket or an active blocking fault, **When** I end the trip at a hub with space, **Then** the trip is completed, the vehicle is at the hub in maintenance (not available), and its future bookings are reassigned where possible (D-04, BR18).
3. *(added, BR18)* **Given** the vehicle has only a cosmetic ticket or cosmetic fault, **When** I end the trip, **Then** the vehicle is available.
4. *(added, D-05)* **Given** a completed return, **Then** the hub's occupancy counts the vehicle and the vehicle's current hub is the end hub; before the return it had none.

### User Story 2 — A full hub gives time and an alternative (Priority: P1)

1. *(AC2)* **Given** the hub is full, **When** I end the trip there, **Then** the return is refused with `HUB_FULL`, the trip stays active and unchanged except that it records the extension, I get 15 minutes added to the normal grace (once per trip, also when the normal grace has already elapsed), and I see the nearest hubs with free space.
2. *(added, D-06)* **Given** I already received the extension, **When** I meet another full hub, **Then** the refusal is the same but no second extension is granted and the `returnBy` instant does not move.
3. *(added)* **Given** the refusal, **When** I retry at a hub that now has space, **Then** the trip completes normally.

### User Story 3 — Concurrency and repeats (Priority: P1)

1. *(AC3)* **Given** one free place at a hub and two trips returning there at the same time, **Then** exactly one trip completes; the other gets the full-hub response and stays active. The hub never exceeds its capacity.
2. *(AC5)* **Given** a completed trip, **When** the same end request is sent again (retry, double tap, lost response), **Then** the trip is completed once, the answer is the same 200, and exactly one deposit release exists.
3. *(added)* **Given** two simultaneous end requests for the same trip, **Then** one completes it, the other answers with the stored result; one release.

### User Story 4 — Wrong hub (Priority: P1)

1. *(AC4)* **Given** a hub that does not exist or belongs to another organization, **When** I end the trip there, **Then** I get `404 HUB_NOT_FOUND` with the same answer for both cases, and nothing changes (trip active, vehicle without a hub, no ledger row).

### User Story 5 — Warnings before and at the end (Priority: P2)

1. *(AC6)* **Given** a trip of more than 15 minutes, **When** the time is 5 minutes before the planned end, **Then** the app shows a warning with the planned end; **and when** the planned end is reached, the app shows a second warning "return by HH:MM" with the end of grace (Q88-1, PR #126; display time-zone oracle pending QA).
2. *(added, BR13)* **Given** a booking of 15 minutes or less, **Then** there is no 5-minute warning (BR13 says "longer than 15 minutes"); the warning at the end still appears.

### User Story 6 — Hand-off to overtime and reports (Priority: P2)

1. *(added, hand-off to WW-118: Jira WW-88 "Overtime is in WW-118")* **Given** a trip completes, **Then** one settlement call carries the facts WW-118 needs (planned end, actual end, whether the extension was granted, department) in the same transaction, and no overtime logic runs in WW-88.
2. *(added)* **Given** WW-118's job finds a trip past its limit, **When** it asks booking to mark it overdue, **Then** the transition happens once even if the job runs twice, and a user return after that is still accepted (Q88-3).
3. *(added, WW-24)* **Given** completed trips, **Then** they are readable by reports with their department, real start and real end; trips that are not completed (active, overdue, recovered, never started) are not.

### Edge cases

| Case | Behaviour |
| --- | --- |
| Hub capacity lowered while I return | Serialised on the hub row: either the return fits and the capacity change is refused (`HUB_CAPACITY_BELOW_OCCUPANCY`), or the capacity change commits first and the return gets `HUB_FULL`. Never over capacity (BR11, XD-03). |
| Capacity is the **current effective** value | Rule capacity if set, else physical; read under the hub lock; nothing is copied into the trip or the booking. |
| Vehicle already in MAINTENANCE when I return (moved by another path) | Trip completes, vehicle stays in MAINTENANCE, never promoted to available. |
| Blocking ticket opened while I ride | Vehicle stays in use (D-04); the ticket is read after the vehicle lock at return, so it is never missed. |
| Blocking fault reading arrived but the ticket is not yet opened (outbox lag, E2) | Treated as blocked (PO decision Q88-5, PR #126). |
| Relocation and return together | Impossible by state: an in-use vehicle cannot be relocated (`VEHICLE_IN_TRIP`), a vehicle in transit cannot start a trip. Defensive refusal if the vehicle has a transit marker at return (`VEHICLE_NOT_PLACEABLE`, metric). |
| Stale relocation ticket for the vehicle | Not touched by the return; relocation start re-assesses and refuses a wrong origin (existing behaviour). |
| Next booking of the same vehicle already has its window open | The return does not reserve it; the booking clock (WW-87) reserves it on the next tick. One mechanism only. |
| Trip is OVERDUE | The user may still return and the deposit is released (PO decision Q88-3, PR #126). |
| Trip is RECOVERED | `409 TRIP_NOT_ACTIVE`. |
| Trip is `STARTING` or `START_FAILED` | `404` (not a trip yet, Spec §3.1). |
| Same end request with a different hub after completion | `409 TRIP_COMPLETED_AT_OTHER_HUB` (Q88-2). |
| Payment provider down at return | Return succeeds; the release stays `PENDING` and is retried; the user never waits on the provider (UC4 "gateway failure leaves ledger pending"). |
| Restart between commit and the provider call | The `PENDING` release is picked up at startup by billing's reconciler. |
| No hold found for the trip at return | Return succeeds, no release row, alert metric (Q88-6). |
| Application crash inside the end transaction | Everything rolls back; the trip is still active; the user retries. |

## Requirements

### Functional requirements

| ID | Requirement |
| --- | --- |
| FR-001 | `POST /api/v1/trips/{id}/end {hubId}`, role EMPLOYEE, owner of the trip only. A trip of another subject, an unknown id and a trip that is `STARTING`/`START_FAILED` all answer 404. |
| FR-002 | The hub must exist in the caller's scope and belong to the vehicle's organization (BR10). Unknown and other-organization hubs are indistinguishable: `404 HUB_NOT_FOUND`. |
| FR-003 | Whether the hub has room is decided only by `HubCapacity.admitVehicle` (WW-105), under the hub row lock, with the current effective capacity. WW-88 contains no capacity arithmetic and no copy of the rule. |
| FR-004 | On acceptance, in one transaction: `parkAtReturn` writes current hub and vehicle state, the trip becomes `COMPLETED` with `actual_end` and `end_hub_id`, the deposit release is requested (`Settlement.onTripEnded` → `Deposits.requestRelease(tripId, TRIP_ENDED)`, WW-87), the settlement facts are handed to billing, a lifecycle history entry `TRIP_ENDED` is written. All or nothing. |
| FR-005 | The vehicle goes to `AVAILABLE` unless a blocking condition exists (BR18): an unresolved blocking ticket, or an active blocking fault in the latest telemetry (cosmetic never blocks). An existing `MAINTENANCE` state is preserved. A maintenance restriction is never removed by a return. |
| FR-006 | After a return that puts the vehicle in maintenance, its future bookings are reassigned where possible (D-04), after commit and with no booking, trip or vehicle lock held, through WW-30's `reassignBooking` (own transaction), triggered by the `VehicleWithdrawn(BLOCKED)` event. A lost event is covered by WW-30's sweep. No extra charge because of the fault (D-04). |
| FR-007 | A full hub is a value, not an error: the trip stays `IN_PROGRESS` (or `OVERDUE`), the first refusal sets `full_hub_extension_at` (once per trip, whenever it is met), the answer is `409 HUB_FULL` with `returnBy`, `extensionGrantedNow` and `alternatives`. The extension is committed even though the answer is 409. |
| FR-008 | `alternatives`: hubs of the same organization with `freePlaces() > 0`, excluding the refused hub, ordered by straight-line distance from the refused hub (whole metres), then name, then id; at most 3. A stale read, not a reservation. Empty only transiently or when no other hub has space (Jira WW-88 records D-07, PR #80: BR23 guarantees a free place somewhere; the Product Specification App. B still lists "behaviour if no alternative return hub has space" as an open PO question). |
| FR-009 | Concurrent returns to the last place: at most one accepted (BR11). |
| FR-010 | Completion is idempotent: a repeat for a completed trip with the same hub returns 200 with the stored result and changes nothing. One completion, one release row per trip (`UNIQUE(trip_id, kind)`, key `trip:{id}:DEPOSIT_RELEASE`, D-08). |
| FR-011 | The release row is inserted `PENDING` before the provider is called (BR14) by `requestRelease` and sent after commit by billing (WW-87's module). If nothing is held (`NOTHING_HELD`), the return still succeeds and an alert metric is raised (anomaly, WW-87 I-T1). A provider failure never changes the trip; a failed release is retried with the same key until it succeeds; the net effect is one release. |
| FR-012 | `GET /api/v1/trips/{id}`: route, role entry, 404 policy and base `TripView` are WW-87's; WW-88 adds `returnBy`, `actualEnd`, `endHubId` and fills `warnings[]` (AC6). Warnings are computed from the injected clock at read time, with no push (ADR 0012). |
| FR-013 | Hand-off to WW-118: booking calls `billing.api.Settlement.onTripEnded(TripEndFacts)` once in the end transaction; booking implements `TripLifecycle.markOverdue` / `closeAfterRecovery` and `TripReads.overdueCandidates` / `historyOf` (text in WW-87's `trip-lifecycle.md`); WW-88 implements none of the overtime or overdue rules (Jira WW-88 and WW-118 scope). |
| FR-014 | Completed trips are exposed to reports (WW-24, WW-89, WW-90) as final, immutable facts (see Contracts). |
| FR-015 | Tenant isolation: every trip, ledger and hub read or write runs in the caller's scope; the new trip columns inherit the trip table's `ENABLE`+`FORCE` row-level security (XD-16). |
| FR-016 | On an early return, shrink the booking's counted quota range: `quota_end := least(quota_end, actual_end)`. The vehicle block (`blocked_until`) never shrinks (XD-22, PO decision 2026-12-17). |
| FR-017 | **Out of scope, recorded:** extending a trip in progress (BR26; Jira WW-31 and WW-88 scope: no story owns it), exceptional capacity (XD-05), overtime amounts and overdue detection (WW-118), the dashboard (WW-89), KPIs (WW-90), the charge amounts and Stripe calls (WW-87's billing contracts, referenced only). |

### Key entities

- **Trip** (booking module, table created by WW-87): WW-88 writes `status`, `actual_end`, `end_hub_id`, `full_hub_extension_at`; the columns come from WW-87's migration. See `data-model.md`.
- **Vehicle** (fleet): `currentHub`, `state`; written only through `fleet.api.VehicleHubs.parkAtReturn`.
- **Hub** (organization): capacity decided by `HubCapacity`; read through `Hubs` for names, coordinates and the stale free-place count.
- **Ledger entry** `DEPOSIT_RELEASE` (billing, WW-87): one per trip.
- **Booking**: early return may shrink only `quota_end`; `blocked_until` never changes.

### State and transitions (end side)

```mermaid
stateDiagram-v2
    [*] --> IN_PROGRESS: start accepted (WW-87)
    IN_PROGRESS --> IN_PROGRESS: full hub, extension once [BR24, D-06]
    IN_PROGRESS --> COMPLETED: valid return, hub has room [BR10, BR11]
    IN_PROGRESS --> OVERDUE: WW-118 job via TripLifecycle.markOverdue [BR25]
    OVERDUE --> COMPLETED: user returns late [PO decision, Q88-3, PR #126]
    OVERDUE --> RECOVERED: operator closes after recovery (WW-118)
    COMPLETED --> [*]
    RECOVERED --> [*]
```

A full hub is not a transition (Spec §3.3.2). Booking stays `STARTED`; the plan and the use are different things (ADR 0016). WW-31 learns "already used" through `TripReads.productTripStatusOfBooking` (WW-87). `STARTING → IN_PROGRESS | START_FAILED` is WW-87's; `IN_PROGRESS | OVERDUE → COMPLETED` is this return; `IN_PROGRESS → OVERDUE` and `OVERDUE → RECOVERED` go through `TripLifecycle`, called by WW-118.

```mermaid
sequenceDiagram
    participant U as Employee
    participant B as booking (end trip)
    participant F as fleet (parkAtReturn)
    participant O as organization (HubCapacity)
    participant L as billing (ledger)
    participant S as Stripe
    U->>B: POST /trips/{id}/end {hubId}
    B->>B: lock booking, trip; check status
    B->>F: parkAtReturn(vehicle, hub, blocked)
    F->>F: lock vehicle
    F->>O: admitVehicle(hub, org) (locks hub row)
    alt room
        F->>F: currentHub=hub, state AVAILABLE or MAINTENANCE
        B->>L: onTripEnded → requestRelease: DEPOSIT_RELEASE PENDING (+ overtime intent, WW-118)
        B-->>U: 200 COMPLETED
        L-->>S: after commit: cancel hold (key trip:id:DEPOSIT_RELEASE)
    else hub full
        B->>B: set full_hub_extension_at if null
        B-->>U: 409 HUB_FULL + returnBy + alternatives
    end
```

## Business rules honoured

BR10 hub exists and is the organization's; BR11 hard limit, concurrent last place; BR12 deposit released at return; BR13 warnings; BR14 ledger before provider, retry never duplicates; BR18 return to available only without a blocker; BR24 15 extra minutes and nearest hub; BR25 overdue (WW-118 owns it); D-04, D-05, D-06 (once per trip, added to the normal grace, delay measured from planned end), D-07 (PR #80, recorded in Jira WW-88: a free place exists somewhere; not official, see FR-008), D-08 (key = trip + kind), P-2b (extension also after the grace); XD-03 (current effective capacity); XD-14 (codes); XD-16 (isolation); XD-17 (lock order; the register text differs, see `plan.md`).

## Dependencies and contracts (summary; full text in `contracts/`)

| Contract | Owner / full text | WW-88 role |
| --- | --- | --- |
| `HubCapacity.admitVehicle`, `Hubs` | organization, WW-105 (existing, PR #109) | consumer; never re-implemented |
| `VehicleHubs.parkAtReturn` (fleet; A3b) | interface owner fleet; **business rule and text: WW-88**, `contracts/fleet-park-at-return.md`; list in branch `WW-30-booking`, `specs/WW-30-booking/contracts/required-api-additions.md` | implementer |
| `POST /trips/{id}/end`; fields added to `GET /trips/{id}` | WW-88, `contracts/rest-trip-end.md`; `GET` route and base view: WW-87 | owner of the end; adds fields |
| `booking.api.TripLifecycle`, `TripReads`, `billing.api.Settlement.onTripEnded` | text in WW-87 (`trip-lifecycle.md`, `billing-ledger-and-deposits.md`); WW-88 side of the hand-off: `contracts/ww118-handoff.md` | implements `TripLifecycle`, `overdueCandidates`, `historyOf`; supplies the facts |
| Completed-trip facts for WW-24, WW-89, WW-90 | `contracts/completed-trip-facts.md` | producer |
| `billing.api.Deposits.requestRelease`, ledger, Stripe | WW-87 (branch `WW-87-start-use`, `specs/WW-87-start-use/`) | consumer (through `onTripEnded`); referenced, not duplicated |
| `MaintenanceApi.hasUnresolvedBlockingTicket`, `LatestTelemetryQuery`, `FaultCategories` | maintenance / telemetry (Nuno), existing | consumer |
| `BookingReassignment.reassignBooking` (WW-30 sweep and event listener); booking clock (WW-87) | WW-30 / WW-87 | consumer |

## Scope and exclusions

In scope: the end of a trip at a hub, full-hub extension and alternatives, warnings, idempotent completion and release request, return into maintenance, hand-off contracts. Out of scope: overtime amounts, overdue job, recovery ticket, vehicle placement after recovery (Q88-4), Stripe client and ledger design (WW-87), the personal dashboard (WW-89), KPIs (WW-90), extension of a trip in progress (BR26), exceptional capacity (XD-05), push or e-mail notifications (ADR 0017).

## Security and tenant isolation

Other organization's hub, trip or vehicle: 404 with identical bodies. Trip ownership by `subject`, never by a client-supplied id. No secrets, card data or provider payloads are stored or logged; only the provider reference owned by billing. Idempotency keys are derived on the server. The end operation does not take the account lock, and a deactivated token gets 403 `ACCESS_DENIED` from the role gate. "A person with a trip can always finish it" holds only if deactivation and role removal are refused while a trip is active (D-10 in PR #80, XD-15b/c in PR #102, pending PO). If the PO rejects them, a deactivated user cannot end the trip (pending decision XD-15b/c).

## Success criteria

| ID | Measure |
| --- | --- |
| SC-001 | 100 percent of AC1–AC6 scenarios pass at API level against PostgreSQL (planned). |
| SC-002 | With N concurrent returns to a hub with k free places, exactly k trips complete and the persisted occupancy never exceeds the capacity (planned, repeated runs). |
| SC-003 | After any run: per trip, at most one `COMPLETED` transition and at most one `DEPOSIT_RELEASE` row; 0 duplicates after forced provider failures and timeouts (links to SLO7). |
| SC-004 | The end transaction holds its locks for the database work only; no provider call happens inside it (verified by a test that fails the provider and still completes the trip). |
| SC-005 | A return is never slower to the user because of the provider (provider stub with a 30 s delay does not delay the 200). |

## Pending decisions

Full text, options and owners in `review-questions.md`.

**Resolved reporting-period decision — T043 / PO-24-2 (2026-12-17):** reporting periods are `[from,to)`. The read source returns completed trips overlapping the requested interval (`actual_start < to AND actual_end >= from`) so duration can be clipped across periods. Reporting clips utilization duration to each interval and counts each trip only where `from <= actual_end < to`. A trip ending at `to` is therefore counted in the next period. Implementation and boundary tests follow this rule.

| Id | Question | Owner | Status |
| --- | --- | --- | --- |
| XD-05 | Exceptional hub capacity for returns | PO | Decided: rejected; physical capacity stays hard (PR #126, citing PR #109). |
| XD-22 | Early return frees the counted quota at the actual end (`quota_end` only); late or overdue never extends it; the vehicle block (`blocked_until`) never shrinks | PO | Decided in PR #115; see `decisions.md`. |
| XD-19 | Recovered trips excluded from department usage | PO | Decided in PR #115: recovered trips are excluded. |
| PR #80 review questions Q2, Q3 (BR25 vs Jira WW-118 AC3) | Overdue cap with a full-hub extension; second full hub | PO, Nuno | Decided in PR #126: preserve the cap, allow one extension per trip; a later full hub does not grant another. |
| D-04 gaps (D-04 vs ADR 0013, BR6, BR18; PR #80 Q4) | Unsafe vehicle that cannot reach a hub; fault-caused overtime | PO | Open. |
| XD-15b/c, D-10 | If deactivation and role removal are not refused during a trip, who ends or recovers the trip of a deactivated account (WW-118 recovery)? | PO | Pending PO. |
| Product Specification App. B | Behaviour if no alternative return hub has space (FR-008, D-07) | PO | Open. |
| Q88-11 | Free 15 minutes obtained on purpose at a known-full hub (abuse) and `returnBy` when the grace has already elapsed (P-2b) | PO | Decided in PR #126: accept the one-time extension risk and retain P-2b. |
| Q88-1 | Time zone for "return by HH:MM" | QA | Value decided in PR #126: first warning says planned end; final warning says end of grace. Time-zone oracle remains to be confirmed independently. |
| Q88-2 | Repeat end with another hub | Afonso | New, engineering. |
| Q88-3 | User returns an OVERDUE trip: allowed, deposit, recovery ticket | PO, Nuno | Decided in PR #126: allow; release deposit; WW-118 closes recovery. |
| Q88-4 | State of the vehicle after recovery | Nuno, Francisco | New. |
| Q88-5 | Telemetry fault codes count as blocked at return | Nuno, Francisco | Decided in PR #126: any blocking code blocks even before a ticket exists. |
| Q88-6 | Return when no hold exists; release failure policy | Afonso, WW-87 | New. |
| Q88-7 | `parkAtReturn` shape (A3b) and the state change inside fleet; change of WW-105 `vehicle-current-hub.md:41-42` | Francisco | Developer contract. |
| Q88-8 | Table 4.4 does not list booking → maintenance/telemetry | Francisco, team | Contradiction. |
| Q88-9 | 15-minute overtime reminders in scope? | PO | Decided in PR #126 (2026-12-17), Option A: in-app reminder every 15 minutes while overtime runs (BR13, ADR 0012), no push or e-mail in the MVP. Implemented: the `OVERTIME_RUNNING` warning's `at` is the reminder in force. |
| Q88-10 | Alternatives tie-break: name then id (here) or id only | Afonso, Francisco | Minor. |
| Q88-12 | Occupancy of a vehicle in relocation transit at the last place (D-05, WW-33) | Francisco | New. |

## Requirement origin

| Requirement | Origin |
| --- | --- |
| FR-001 | Jira AC1, FR-U4, UC4; ADR 0016 (404 for others' resources); XD-14 |
| FR-002 | Jira AC4, BR10, Table 3.4; ADR 0011; XD-16 |
| FR-003 | BR11, ADR 0011, WW-105 `contracts/capacity-check.md` (branch WW-105-hubs); XD-03; Jira WW-88 design (F12, recorded in WW-105) |
| FR-004 | Jira AC1, Table 3.8 "Valid return"; D-05; BR12; BR14; D-08 |
| FR-005 | Jira AC1, BR18, ADR 0013, D-04; E2 for the outbox lag (PR #102) |
| FR-006 | D-04, D-17 / XD-11, ADR 0013 |
| FR-007 | Jira AC2, BR24, ADR 0011, D-06, P-2b, Spec §3.3.2 |
| FR-008 | Jira AC2 ("nearest hub with space, deterministic ordering"), BR24; WW-105 `organization-api-hubs.md` proposal for ordering |
| FR-009 | Jira AC3, BR11, Table 3.4 text, Jira WW-88 design (F12) |
| FR-010, FR-011 | Jira AC5, BR12, BR14, D-03, D-08, ADR 0020, P-4; UC4 |
| FR-012 | Jira AC6, BR13, ADR 0012 |
| FR-013 | Jira WW-88 ("Overtime is in WW-118"), Jira WW-118 scope; P-1 (PR #80) |
| FR-014 | Jira WW-88 "WW-24 uses the completed trips", WW-89, WW-90; XD-19 |
| FR-015 | ADR 0016, XD-16 |
| FR-016 | XD-22 (PO decision recorded in `decisions.md`) |

## Verification strategy (summary)

Domain unit tests for the pure functions (return timing, alternative ordering, blocked decision); PostgreSQL integration tests (Testcontainers) for the transaction, the lock order and the concurrency cases; Cucumber at API level tagged `@REQ_WW-88`, `@ACn`; a provider stub for the release failures; Playwright with axe for the end-of-trip screen; an exploratory session at the checkpoint (QA Manual §5.6). Detail in `test-strategy.md`; status of every test is **designed** at most.

## Assumptions

- WW-105 (PR #109), WW-33, WW-30, WW-87 land before WW-88 code, in the order of XD-20; this spec depends on their contracts as named, not on their final code.
- The trip table is created by WW-87 and its migration (`trip_and_ledger`) contains the return columns, the FK and the two CHECKs of `data-model.md` (to confirm; see `review-questions.md`). WW-88 merges after WW-30's first PR and WW-87 (build order WW-30 → WW-29, WW-31, WW-87 → WW-88).
- The default grace is 10 minutes and the full-hub allowance is 15 minutes (Table 3.1). Today the grace is a constant in `RuleDefaults`; the allowance has no constant yet.

## Approval status

| Item | Status |
| --- | --- |
| This specification | Draft / Pending independent approval; approver: none |
| Spec and plan approval (Product Owner, QA Manual §2.3) | not requested |
| Test oracles (critical story, QA Manual §2.3) | designed independently (`test-design/`, designed only); QA approval pending |
| PO decisions used (D-xx, P-x) | recorded in PR #80, not merged, no independent approval |
| Register proposals used (XD-xx) | PR #102, pending PO |
