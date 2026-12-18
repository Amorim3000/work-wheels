> Status: **Draft / Pending independent approval.** Original preparation: Francisco Correia, 2026-12-13. Updated 2026-12-18. Individual PO decisions on PR #124 are approved; this spec, the plan and the QA oracles are **not**. Implemented on 2026-12-18 under an explicit development authorization from Francisco (see [handoff.md](handoff.md)); that authorization is **not** PO, oracle or QA approval.

# Feature Specification: WW-31 — Modify or cancel a booking

**Feature branch:** `WW-31-modify-cancel` | **Base:** `origin/main` 20e7711 | **Created:** 2026-12-13
**Input:** Jira [WW-31](https://work-wheels-tqs.atlassian.net/browse/WW-31) (description updated 2026-12-01), umbrella Xray Test WW-46, Product Specification (Google Doc, baseline of 27 Nov 2026; repository copy `doc/content/requirements/product-baseline.md`) FR-U5, UC5, BR1, BR2, BR3, BR9, BR19, BR20, BR21, BR22, BR26; repository story `doc/content/requirements/user-stories/us11.md`; ADR 0003, 0010, 0013, 0016; decisions D-09, D-10, D-14, D-17, P-4 (PR #80, merged 2026-12-15) and proposals XD-09, XD-11, XD-14, XD-15b, XD-15c, XD-17, XD-22 (PR #102, closed without merge; decisions cited individually).

Employees can change the start or duration of a future booking, or cancel it, to free the vehicle for colleagues. This story owns the **change** and **cancel** use cases and their REST contract. WW-30 owns the booking aggregate, its table and the lock order; this story reuses them and adds no table.

## How to read the labels

Each statement carries one provenance. **Official**: Product Specification, accepted ADR on main, Jira AC. **Recorded PO decision**: D-xx/P-x written in Jira WW-107 by Afonso Amorim and in PR #80, merged 2026-12-15. **Proposal**: XD-xx in PR #102, "pending PO approval". **Engineering (Proposed)**: written here, needs the owner named next to it. **Contract**: developer-to-developer, needs the other developer's agreement. The PO decisions recorded in [review-questions.md](review-questions.md) are approved individually; formal spec/plan and independent QA approval remain pending.

## Actors and permissions

| Actor | May | May not |
|---|---|---|
| Employee (owner of the booking) | change start or duration of own `CONFIRMED` booking before its start; cancel own booking until the trip starts | change or cancel anyone else's booking; change hub, vehicle type or destination (cancel and book again) |
| Client Manager, Fleet Manager, Operator, Technician, Admin | nothing on this API (403 `ACCESS_DENIED`) | no manager-initiated cancel is specified by any source; not designed here |
| System (account deactivation, role removal) | cancel all of a person's bookings that have no trip, through `PersonBookingsPort` | cancel a started booking |

Business roles come from local memberships on every request (XD-15d, proposal). A deactivated token has no active membership and gets 403 `ACCESS_DENIED` from the role gate; 409 `ACCOUNT_DEACTIVATED` applies to PATCH if deactivation wins the account-lock race. Cancel performs the request role gate but takes no account lock; a previously admitted cancel may race with deactivation and must safely replay (Q15(a)).

## User scenarios and testing

### User Story 1 — Cancel a booking (Priority P1)

Marta booked tomorrow 14:00–15:00. Her plans change; she cancels. Her department's slot and the vehicle are free for colleagues, nothing is charged, and pressing cancel twice does nothing more.

**Why P1:** it is the core of Jira AC1 and AC5 and the path every other cancellation (deactivation, role removal) reuses.
**Independent test:** one booking, one cancel, then a colleague books the same vehicle and slot.

1. *(AC1, official BR9)* **Given** Marta's `CONFIRMED` booking of vehicle V, tomorrow 14:00–15:00, and her department at quota 1 of 1 at that time, **When** she cancels it, **Then** the answer is 200 with status `CANCELLED`, the department's usage at 14:00 is 0, V can be booked by a colleague for the same interval, and no ledger entry exists.
2. *(AC5, official)* **Given** the booking of scenario 1 was cancelled and a colleague then booked V and the slot, **When** Marta repeats the cancel, **Then** the answer is 200 with the same body as the first, the colleague's booking, the department usage and V's state are unchanged.
3. *(AC5, concurrency)* **Given** a `CONFIRMED` booking, **When** 50 identical cancel requests arrive at once, **Then** exactly one performs the transition, 49 get the same 200 body, and the quota and the vehicle are released once (one `CANCELLED` row write, one vehicle release effect).
4. *(PO decision, Q1)* **Given** a booking for 14:00 with the start window open at 14:05 and no trip (for example an immediate-use booking whose deposit was refused, D-03), **When** the owner cancels, **Then** it is `CANCELLED` and the vehicle goes from RESERVED to AVAILABLE (after WW-87, which owns the reservation).

### User Story 2 — Change start or duration atomically (Priority P1)

Marta moves her booking from 14:00–15:00 to 15:00–16:30. The system treats the new interval like a new booking, and either applies it completely or leaves the old booking untouched (D-09).

**Independent test:** one booking and a second booking of a colleague on the same vehicle; try valid and conflicting changes and compare the row before and after.

1. *(AC2, valid)* **Given** a future `CONFIRMED` booking and a free interval within quota, maximum duration and horizon, **When** the owner changes `start`, `durationMinutes` or both, **Then** 200, the booking keeps its id, owner and department, and has the new interval; usage is counted on the new interval only.
2. *(AC2, self excluded)* **Given** a booking 14:00–15:00 (vehicle blocked until 15:10), **When** the owner moves it to 14:10–15:10, **Then** it is accepted: the booking never conflicts with its own old interval or buffer.
3. *(AC2, refusal; BR1, BR22)* **Given** another booking of the same vehicle ending at 10:00 and a 10-minute buffer, **When** the owner moves a booking to start at 10:09, **Then** the same vehicle is refused unless another vehicle fits (scenario 6); at 10:10 it is accepted. When no vehicle fits and at least one candidate fails only on time (buffer included), the refusal is 409 `OVERLAP` (official BR1, decided by WW-30's `RefusalClassifier`); otherwise 409 `VEHICLE_UNAVAILABLE`. A quota refusal comes first.
4. *(AC2, refusal; BR2)* **Given** department quota 2 and two other bookings covering 10:30, **When** the owner moves a third booking to cover 10:30, **Then** 409 `QUOTA_EXCEEDED`; to 11:00 (adjacent, not simultaneous) it is accepted.
5. *(AC2, refusal; BR3)* **Given** maximum duration 120, **When** the owner sets 120 minutes, **Then** accepted; 121 is refused with 422 `MAX_DURATION` (code official, BR3; status per WW-30's `rest-bookings.md`).
6. *(AC2, vehicle choice; BR20)* **Given** the current vehicle is not free for the new interval but another vehicle of the same hub and type is, **When** the owner changes the interval, **Then** the booking moves to that vehicle (best by BR20) and the response carries the warning `VEHICLE_CHANGED`. If no vehicle fits, 409 `OVERLAP` or `VEHICLE_UNAVAILABLE` as in scenario 3.
7. *(AC2 and D-09, original unchanged)* **Given** any refusal in scenarios 3–5, **When** the answer is returned, **Then** every column of the booking, its vehicle and the department usage are exactly as before (including `version`).
8. *(BR26)* **Given** today, **When** the owner moves the start to 30 days ahead, **Then** accepted; 30 days and 1 second is 422 `VALIDATION_FAILED`.
9. *(BR19, XD-08)* **Given** Marta moved to another department after booking, **When** she changes the booking, **Then** the quota is checked against the department stored on the booking, not her current one.

### User Story 3 — Protect started trips and other people's bookings (Priority P1)

1. *(AC3, official BR9)* **Given** a booking whose trip is in progress (booking `STARTED`, trip `IN_PROGRESS` or `OVERDUE`), **When** the owner cancels or changes it, **Then** 409 `BOOKING_IN_PROGRESS` with a detail that tells the user to end the trip instead and the `tripId`; nothing changes.
2. *(AC4)* **Given** a booking of another employee of the same organization, **When** Marta tries to change or cancel it, **Then** 404 `BOOKING_NOT_FOUND` with no data of the booking (Q7, approved).
3. *(AC4, tenant)* **Given** a booking of another organization, **When** Marta tries the same, **Then** the answer is identical to an unknown id (404, same body apart from `instance`).
4. *(AC4, role)* **Given** a user without the `EMPLOYEE` role, **When** calling either route, **Then** 403 `ACCESS_DENIED`.
5. *(states)* **Given** a booking that is `CANCELLED`, `RELEASED` or past its start, **When** the owner tries to **change** it, **Then** 409 `BOOKING_CANCELLED`, `BOOKING_RELEASED` or `BOOKING_WINDOW_OPEN`. A **cancel** of a `RELEASED` booking is 409 `BOOKING_RELEASED` (nothing is owed, BR21).

### User Story 4 — Cancellation caused by deactivation or role removal (Priority P2)

Francisco's account administration (WW-86 deactivation, WW-22 removal of `EMPLOYEE`) cancels a person's bookings through `PersonBookingsPort.cancelBookingsWithoutTrip`. WW-30 ships the adapter and `BookingCancellation.cancelAllOf` (ArchUnit forces it into its first PR); this story adds `cancelOne` on the same per-booking step and owns the tests (D-10; XD-15b and XD-15c approved).

1. *(D-10)* **Given** a person with two future bookings and one booking in its open window with no trip, **When** the account is deactivated, **Then** all three are `CANCELLED` in the deactivation transaction, usage is released, vehicles released, the method returns 3, and a repeat returns 0.
2. *(D-10 refusal)* **Given** the person has a trip in progress, **When** deactivation is attempted, **Then** the caller refuses with `409 ACTIVE_TRIP` before any cancellation (the check `hasActiveTrip` is WW-87's; the refusal is WW-86's).
3. *(XD-15c)* **Given** a person loses the `EMPLOYEE` role, **When** the role change commits, **Then** the same cancellation runs in the same transaction. If an active trip prevents immediate removal, WW-22 offers scheduling for the end of the trip; the cancellation runs when the scheduled change actually commits, not when it is scheduled.

### User Story 5 — Interplay with no-show, withdrawn vehicles and pending deposits (Priority P2)

1. *(BR21)* **Given** the no-show job and the owner's cancel at the deadline, **When** both arrive, **Then** exactly one wins: `CANCELLED` or `RELEASED`; the loser answers per its own contract and no deposit is held on either.
2. *(ADR 0013)* **Given** the booking's vehicle was deactivated or put in maintenance, **When** the owner cancels, **Then** it succeeds; **When** the owner changes the interval, **Then** the booking is re-assigned to an equivalent vehicle if one fits.
3. *(P-4, after WW-87)* **Given** the owner presses start and the deposit hold is still pending (trip `STARTING`), **When** the owner cancels, **Then** the booking is `CANCELLED`, the trip `START_FAILED`, and the hold is released exactly once (`Deposits.requestRelease`).

## Edge cases

- Cancel at exactly `start_at`: the window is open from that instant; cancel succeeds while the booking is still `CONFIRMED` and no trip has started (Q1).
- A change with neither field, a start that is `"now"` or in the past, a duration of 0 or negative: 422 `VALIDATION_FAILED` with `fields`. A change to the same values is a no-op: 200, nothing written, `version` unchanged.
- Shortening while the department is already above its quota (the PO lowered it; BR2 keeps existing bookings): Q6 requires skipping quota re-validation when the new usage interval is wholly contained in the old one; other admission checks still apply.
- Maximum duration lowered after booking: the change is checked against **current** rules (XD-09), so a 120-minute booking cannot be edited to 90 minutes while the limit is 60. Cancel is always allowed.
- The vehicle type and department stay fixed; per-department type eligibility is not in the MVP (PO decision in [PR #111](https://github.com/Amorim3000/work-wheels/pull/111#issuecomment-7697012157)). Live vehicle state, faults, telemetry and hub constraints still apply.
- Clock: every boundary decision uses one `now` read from the injected clock after the booking row lock is granted.
- Deleted department with live bookings: not defined by WW-22. If the quota lock cannot find the department, a change is refused with 409 and logged; cancel takes no department lock and still works.
- Daylight saving and offsets: instants are stored as `timestamptz`; the API accepts ISO-8601 with offset and keeps the real instant.
- Booking `STARTED` whose trip already ended: the booking has no terminal status in the proposed design; cancel returns 409 `BOOKING_ALREADY_USED` (Proposed, Q13); the booking stays `STARTED` after the trip and the trip is read through WW-87's `TripReads`.

## Requirements

### Functional requirements

- **FR-001** An owner may cancel a `CONFIRMED` booking; it becomes `CANCELLED`, free of charge, and no longer counts toward the department quota or blocks the vehicle (BR9, AC1).
- **FR-002** Releasing quota and vehicle happens exactly once: the status change is the release (quota usage is derived from `CONFIRMED`/`STARTED` rows; there is no counter), and the vehicle release is idempotent (AC1, AC5).
- **FR-003** Cancelling an already `CANCELLED` booking returns 200 with the same body and has no effect (AC5).
- **FR-004** A booking whose trip is in progress cannot be cancelled or changed; the answer tells the user to end the trip (BR9, AC3).
- **FR-005** Cancel is allowed until the trip starts, including the open start window (PO decision, Q1; BR9 only forbids cancelling a booking in progress, "free before start" is Jira AC1/UC5).
- **FR-006** An owner may change `start`, `durationMinutes` or both of a `CONFIRMED` booking whose start has not been reached; the new start is strictly in the future (Proposed, Engineering).
- **FR-007** A change re-validates the **entire** new interval as a new booking would, excluding the booking itself: vehicle availability including the turnaround buffer, department quota by maximum simultaneity (except a contained interval, Q6), maximum duration, 30-day horizon (D-09, BR1, BR2, BR3, BR22, BR26).
- **FR-008** A change is atomic: if any check fails, nothing is written and the original booking is unchanged (D-09, AC2).
- **FR-009** A change keeps the current vehicle when it is free for the new interval; otherwise it selects the best equivalent vehicle of the same hub and type by BR20 and D-17, or refuses (BR20).
- **FR-010** A change uses the department and vehicle type stored on the booking, never the owner's current department (BR19, XD-08, XD-09).
- **FR-011** A change is admitted under current rules (D-09). The planned re-snapshot freezes admission values on success, never on refusal; retain original department and type. XD-09 is approved and `BookingDeadlines.noShowDeadline` must use `min(start + noShow, end)`. Confirm the precise change-specific snapshot contract with WW-30 (Q12); no per-department type deny-list.
- **FR-012** Only the owner may change or cancel; another user's or another organization's booking is indistinguishable from an unknown id (AC4, ADR 0016, XD-14).
- **FR-013** Both routes enforce the current `EMPLOYEE` role at the request gate; a deactivated token gets 403 `ACCESS_DENIED`. PATCH acquires account `FOR SHARE` and returns 409 `ACCOUNT_DEACTIVATED` if deactivation wins that race. Owner cancel takes no account lock (Q15(a)); a concurrently admitted cancel and deactivation serialize on the booking, release once and replay without changes.
- **FR-014** `PersonBookingsPort.cancelBookingsWithoutTrip(subject)` (adapter and `cancelAllOf` in WW-30) cancels every `CONFIRMED` booking of the person (including open-window and `STARTING`-trip ones), in the caller's transaction, and returns the count; a repeat returns 0 (D-10, XD-15b, XD-15c).
- **FR-015** Cancelling a booking with a `STARTING` trip marks the trip `START_FAILED` and requests the release of its deposit hold exactly once with `Deposits.requestRelease(tripId, BOOKING_CANCELLED)` (P-4). Return 200 only after the cancellation and applicable durable `DEPOSIT_RELEASE` intent commit; Stripe availability is irrelevant to the response, and billing retries asynchronously and idempotently (Q19).
- **FR-016** Cancelling never fails because of the vehicle's state (inactive, in maintenance, relocating, retired).
- **FR-017** Refusals are Problem Details with stable codes; 401/403/404/409/422 as in the contract; no external call (Stripe) and no notification runs inside a transaction holding locks.
- **FR-018** Cancel and change write no hub data: a booking never held a hub place (hub capacity is not reserved by a booking).

### Business rules honoured

| Rule | Where |
|---|---|
| BR1, BR22 half-open intervals + buffer | FR-007; the exclusion constraint of WW-30 is the final safeguard |
| BR2 quota by simultaneity, adjacent intervals not simultaneous | FR-007 |
| BR3 maximum duration, +1 minute refused | FR-007 |
| BR9 in-progress booking cannot be cancelled | FR-004 |
| BR19 department fixed at acceptance | FR-010 |
| BR20 system chooses and may swap the vehicle | FR-009 |
| BR21 no-show release, no fee | US5.1 |
| BR26 horizon 30 days | FR-007; **extension of a trip in progress is excluded, see Scope** |

## Key entities

`Booking` (owned by WW-30): the columns this story reads and writes are `status`, `status_changed_at`, `cancel_reason`, `start_at`, `end_at`, `blocked_until`, `quota_end`, `no_show_deadline`, `vehicle_id`, the rule snapshot, `version`. Details: [data-model.md](data-model.md). `Trip` (WW-87) is only read, and a `STARTING` trip is failed on cancel.

```mermaid
stateDiagram-v2
    [*] --> CONFIRMED: create (WW-30)
    CONFIRMED --> CONFIRMED: change (this story, only before start_at)
    CONFIRMED --> CANCELLED: owner cancels (until trip starts)
    CONFIRMED --> CANCELLED: deactivation or role removal (port)
    CONFIRMED --> RELEASED: no-show (WW-87)
    CONFIRMED --> STARTED: trip in progress (WW-87)
    CANCELLED --> CANCELLED: cancel replay (200, no effect)
```

## Dependencies and contracts with other modules

Full text of what this story owns is in `contracts/`. Consumers and producers:

| Contract | Owner | This story is | Where |
|---|---|---|---|
| `PATCH /api/v1/bookings/{id}`, `POST /api/v1/bookings/{id}/cancel` | WW-31 | owner | [contracts/bookings-change-cancel-rest.md](contracts/bookings-change-cancel-rest.md) |
| `PersonBookingsPort.cancelBookingsWithoutTrip` | organization declares (WW-22/WW-86); WW-30 implements | adds `cancelOne` and the tests | [contracts/person-bookings-cancel-port.md](contracts/person-bookings-cancel-port.md) |
| Consumer expectations on fleet A2 `releaseReservation`, A5 `AccountGuard`, billing `Deposits.requestRelease`, WW-30 `Availability`, `VehicleSelector`, WW-87 clock job | fleet, organization, billing, WW-30, WW-87 | consumer | [contracts/cancel-and-change-dependencies.md](contracts/cancel-and-change-dependencies.md) |
| `UseRulesApi.lockQuota`, `rulesFor`; `FleetApi.findByIdForUpdate`; `Problems`; `TenantContext` | existing | consumer | plan.md |

Depends on WW-30 (Jira "is blocked by"; it merges first, because any `booking..` class fails ArchUnit until both ports exist). Trip-related parts require WW-87; implementation exists on draft #162 but is not on main. See [integration-notes.md](integration-notes.md) (18 Dec source inspection and current reuse deltas). All referenced booking classes, `fleet` additions and `billing` do **not exist on `origin/main` 20e7711**; the assumptions about WW-30, WW-87, WW-88 and WW-91 are listed in [review-questions.md](review-questions.md) as cross-story contracts to confirm.

## Scope and exclusions

**In scope:** the two use cases, the two routes, the cancel effect of the port, the lock sequences, the tests.

**Out of scope, with owner:**

| Item | Owner | Note |
|---|---|---|
| Creating bookings, availability, quota SQL, table, exclusion constraint, `BookingReassignment` | WW-30 | reused |
| Window opening, no-show release, start, `hasActiveTrip`, billing module, deposit reconciler | WW-87 | this story only creates the trigger "booking cancelled" |
| End trip, early-return quota shrink (XD-22) | WW-88 | |
| **Extension of a trip in progress (BR26 second sentence)** | **out of I4 and MVP (Q2, approved)** | not absorbed here; see below |
| Withdrawal and maintenance reaction (reassign, warn) | WW-30 operation; triggers WW-91, WW-28, WW-32 | this story only defines how change and cancel behave around it |
| UI for "My bookings" actions | follow-up, excluded from I4 (Q17) | the contract is API-first |
| Manager-initiated cancellation, cancellation fees, notifications | none | not in any source; no fee exists (BR9, BR21) |

### BR26 extension of a trip in progress: not silently absorbed

BR26's second sentence describes active-trip extension. The PO explicitly excluded this capability from I4 and the MVP ([Q2 decision](https://github.com/Amorim3000/work-wheels/pull/124#issuecomment-7698129847)). This is a recorded divergence from BR26, not a change to the authoritative Product Specification. No extension endpoint or executable acceptance test is in WW-31; the product/Jira/Xray owners must align their records.

## Security and tenant isolation

Every booking row has row-level security (ENABLE and FORCE, policy `booking_tenant`, XD-16, created by WW-30); the application filters by `organization_id` too. Ownership is enforced in the same statement that locks the row (`WHERE id = :id AND subject = :subject`), so a foreign id returns zero rows and the same 404 as an unknown id. Problem Details contain no personal data. State-changing browser calls need the CSRF token the BFF already requires (ADR 0014). No credentials, payments or secrets are involved; deposits are only voided through billing.

## Success criteria

- **SC-001** 50 simultaneous cancels of one booking produce exactly one transition and no duplicate side effect (one status write, one vehicle release, at most one `DEPOSIT_RELEASE` entry).
- **SC-002** After every refused change, the booking row is identical to its state before the request (all columns, `version` included) and no other row changed.
- **SC-003** Over 1,000 repeated interleavings of each pair in the concurrency list of [test-strategy.md](test-strategy.md), PostgreSQL reports no deadlock (SQLSTATE 40P01) and the database invariants hold: no overlapping `blocked` ranges per vehicle, per-department simultaneity never above the effective quota.
- **SC-004** Two-organization test: the response to another organization's booking id equals the response to an unknown id, except `instance`.
- No SLO exists for these routes (SLO1 measures `POST /api/v1/bookings` only); latency is recorded, not promised.

## Decisions and outstanding confirmations (full text in [review-questions.md](review-questions.md))

| Id | Owner | One line | Status / decision |
|---|---|---|---|
| Q1 | PO | May the owner cancel between `start_at` and the trip start? | Approved: yes (A) |
| Q2 | PO | Who owns extension of a trip in progress (BR26)? | Approved: out of I4 and MVP |
| Q3 / XD-15b | PO | Does deactivation also cancel open-window bookings? | Approved: yes (XD-15b) |
| Q4 / XD-15c | PO | Role removal cancels bookings and is refused during a trip | Approved; offer scheduling until trip end (WW-22 owns scheduling) |
| Q5 / XD-09 | PO | Which values a change stores: the admission values (text owned by WW-30 RQ-03) | XD-09 approved; confirm change-specific snapshot mapping in Q12 |
| Q6 | PO | A change that only shrinks the used interval skips the quota test | Approved: skip quota for contained interval |
| Q7 / XD-14 | PO, QA | Other employee's booking: 404 or 403 | Approved: 404; QA oracle review pending |
| Q8 / D-14 | PO, Francisco | WW-31 is in I4 despite the 29 Nov "stretch item" comment | Approved: I4; Jira comment correction pending |
| Q9 | Francisco | Cause parameter on `PersonBookingsPort` (the adapter is WW-30's) | add `cause`, else `PERSON_UNAVAILABLE` only |
| Q10 | Afonso (WW-87) | `requestRelease` covers holds already `SUCCEEDED` | Confirm |
| Q11 | Francisco (fleet) | A2 `releaseReservation(vehicleId)`, tolerant outcome | Confirm |
| Q12 | Afonso (WW-30) | `Availability` and quota SQL accept `excludeBookingId`; list shows cancelled | Confirm |
| Q13 | Afonso (WW-87) | `TripReads.productTripStatusOfBooking`; code `BOOKING_ALREADY_USED` | Confirm |
| Q14 | QA | Split WW-46; fix its wording | the 13 in-scope atomic Tests of [traceability.md](traceability.md) |
| Q15 | Afonso | Cancel account lock and modify organization lock | Q15(a) approved: no account lock on cancel; Q15(b) technical alignment pending |
| Q16 | XD-14 editors | XD-14 amendment: 422 also carries `MAX_DURATION` (BR3) | Amend |
| Q17 | Afonso, PO | UI in I4? | Approved: API only |
| Q18 | PO, QA | `OVERLAP` for a time-blocked change (WW-30 RQ-01) | Approved: OVERLAP; QA/Xray alignment pending |
| Q19 | Afonso | Cancel answers 200 while a deposit release is still owed | Approved: 200 after cancellation and durable release intent commit |
| Q20 | PO | Manager-initiated cancel (none today: 403) | Approved: out of I4 |
| Q21 | Francisco (iam) | CORS: `PATCH` not allowed cross-origin | Only if a cross-origin client is planned |

## Upstream decisions and their status

PR #80 merged on 2026-12-15; PR #102 closed without merge. The individual PO decisions are recorded in [review-questions.md](review-questions.md); formal independent review of WW-31 remains pending.

| Id | Status | What it gives WW-31 | If it changes |
|---|---|---|---|
| D-09 atomic change | Recorded, PR #80 merged | FR-007, FR-008. Usable. The WW-31 Jira description already quotes it. | Without atomicity AC2 still requires "original unchanged"; design unchanged |
| D-10 deactivation cancels future bookings, blocked by active trip | Recorded, PR #80 merged; Francisco's review says WW-86 already includes it | the port effect (FR-014) | If rejected, the port cancels nothing and WW-86 must refuse deactivation while bookings exist |
| D-14 WW-31 stays in I4 | Recorded, PR #80 merged | scope | Q8 |
| D-17 equivalent vehicle ("same organization, hub and type, allowed for the department, active and not in maintenance, ranked as in BR20") | "Previously answered"; content only quoted in XD-11 | FR-009 | the selector is WW-30's |
| P-4 pending hold when a booking ends without a trip | Recorded, PR #80 merged; PR #80 review question Q1 (Stripe lookups) unanswered | FR-015 (cancel is one of its two triggers; no-show is the other) | durable identity is a WW-87 contract |
| XD-15b open-window cancel at deactivation | Approved Q3; extends D-10 | port semantics already say "future and open window" | Q3: without it, the port skips open-window bookings and the no-show job releases them |
| XD-15c role removal cancels, refused during trip | Approved Q4 with scheduling | FR-014 caller 2 | Q4 |
| XD-09 booking keeps accepted conditions | Approved Q5; detailed mapping Q12 | FR-010, FR-011 | no per-department type eligibility in MVP |
| XD-11 reassignment, no equivalent vehicle | Proposal, pending PO | change/cancel behaviour around a withdrawn vehicle | cancel unaffected; change refuses |
| XD-14 status codes | Engineering, all developers | 404/409/422 split | Q7, Q16 |
| XD-17 lock order | Engineering proposal, developers must agree | plan.md | Q15 |
| XD-22 quota after early return | Proposal, pending PO | none directly (a `STARTED` booking is immutable here) | — |

Codes `BOOKING_IN_PROGRESS`, `BOOKING_ALREADY_USED`, `BOOKING_CANCELLED`, `BOOKING_RELEASED`, `BOOKING_WINDOW_OPEN`, `BOOKING_VERSION_CONFLICT`, `BOOKING_BUSY` and the warning `VEHICLE_CHANGED` are Proposed (engineering, owner Afonso, registry in WW-30); the Product Specification (§5.2) names only `QUOTA_EXCEEDED`, `OVERLAP`, `MAX_DURATION`, `VEHICLE_UNAVAILABLE`. The detail text "end the trip instead" is checked as intent, not as a literal string.

## Source contradictions found

1. Jira comment 10116 (2026-11-29, Francisco Correia): "moved to the backlog as a stretch item (D-14)". The description says "included in I4 by the Product Owner (D-14)", WW-107 D-14 says WW-31 stays in I4, and the sprint is I4. The comment is stale; the description prevails (Q8). Also label `mvp-should`, priority Medium, MoSCoW Should.
2. WW-46 has 6 scenarios for 5 Jira ACs: AC2 spans scenarios 2 and 3; none names the quota or maximum-duration refusal or the text "end the trip instead"; scenario 1 says "quota and capacity are released" although a booking holds no hub place (FR-018).
3. `us11.md` (repository) has 7 criteria, Jira has 5; the extra repo criteria 5–7 map to Jira AC4, AC5 and AC2.
4. D-10 says "future" bookings; the port javadoc and XD-15b say "future and open window".
5. BR26 is cited by the story and traced to WW-46, but no AC covers it (above).
6. Jira description "Design: reuse the booking transaction, locks and refusal codes from WW-30" versus the XD-17 table, whose "Modify booking" row has `account (shared) -> department -> booking -> vehicle` and no organization lock; the code takes the organization row `FOR SHARE` first inside `lockQuota` (plan.md §3).

## Requirement origin

| Requirement | Origin |
|---|---|
| FR-001, FR-002, FR-003 | Jira AC1, AC5; BR9; UC5; us11 criteria 1, 6 |
| FR-004 | Jira AC3; BR9; us11 criterion 4 |
| FR-005 | Approved Q1; BR21 and D-03 imply it; XD-15b |
| FR-006 | Jira description "change the start or duration of a future booking"; UC5; Engineering (new start in the future) |
| FR-007, FR-008 | Jira AC2; D-09; BR1, BR2, BR3, BR22, BR26; us11 criteria 2, 3, 7 |
| FR-009 | BR20; D-17; XD-11 |
| FR-010, FR-011 | BR19; XD-08; XD-09 |
| FR-012 | Jira AC4; ADR 0016; XD-14; us11 criterion 5 |
| FR-013 | XD-17; PO Q15(a); WW-86 (account SHARE only for PATCH) |
| FR-014 | D-10; XD-15b; XD-15c; `PersonBookingsPort` javadoc |
| FR-015 | P-4; ADR 0020 (PR #80) |
| FR-016 | ADR 0013; Engineering |
| FR-017 | ADR 0016; XD-14; XD-17 rule "no external call under locks" |
| FR-018 | `HubCapacity` "a decision is not a reservation" (`ref:origin/WW-105-hubs` organization api); Engineering |

## Verification strategy summary

Cucumber scenarios per Jira AC with `@REQ_WW-31`; unit tests on the pure domain (`Booking.cancel`, `Booking.reschedule`) with jqwik properties; Testcontainers PostgreSQL integration and concurrency tests (double cancel, cancel vs start, change vs create, change vs quota change, cancel vs create deadlock hunt); two-organization isolation test; port contract tests. Detail in [test-strategy.md](test-strategy.md). Test oracles are designed later by an independent designer in `test-design/` and need QA approval (QA Manual §2.3). Status of every test: designed at most.

## Approval status

| Item | State |
|---|---|
| This spec and plan | Draft / Pending independent approval; approver: none. Checkpoint 1 (QA Manual §2.3): the Product Owner approves spec.md and plan.md; QA approves the test oracles; the AI author, the story assignee approving their own proposals, and the co-preparing developer do not count as approval. Who the independent Product Owner is: pending. |
| D-09, D-10, P-4, D-14, D-17 | Recorded in PR #80, merged |
| XD-09, XD-15b, XD-15c; Q1, Q2, Q6–Q8, Q15(a), Q17–Q20 | Individual PO decisions recorded; QA approval still pending |
| Q9–Q13, Q15(b), Q16, Q21 (engineering); Q14, Q22 (QA) | **Open.** The implementation follows the proposals in [review-questions.md](review-questions.md); none is approved |
