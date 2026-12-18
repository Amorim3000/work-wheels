> Status: Approved input, implementation updated for the 2026-12-16 PO BR20 decision and prepared for independent review. Earlier Nuno (QA) test-design approval does not approve the changed BR20 oracles. Provenance is recorded in [ai-log.md](ai-log.md); no independent code review is claimed.

# Feature Specification: WW-30 — Book a vehicle

**Branch** `WW-30-booking` (base `origin/main` 20e7711) · **Folder** `specs/WW-30-booking/` · **Created** 2026-12-13
**Input:** Jira WW-30 (read 2026-12-13, updated 2026-12-01); Product Specification (Google Doc 18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk) §2.6 UC2, §3.2.1 Table 3.1, §3.2.2 Table 3.2 and its locking example, §3.2.3 Table 3.3, §3.3.2, Table 3.8, Table 4.2 (SLO), Table 4.4 (module dependencies); `doc/content/requirements/product-baseline.md` (BR1-BR26, FR-U2, SLO1, SLO4, SLO8); ADR 0003, 0010, 0013, 0016; PR #80 (D-xx, P-x, unmerged); PR #102 (XD-xx, proposals); QA Manual §2.3, §5.1-§5.5, §6.4. The PO's second BR20 decision and new five-minute future lead decision were supplied explicitly on 2026-12-16; see the decision record for supersession and external synchronization needs.

**Provenance labels.** **[OFF]** official (Product Specification, accepted ADR, Jira AC) · **[REC]** decision recorded in PR #80 (approval provenance noted separately) · **[XD]** proposal in PR #102 · **[PROP]** proposal here, with owner and status in the RQ register · **UNKNOWN** no source. PO decisions for RQ-01, RQ-02, RQ-03, RQ-16, vehicle type eligibility, and WW-33 relocation Q2 were reported by Afonso in earlier sessions; on 2026-12-16 he explicitly approved the BR20 priority change recorded in [the decision record](decisions/BR20-priority-2026-12-16.md). These local oracles need independent QA review. See `ai-log.md` for provenance limits. **Id legend.** `RQ-nn` are the questions in review-questions.md; `A1..A8` are the API additions of contracts/required-api-additions.md; `XD-nn` are proposals of PR #102 (file `review-decisions-i4.md`), `D-nn`/`P-n` decisions of PR #80; `AF-nn` ids are not used. Code references use "C", the composed tree of `origin/WW-33-relocate-vehicles` (a797945) and `origin/WW-24-department-usage` (00954d9).

## 1. Summary

An employee chooses a hub, a vehicle type, a start ("now" or up to 30 days ahead) and a duration. The system checks the rules, picks the vehicle itself and stores a confirmed booking. A department can never hold more simultaneous bookings than its quota, and a vehicle is never double-booked, also when many people try at the same time. When a request is refused, the user gets the reason and a proposal: the next free time or another hub.

This is the critical AI4 story (QA Manual §6.4, case B): the rules BR1, BR2, BR3 and BR22 are built test-first, the tests are designed independently and their expected results are approved by QA before any code.

A booking is **only the plan**. It starts no trip, holds no deposit and moves no vehicle (ADR 0016: `/bookings` and `/trips` are separate).

### Decisions in plain language
- **One decision order.** Validation, then who you are, then the account, then quota, then vehicles. The first failure is the answer.
- **Quota counts peak simultaneity**, not the number of overlapping bookings. With quota 2, bookings 09:00-10:00 and 10:00-11:00 and a request for 09:30-10:30, the answer is *accept*: never more than two are active at once. BR2 [OFF] says simultaneous bookings never exceed the quota and adjacent ones are not simultaneous; the peak reading and the decision order are **[PROP]** interpretation for QA to confirm (RQ-26). The buffer is not counted for quota.
- **The vehicle buffer is per booking.** A booking ending 10:00 with a 10-minute buffer allows the next start at 10:10, not 10:09 [OFF BR22, BR1]. The accepted buffer is frozen for the booking under XD-09 (RQ-03, PO approved).
- **Two safety nets.** The application locks the department and the vehicles before deciding; PostgreSQL's exclusion constraint is the last guard against double booking [OFF ADR 0003].
- **Refusal code for a blocked vehicle.** BR1 and PO decision RQ-01 require `OVERLAP` for a time-blocked vehicle; QA corrects the conflicting Xray expectations in WW-111, WW-112 and WW-114 under RQ-28.
- **Pending PO and not guessed:** quota after an early return (XD-22), and what happens when no equivalent vehicle exists (XD-11). XD-09 also sets `no_show_deadline = min(start + no-show, end)` (RQ-03, PO approved).

## 2. Actors and permissions

| Actor | May | Refused |
|---|---|---|
| Employee (role `EMPLOYEE`, with a department) | create a booking; list and read **own** bookings | read others' bookings (404) |
| Client manager, fleet manager, technician, admin | nothing in this story | 403 |
| Another organization's employee | nothing | 404 for hubs and bookings (BR17) |
| System jobs | reassign bookings of withdrawn vehicles (sweep, listener) | |

## 3. User scenarios and acceptance criteria

Each AC reproduces Jira's current text, then the Given/When/Then. Test keys are the Xray Tests WW-108..WW-115 (verified one-to-one by number; WW-45 is a legacy umbrella kept "for history", see traceability.md). The 2026-12-16 BR20 cases are locally implemented and have focused test evidence; their updated oracle still needs independent QA review and Xray synchronization.

### AC1 — A valid request creates a confirmed booking (WW-108) · P1
*Jira:* "A valid request creates a confirmed booking with a vehicle chosen by the system, and it shows up in my bookings."
1. **Given** Marta (EMPLOYEE, department Rehabilitation, organization Hospital da Ria), hub "Outpatient Clinic" with two active, `AVAILABLE`, allocated e-bikes and a department below quota, **When** she books `ELECTRIC_BIKE` for tomorrow 14:00 for 120 minutes, **Then** the answer is 201, status `CONFIRMED`, one e-bike of that hub is assigned, `end = start + 120 min`, and `GET /bookings?mine=true` lists it.
2. **Given** eligible candidates, **When** booking, **Then** first split candidates into Group 1 (gap ≥60 minutes, including no preceding reservation) and Group 2 (gap <60 minutes); all Group 1 candidates rank first. Group 1 sorts by fresh battery descending then gap descending; Group 2 sorts by gap descending then fresh battery descending. Preserve unknown/stale battery placement and deterministic ties (ordinal identifier, then id). The fixed 60-minute threshold does not affect eligibility. Required examples (gap, battery; chosen): (30,90)/(50,40) → B; (50,90)/(70,40) → B; (70,90)/(180,40) → A; (70,80)/(180,80) → B; (50,90)/(60,40) → B; (unlimited,25)/(50,90) → unlimited; (unlimited,25)/(70,90) → 70/90. Gap is measured from raw prior `end_at`; `blocked_until` plus the applicable turnaround continues to decide availability. The same selector governs assignment and reassignment. *(PO decision revision 2, 2026-12-16; independent QA review pending.)*
3. **Given** the same request sent twice with the same `Idempotency-Key`, **Then** exactly one booking exists and the second answer is 200 with the same body and `Idempotent-Replayed: true`; the same key with another body or another route is 409 `IDEMPOTENCY_KEY_REUSED`. *(Proposed, RQ-08; not in Jira.)*

### AC2 — Maximum duration (WW-109) · P1
*Jira:* "A booking of exactly the maximum duration (120 min) is accepted; one minute longer is refused."
1. **Given** maximum 120, **When** `durationMinutes` is 120, **Then** 201.
2. **When** it is 121, **Then** 422 `MAX_DURATION` and nothing is stored. *(PO-approved RQ-02; PR #123 comment #7744042452.)*
3. **Given** the organization changed the maximum to 90 after an earlier booking of 120 was accepted, **Then** the earlier booking stays and a new 91-minute request is refused.

### AC3 — Quota and adjacency (WW-110) · P1
*Jira:* "If my department is at its quota for that time, the booking is refused and nothing changes. Back-to-back bookings don't count as overlapping."
1. **Given** quota 2 and two department bookings 10:00-11:00, **When** a third for 10:30-11:30 is requested, **Then** 409 `QUOTA_EXCEEDED`, no row is created, the count is unchanged, and `alternatives.nextFreeStart` is proposed.
2. **When** a third for 11:00-12:00 is requested, **Then** 201 (half-open: adjacent intervals are not simultaneous).
3. **Given** quota 2 and bookings 09:00-10:00 and 10:00-11:00, **When** 09:30-10:30 is requested, **Then** 201 (peak simultaneity is 2).
4. **Given** a department with 3 bookings and its quota lowered to 1, **Then** the 3 bookings stay and a new overlapping request is refused `QUOTA_EXCEEDED`.
5. **Given** a booking that ends 10:00 on a vehicle with a 10-minute buffer, **Then** the buffer does not count for quota: another booking of the same department 10:00-11:00 on another vehicle at quota 1 is accepted.

### AC4 — Turnaround buffer (WW-111) · P1
*Jira:* "A vehicle booked until 10:00 can be booked again from 10:10, not 10:09."
1. **Given** the only cargo bike at "Main Building" booked until 10:00 and a 10-minute buffer, **When** a 30-minute booking from 10:10 is requested, **Then** 201.
2. **When** from 10:09, **Then** 409 `OVERLAP` (Product Specification BR1; PO decision RQ-01; QA corrects Xray under RQ-28) and nothing is stored.
3. **Given** the buffer was 10 when the earlier booking was accepted and is now 20, **When** a booking from 10:10 is requested, **Then** 201 (the earlier booking's buffer governs; XD-09, RQ-03 approved).
4. **Given** two bookings inserted directly in the database that overlap in `[start, blocked_until)`, **Then** the exclusion constraint rejects the second (constraint-only test, independent of the application).

### AC5 — Concurrency: exactly one wins (WW-112) · P1
*Jira:* "When many people try to book the last vehicle or the last quota slot at the same time, exactly one succeeds."
1. **Given** one eligible vehicle and a department with one free slot for 10:00-11:00, **When** 200 synchronised requests arrive, **Then** exactly one is 201, every other is 409 `OVERLAP` or `QUOTA_EXCEEDED` (QA corrects WW-112 under RQ-28), none is a 5xx, and the committed rows show 0 overlaps and 0 quota overruns (SLO4).
2. **Given** several free vehicles and exactly one free quota slot, **Then** exactly one 201, all others `QUOTA_EXCEEDED`.
3. **Given** exactly one free vehicle and ample quota, **Then** exactly one 201, all others a vehicle refusal.

### AC6 — Eligibility, immediate battery, horizon and minimum lead (WW-113) · P1
*Jira:* "Vehicles that aren't eligible, are inactive or in maintenance, belong to another organization, or have less than 20% battery (for "now") are never assigned. Bookings more than 30 days ahead are refused."
1. **Given** the only e-bike at the hub is, in turn, inactive, in `MAINTENANCE`, or allocated to another organization, **When** booking tomorrow 09:00, **Then** 409 `VEHICLE_UNAVAILABLE` each time. Department-level vehicle type eligibility is out of MVP (PR #111; PO confirmation).
2. **Given** battery 19 % (fresh reading), **When** booking "now", **Then** 409 `VEHICLE_UNAVAILABLE`; at 20 % **Then** 201 (BR4: `>=` the organization's minimum). Battery is **not** checked for a future start.
3. **Given** a stale or missing reading, **When** booking "now", **Then** `VEHICLE_UNAVAILABLE` (D-02 stale = unknown = insufficient, extended to "now": Proposed, RQ-16).
4. **When** `start` is exactly now + 30 days, **Then** 201; one second later **Then** 422 `VALIDATION_FAILED` on field `start`. *(Code per WW-113's example; the Product Specification has no official code for the horizon; the horizon is `Duration.ofDays(30)` = 720 h, RQ-16.)*
5. **Given** a request reference time from the injected Clock, **When** explicit start equals that instant, **Then** the request is immediate and battery is checked; if a start is strictly future but less than five minutes later, **Then** 422 `VALIDATION_FAILED` on `start`; exactly +5 minutes and later are valid through the existing 30-day horizon. `start: "now"` remains immediate. The five-minute lead is fixed, does not convert future requests to immediate and does not change future battery rules. *(PO decision 2026-12-16; see decision record.)*
6. **When** `start` has no offset (for example `2026-12-14T14:00`), **Then** 422 `VALIDATION_FAILED` on `start`.
7. **Given** an offset request `2026-12-14T14:00:00+01:00` and a JVM and database session in other time zones, **Then** the stored `start_at` is the instant `2026-12-14T13:00:00Z`. *(WW-45 scenario 6, no atomic Test: new Test needed.)*

### AC7 — A refusal proposes the next free start or another hub (WW-114) · P1
*Jira:* "When a booking is refused, the user gets the reason and the next free time or another hub."
1. **Given** all eligible e-bikes at Outpatient Clinic are booked until 15:00 and one is free at Main Building from 14:00, **When** a 60-minute booking at Outpatient Clinic from 14:00 is requested, **Then** 409 with a vehicle refusal code and `alternatives.nextFreeStart` starting 15:10 at the same hub and `otherHubs` containing Main Building at 14:00 (buffer included).
2. **Given** a quota refusal, **Then** `nextFreeStart` is the earliest start where both a vehicle and quota are free, and `otherHubs` is empty.
3. **Given** nothing is found within the horizon and probe budget, **Then** the refusal is the same and `alternatives` is empty. The refusal never fails because the search failed.
*The algorithm and body shape belong to WW-29 (branch WW-29-availability-search); WW-30 embeds them.*

### AC8 — Tenant isolation (WW-115) · P1
*Jira:* "Users never see or book another organization's hubs, vehicles or bookings."
1. **Given** an employee of Hospital da Ria and hub "North Depot" of Câmara de Vale Verde, **When** booking there, **Then** 404 `HUB_NOT_FOUND`, byte-identical (apart from `instance`) to the answer for an unknown id.
2. **When** listing own bookings, **Then** no other user's or organization's booking appears; `GET /bookings/{id}` of another user or organization is 404 `BOOKING_NOT_FOUND`.
3. A forgotten `WHERE` still returns nothing (row-level security with a non-superuser role).

### Additional scenarios (not in Jira; all Proposed, flagged in traceability.md)
- **X1** Deactivated account: a deactivated token is refused by the role gate with 403 `ACCESS_DENIED`; 409 `ACCOUNT_DEACTIVATED` happens only when deactivation commits between authentication and the account lock. (The test design's SCN_AC1_14 and SCN_XC_09 name `ACCOUNT_DEACTIVATED` for the plain case: oracle needs re-approval, test-design/README.md.)
- **X2** A refused request leaves vehicle versions, history and booking count unchanged (consistency after rollback).
- **X3** Booking creation concurrent with vehicle deactivation or a ticket: the booking is refused or later reassigned; no `CONFIRMED` future booking stays on an unusable vehicle unprocessed.
- **X4** Booking creation concurrent with a relocation start on the same vehicle: either the relocation is refused (`VEHICLE_HAS_BOOKINGS`) or the booking skips the vehicle in transit.
- **X5** Lock timeout: 503 `BOOKING_BUSY`, nothing stored.

## 4. Business rules and where they are enforced

| Rule | Statement [OFF] | Enforced by |
|---|---|---|
| BR1 | one active booking per vehicle at any instant; half-open intervals extended by the buffer; end + buffer = next start accepted, one minute less refused (`OVERLAP`) | vehicle lock + domain classification + exclusion constraint (last guard) |
| BR2 | simultaneous bookings of a department never exceed quota; N accepted, N+1 `QUOTA_EXCEEDED`; lowering keeps existing bookings; adjacent not simultaneous; buffer excluded | department lock (`lockQuota`) + peak computed in the domain |
| BR3 | duration at most the organization's maximum (default 120); +1 minute `MAX_DURATION` | request policy, before any lock |
| BR4 | allocated to the user's organization, requested type, available; battery at least the minimum **only for "now"** at booking | availability filter |
| BR8 | immediate use is a booking starting now with a bounded end | same path with `start = now` |
| BR17 | other organizations' data invisible | RLS, 404 |
| BR19 | department stored at acceptance, never changed | `bookingDepartmentOf` read under the account lock |
| BR20 | filter eligibility; group gaps >=60 min (including unlimited) ahead of <60 min; group 1 sorts by fresh battery then gap, group 2 by gap then fresh battery; preserve deterministic ties | `Availability.assign` → shared `VehicleSelector` |
| BR22 | turnaround buffer per organization, default 10 min | stored `blocked_until` |
| BR26 | start at most 30 days ahead | request policy |

## 5. Functional requirements

- **FR-001** `POST /api/v1/bookings` creates a `CONFIRMED` booking from hub, type, start and duration, with an optional destination hub that is only stored. *(Jira AC1; FR-U2; UC2; [OFF])*
- **FR-002** First filter by all existing FR-007 eligibility rules. Let the previous-booking gap be `request.start - previousBooking.end_at` (no previous booking = unlimited); do not use `previousBooking.blocked_until` for the ranking gap. Group eligible candidates at >=60 minutes (including unlimited) ahead of <60 minutes. Group 1 sorts by fresh battery descending then gap descending; group 2 by gap descending then fresh battery descending. Stale/unknown battery handling and deterministic ties (ordinal `identifier`, then id) remain. The fixed 60-minute threshold is not configurable and is not an eligibility rule. This shared `VehicleSelector` is used by creation and reassignment. Candidate input order cannot affect the result. *(PO decision revision 2, 2026-12-16; independent QA review pending.)*
- **FR-003** Reject `durationMinutes` above the organization's maximum with `MAX_DURATION`; accept equal. *(BR3 [OFF]; status [PROP].)*
- **FR-004** `start` is `"now"` or an ISO-8601 instant **with an offset**. It must not be in the past and not later than `now + 30 days` (exactly 30 days accepted). Instants are stored as `timestamptz`; `end = start + minutes` is an instant addition; the injected `Clock` supplies every "now"; values are truncated to microseconds before comparing and storing. *(BR26 [OFF]; details PO-approved under RQ-16.)*
- **FR-005** The booking's department is `bookingDepartmentOf(subject)` read inside the transaction after the account lock. Quota is enforced against `DepartmentQuota.effectiveQuota` obtained from `lockQuota`, by peak simultaneity of the unbuffered `[start, quota_end)` of `CONFIRMED` and `STARTED` bookings of that department, including the request itself. *(BR2, BR19 [OFF]; effective quota XD-07 [XD].)*
- **FR-006** A vehicle with an active booking whose `[start, blocked_until)` meets `[start, end + buffer)` of the request is not assignable. The buffer is the organization's value at acceptance, stored as `blocked_until`. *(BR1, BR22 [OFF]; the freeze at acceptance is [XD-09], RQ-03 PO-approved.)*
- **FR-007** A vehicle is assignable only if, **under its row lock**: same organization as the user; its catalogue type matches the requested type; there is no department-level type eligibility in MVP; `active`; state not `MAINTENANCE` or `RETIRED`; `currentHub` is the requested hub; not in relocation transit; and, only when `start` is immediate (`"now"` or within `immediateWindow`, closing `now + 1s` BR4 bypass — PO-approved `RQ-16`), a fresh reading with battery at least `UseRules.minBatteryPercent`. A future start has no battery or prediction rule. *(BR4, BR17, BR26, ADR 0013 [OFF]; D-02 extension to immediate use [PROP].)*
- **FR-008** One pure function, `RefusalClassifier`, decides every "no vehicle" refusal for create, WW-31's change and WW-87's `POST /trips`; first match wins, after FR-014: `QUOTA_EXCEEDED`; else, if no vehicle is ranked, `OVERLAP` when at least one candidate's only failing rule is `TIME_CONFLICT` (buffer included), otherwise `VEHICLE_UNAVAILABLE`. SQLSTATE 23P01 after the classifier accepted is also `OVERLAP` and is alerted. *(BR1 [OFF]; RQ-01 PO-approved.)*
- **FR-009** Every refusal rolls back the transaction: no booking row, no vehicle change, no history entry. The refusal body carries `alternatives` (next free start; other hubs for vehicle refusals) computed afterwards through the availability service (contract text in WW-29, code in this story's first PR). *(AC3, AC7 [OFF]; alternatives owned by WW-29.)*
- **FR-010** Create runs in one transaction with the lock order of plan.md §3. No external call (Stripe, HTTP, MQTT) is made while a lock is held.
- **FR-011** `GET /bookings?mine=true` and `GET /bookings/{id}` return only the caller's rows; anything else is 404. *(AC1, AC8.)*
- **FR-012** Optional `Idempotency-Key` (format `[A-Za-z0-9_-]{1,64}`): same key and fingerprint from the same subject returns the original booking (200, `Idempotent-Replayed: true`); same key with another body or route is 409 `IDEMPOTENCY_KEY_REUSED`; refusals are never stored; logs carry only a hash of the key. *([PROP], RQ-08.)*
- **FR-013** The account row is locked `FOR SHARE` first and must be `ACTIVE`, else 409 `ACCOUNT_DEACTIVATED` (a plain deactivated token never gets here: 403 `ACCESS_DENIED` from the role gate). *(XD-17; needs A5.)*
- **FR-014** Order of decision *(aligned with FR-005)*: auth → body syntax → field validation + key format (with `Idempotency-Key`, fast read-only replay lookup before `MAX_DURATION`/`start in past`/`lockQuota`) → `hub`/`destinationHub` (404) → transaction: `account FOR SHARE` + `EMPLOYEE` role check → `bookingDepartmentOf` → `lockQuota` (`org FOR SHARE -> dept UPDATE`) → re-read `rulesFor(org) → in-tx replay recheck → `MAX_DURATION` + `"start in past"` → quota → vehicles.
- **FR-015 [PROP]** Implement `PersonBookingsPort` with one `PersonBookingsAdapter` and `BookingCancellation.cancelAllOf`. Keep the legacy `VehicleBookingsQuery` adapter for compatibility; WW-33 relocation start consumes the new `booking.api.BookingRelocationReassignment` atomic operation instead. *Origin:* D-10 (PR #80), XD-15b (PR #102), PO Q2/XD-11/XD-17 (PR #117); `PersonBookingsPort` is required by architecture tests.
- **FR-016 [PROP]** Own the booking side of reassignment: operation, listener and recovery sweep (contracts/booking-reassignment.md). *Origin:* XD-11 (PR #102), D-17 (PR #80). Agreed with Francisco and Nuno: not yet.
- **FR-017 [PROP]** Publish the quota-usage read with the same predicate as FR-005 (contracts/booking-ports.md §3). *Origin:* WW-24 contract, XD-22 pending. Agreed with Francisco: not yet.
- Jira WW-30 says: "Out of scope: … changing or cancelling (WW-31)". FR-015..FR-017 are the parts of cancellation and reassignment that the build forces or that other stories wait for; the user's cancel endpoint and modify stay WW-31.
- **FR-018** Store the acceptance snapshot (data-model.md §4); only the XD-09 columns depend on a pending decision.
- **FR-019** A refused request, a lock timeout (503) or a rollback leaves no partial state. A booking never changes a vehicle's operational state.
- **FR-020** UI (Proposed UX, RQ-24): an employee reaches a confirmed booking in at most 3 screens counted from the first authenticated view (home, booking form with live availability, confirmation; the identity-provider sign-in is not counted, RQ-24); a refusal is shown on the form with the proposed alternative applied in one action; the screens have no critical or serious axe violation at WCAG 2.2 AA (QA Manual gate; moderate and minor are reported, zero is a target) and work by keyboard. *(SLO8 [OFF].)*
- **FR-021** Metrics (plan.md §8): decisions by outcome, exclusion-constraint violations (must stay 0), lock waits.

## 6. Edge cases
- Start now with two requests in the same microsecond: both valid; the vehicle and quota locks decide.
- A booking whose interval crosses a DST change: durations are minutes of elapsed time; stored instants are unaffected.
- Duration 0, negative, fractional, or above `int`: 422 `VALIDATION_FAILED`.
- A vehicle booked, then moved to another hub before the start: the sweep reassigns or keeps it with a derived warning (XD-11).
- Quota 0 or restricted-everything department: every request is refused (`QUOTA_EXCEEDED` or `VEHICLE_UNAVAILABLE`), the former first.
- Employee moved to another department between two requests: the earlier booking keeps the old department (BR19); the account lock orders a move and a booking.
- A hub with every vehicle currently out (`currentHub` null): a future booking is refused, returns are not predicted (D-05; RQ-06).
- Several bookings by one person at the same time: no rule found; allowed (RQ-07).
- Rule change between the rules read and the insert: the booking is valid under the version it read and stores that version.
- A vehicle deallocated while it has `CONFIRMED` bookings: out of scope here (WW-91); recorded as a risk.

## 7. Dependencies and ownership

| Needs | Provided by | State |
|---|---|---|
| hubs, `currentHub`, `HubCapacity` | WW-105 | integrated on `origin/main` (PR #109) |
| `UseRulesApi` (rules, `lockQuota`) | WW-23 | dependency branch; isolated composition |
| `bookingDepartmentOf`, `PersonBookingsPort` declaration | WW-22 | dependency branch; isolated composition |
| account row and status | WW-86 | dependency branch; A5 shared lock API present in the composition |
| `VehicleWithdrawn`, vehicle lifecycle | WW-91 | in C |
| `VehicleBookingsQuery` (legacy query) and relocation consumer | WW-33 | dependency branch; consumer compatibility validated in isolated composition |
| freshness (BR5) | WW-117 | in C, no consumer yet |
| availability contract text and HTTP route | WW-29 (`branch WW-29-availability-search`) | code in this story's first PR, RQ-14 |
| candidate reads A1, A8; `AccountGuard` A5 | fleet and organization (Francisco approves), WW-30 implements A1/A8 | proposed |

**Who owns query, cancellation and reassignment of bookings.** *Query:* availability core and alternatives, WW-29 contract (code once); "my bookings" and by-id reads, usage read and `BookingRelocationReassignment`, WW-30. *Cancellation:* the domain operation `Booking.cancel` and the person-unavailable path (port), WW-30; the user's cancel endpoint, WW-31; voiding a pending hold, WW-87. *Reassignment:* operation, listener, sweep, WW-30; the triggers, WW-91, WW-28, WW-32; the start swap, WW-87. *Modify:* WW-31. *Quota and availability have one mechanism each*: `lockQuota` plus the peak policy, and the availability service.

Integration status on 2026-12-15: WW-105 is integrated on `origin/main`; WW-23, WW-22, WW-86 and WW-33 remain dependency branches for the local composition. A current-main rebase/merge and final CI are still integration gates. Among the Booking/Trip stories **WW-30 merges first**: any `booking..` class fails ArchUnit until both ports are implemented (`ArchitectureTest.java:115-154`), so WW-29, WW-31, WW-87 and WW-88 follow (build order WW-30 → {WW-29, WW-31, WW-87} → WW-88; WW-85 independent). Jira WW-30 says "depends on WW-105, WW-23, WW-29" and "WW-91 is not needed first", and links WW-29 as blocking WW-30; this spec contradicts both (it builds the availability core and the `VehicleWithdrawn` listener). Resolver: Afonso with Francisco (RQ-14, RQ-18); recommendation: the listener lands with whichever of WW-30/WW-91 merges second, and the Jira ACs need only the sweep. The migration is re-numbered at rebase.

## 8. Scope and exclusions
Out: start/end of trips, deposit, Stripe (WW-87, WW-88); modify and cancel endpoints (WW-31); search endpoint (WW-29); extension of a trip in progress (BR26; no story owns it: Jira WW-31 and WW-88 scope); no-show release and window opening (WW-87); overtime (WW-118); a `Trip`; changing vehicle state; destination-hub rules; notifications.

## 9. Security and tenant isolation
EMPLOYEE only. Tenant scope is bound before the transaction (`TenantTransactionManager`, scope read at `doBegin`). `booking` has `ENABLE` + `FORCE` row-level security with a policy like V7/V12/V14/V19, tested with a non-superuser role and two organizations. Foreign ids answer 404 and never reveal existence. Jobs list in a short system-scope read-only transaction and process each row in a transaction opened under that row's organization (XD-16; contracts/booking-reassignment.md). System scope is not authorization. No secrets, no real data; synthetic fixtures only. `findByIdForUpdate` and telemetry reads open **system** scope but inside an open transaction the caller's RLS binding wins: they must never widen a caller's scope (`TenantTransactionManager.doBegin` binds the scope once).

## 10. Pending decisions (full text: review-questions.md)

| Id | Decision | Owner |
|---|---|---|
| RQ-01 | `OVERLAP` versus `VEHICLE_UNAVAILABLE` for a time-blocked vehicle | **Decided:** `OVERLAP`, PO confirmed; QA corrects Xray WW-111, WW-112, WW-114 (RQ-28) |
| RQ-02 | HTTP status of `MAX_DURATION` (422; XD-14 allows specific validation codes) | **Decided:** approved by PO on PR #123 comment #7744042452; consolidated in #102 comment #7744043540 |
| RQ-03 | XD-09 snapshot values and no-show deadline `min(start + no-show, end)` | **Decided:** approved by PO |
| RQ-04 | XD-22 quota after early return | PO |
| RQ-05 | XD-11 no equivalent vehicle | PO |
| RQ-06 | Future booking when all vehicles of the hub are out | PO |
| RQ-07 | One person, overlapping bookings | PO |
| RQ-08 | `Idempotency-Key` | developers, QA |
| RQ-10 | PersonBookingsPort semantics and interim `hasActiveTrip` | Francisco, PO |
| RQ-12, RQ-13 | fleet and account API additions | Francisco |
| RQ-14 | availability contract text (WW-29), code in WW-30's first PR, Jira link | Afonso (WW-29), team (Jira) |
| RQ-16 | Horizon and start details per specification | **Decided:** approved by PO |
| RQ-21 | XD-21 ranges | PO, QA |
| RQ-18 | sweep ownership/event boundary; relocation reassignment modes and XD-17 order decided on PR #117 | remaining sweep boundary: Francisco, Nuno |
| RQ-22 | status names | Francisco/Nuno, PO |
| RQ-20, RQ-23, RQ-24 | TLA+ pilot; SLO1 workload; UI ownership and screen count | QA, Afonso |
| RQ-26 | peak reading of BR2 and the decision order | QA |
| RQ-27 | vehicle type names (`ELECTRIC_BIKE` vs Xray `E_BIKE`) | QA, Francisco |
| RQ-28 | Xray corrections: WW-110 fixture, WW-111/112/114 codes, splits | QA |
| RQ-29 | roles other than EMPLOYEE | PO |
| RQ-30 | composite foreign keys; per-subject limit on refusals | Francisco, Nuno |
| RQ-31 | re-allocating a vehicle with live bookings | Francisco |

## 11. Success criteria
- **SC-001** Every Jira AC maps to a planned Test (traceability.md); the gaps are named.
- **SC-002** 200 concurrent attempts on the last vehicle and on the last quota slot end with exactly one acceptance and 0 overlaps, 0 overruns in the committed rows (SLO4).
- **SC-003** `POST /api/v1/bookings` p95 < 500 ms and error rate < 1 % at 50 users for 5 minutes, mixed organizations (SLO1; expected refusals counted separately).
- **SC-004** BR1, BR2, BR3, BR22 have a verified RED then GREEN commit pair; PIT on `booking.domain` meets the QA Manual goal (≥ 80 % mutation, ≥ 90 % line, ≥ 85 % branch for critical modules); surviving mutants reviewed.
- **SC-005** Journey in at most 3 screens with no critical or serious axe violation (SLO8, T8).
These are objectives of planned tests, not results.

## 12. Requirement origin

| Requirement | Origin |
|---|---|
| FR-001, FR-002, FR-011 | Jira AC1; FR-U2; UC2; BR20; AC8 |
| FR-003 | BR3; Table 3.1; Jira AC2 |
| FR-004 | BR26; BR8; ADR 0003 (timestamptz); WW-45 sc.6 |
| FR-005 | BR2, BR19; ADR 0003; XD-07, XD-08 |
| FR-006 | BR1, BR22; ADR 0003; Jira AC4 |
| FR-007 | BR4, BR17; ADR 0013; D-02/P-3; Jira AC6 |
| FR-008, FR-009 | UC2; BR1; Jira AC3, AC7; ADR 0016 |
| FR-010, FR-013, FR-014 | XD-17; ADR 0003; FR-014 order is [PROP], RQ-26 |
| FR-012 | engineering proposal of this spec (no official text); RQ-08 |
| FR-015..FR-017 | D-10 (PR #80; the code javadoc spells it DEC-10); XD-15b, XD-11 (PR #102); D-17; WW-33 Q2; WW-24 contract; `ArchitectureTest` |
| FR-018 | XD-09; BR19 |
| FR-020 | SLO8; Jira Tests (Playwright, axe) |

## 13. Verification strategy (summary; test-strategy.md)
Independent test design before implementation with QA-approved oracles; TDD RED/GREEN (QA Manual T6) for BR1/BR2/BR3/BR22; Testcontainers PostgreSQL; 200-attempt race (SLO4); jqwik; PIT on `booking.domain`; PICT for WW-113 (T7); metamorphic and stateful tests; Playwright + axe (T8); k6 for SLO1. TLA+ only as a narrow, non-blocking pilot if QA agrees.

## 14. Approval status
Approved by PO as recorded in `ai-log.md`; implementation and verification status are recorded in `tasks.md` and `handoff.md`.
