> Status: **Draft / Pending independent approval.** Approver: none. Updated 2026-12-18 after implementation. `Q` ids are local to this spec. A **Proposal** is what the code does today and waits for the owner; it is not a decision.

# Review questions: WW-31

Decision source: [PR #124, 14 December](https://github.com/Amorim3000/work-wheels/pull/124#issuecomment-7697321646). Updated 2026-12-18. Unanswered engineering/QA questions remain open.

## Product (owner: PO; Afonso Amorim holds the PO role for the recorded decisions, so an independent confirmation is needed: Jira WW-107 comments 10120 and 10121 record the decisions, there is no separate PO approval artifact)

**Q1 Cancel between `start_at` and the trip start.** Approved 2026-12-14 (option A): owner cancel is free until the trip starts, including the open window.

**Q2 Who owns BR26 extension of a trip in progress?** Approved 2026-12-14: active-trip extension is outside I4 and MVP. No endpoint. Record divergence from BR26; product/Jira/Xray owner alignment pending. [Source](https://github.com/Amorim3000/work-wheels/pull/124#issuecomment-7698129847).

**Q3 / XD-15b.** Approved XD-15b: deactivation cancels future and open-window bookings without a started trip.

**Q4 / XD-15c.** Approved XD-15c: role removal cancels future/open-window bookings. Immediate removal is refused during an active trip; WW-22 offers scheduling until the trip ends; No leaves everything unchanged. [WW-22 decision](https://github.com/Amorim3000/work-wheels/pull/110#issuecomment-7697012817).

**Q5 / XD-09.** Approved XD-09 and `min(start + noShow, end)`. [WW-23 decision](https://github.com/Amorim3000/work-wheels/pull/111#issuecomment-7697012157) freezes accepted booking conditions; no departmental vehicle-type eligibility in MVP. WW-31 proposes current-rule admission and re-snapshot on successful change; confirm exact mapping with WW-30 (Q12).

**Q6 Shrink above a lowered quota.** Approved: skip quota test for a new usage interval wholly within the old one; all other applicable checks remain.

**Q7 / XD-14 Other employee's booking: 404 or 403.** Approved: 404 `BOOKING_NOT_FOUND` for any booking not owned by caller; 403 for role only. Independent QA oracle approval remains pending.

**Q8 / D-14 Scope.** Approved: I4, per D-14. Jira comment 10116 needs correction by its owner.

## Cross-story contracts to confirm (developers)

**Q9 Cause on `PersonBookingsPort` (Francisco).** WW-30 ships the single adapter and `BookingCancellation.cancelAllOf` in its first PR (ArchUnit forces it); WW-31 adds `cancelOne` and the tests. Today a deactivation and a role removal both store `cancel_reason = PERSON_UNAVAILABLE`. Splitting them needs a cause parameter on Francisco's port; if he agrees, WW-30 edits the CHECK before first release. `hasActiveTrip` is WW-87's (WW-30 answers from `STARTED` meanwhile).

**Q10 Deposit release for a `SUCCEEDED` hold (Afonso, WW-87).** `Deposits.requestRelease(tripId, BOOKING_CANCELLED)` inserts `DEPOSIT_RELEASE PENDING` for a `PENDING` or `SUCCEEDED` hold and never changes the hold row; confirm it is in WW-87's billing contract. Example: user presses start, Stripe authorises, user cancels before Tx2.

**Q11 `releaseReservation(vehicleId)` (Francisco, fleet A2).** Tolerant outcome (`RELEASED`, `NOT_RESERVED`, `NOT_APPLICABLE`), no `BookingRef`; booking calls it only when no other `CONFIRMED` booking of that vehicle has `start_at <= now`.

**Q12 `Availability`, quota SQL, booking body (Afonso, WW-30).** `excludeBookingId`, preserve stored type; use shared availability with live operational checks (no department deny-list in MVP), body `vehicle {id, identifier}`, list `GET /bookings` shows cancelled bookings. Source inspection: WW-30 now uses +5 minute future lead; confirm whether a PATCH retaining an unchanged start within five minutes must be refused. Confirm exact rule re-snapshot mapping on a successful change. See [integration-notes.md](integration-notes.md).

**Q13 Trip read for a `STARTED` booking (Afonso, WW-87).** `TripReads.productTripStatusOfBooking(bookingId)` under the booking lock; the booking stays `STARTED` after the trip, so no `COMPLETED` booking status. Confirm the code `BOOKING_ALREADY_USED`.

**Q15 Lock order text (Afonso).** (a) Approved 2026-12-15: owner cancel has no account SHARE lock, retains request role gate, and locks booking → trip → vehicle → ledger; compatible with concurrent deactivation. [Source](https://github.com/Amorim3000/work-wheels/pull/124#issuecomment-7744198765). (b) Open technical alignment: modify must include organization SHARE inside `lockQuota` before department UPDATE; register owner to align.

**Q16 `MAX_DURATION` and the other new codes (XD-14 editors).** The code name `MAX_DURATION` is official (BR3); 422 with `fields[{field:"durationMinutes"}]`, only after syntax checks passed. XD-14 says 422 is only `VALIDATION_FAILED` and needs one amendment. The codes `BOOKING_WINDOW_OPEN`, `BOOKING_IN_PROGRESS`, `BOOKING_VERSION_CONFLICT`, `BOOKING_CANCELLED`, `BOOKING_RELEASED` and `ACTIVE_TRIP` appear in no official source (only `ACTIVE_TRIP` in XD-14, pending); they are Proposed contract names, and the oracles for them are tagged `@contract_proposal` (status and content asserted, code in a comment) until the editors agree.

**Q18 `OVERLAP` for a time-blocked change (PO, QA; WW-30 RQ-01).** Approved: time-only conflicts use `OVERLAP`. QA must align Xray WW-111/112/114 and independently re-approve revised oracles.

**Q19 Cancel while a release is still owed (Afonso).** Approved 2026-12-17: return 200 after cancellation and applicable durable `DEPOSIT_RELEASE` intent commit, even if Stripe is unavailable. Billing processes/retries asynchronously and idempotently. [Source](https://github.com/Amorim3000/work-wheels/pull/124#issuecomment-7816824343).

**Q20 Manager-initiated cancel (PO).** Approved: manager-initiated cancellation is out of I4.

**Q21 CORS for `PATCH` (Francisco, iam).** `PATCH` and `Idempotency-Key` are not allowed cross-origin (`SecurityConfiguration` allows `GET, POST, PUT, OPTIONS`). The SPA is same-origin, so this matters only for a cross-origin browser client. Request, not a blocker.

## QA and Jira (owner: Francisco as QA owner)

**Q14** Split WW-46 into the 13 in-scope atomic Tests (retain historical split 7 as out-of-scope) of the independent design (traceability.md), correct "capacity" in scenario 1, state the expected code for scenario 5, remove or answer the "Q7 extension" note. Also reword AC2 to "the same rules as a new booking" (buffer, horizon, department, swap are not in the AC text; owner Afonso, QA). No Xray Test is created or edited by this spec.

**Q22 CSRF and abuse limits (QA, WW-85).** No scenario states that a cookie session without a CSRF token is refused on `PATCH` and `POST .../cancel`, nor a rate limit for these routes. Options: one scenario per route here, or one row per story route in WW-85's route registry matrix (recommended: the registry, so one place covers all booking routes). Example: a forged cross-site `POST /bookings/{id}/cancel` with the session cookie. Owner: QA.

**Q17 UI (Afonso, PO).** Approved: API first in I4; My bookings UI is a follow-up.

## Proposals for the open questions (AI-assisted, 2026-12-18, implemented but not approved)

| Q | Type | Who decides | Proposal (current behaviour) | If refused |
|---|---|---|---|---|
| Q9 | technical | Francisco | **Proposed for Francisco**: keep `PERSON_UNAVAILABLE` for deactivation and role removal; no cause parameter for now | add the parameter to the port and the `CHECK` |
| Q10 | technical | Afonso (billing) | `Deposits.requestRelease` already covers `PENDING` and `SUCCEEDED` holds (verified in the composed code); reuse it | change in billing, not in booking |
| Q11 | technical | Francisco (fleet) | **Proposed for Francisco**: call `releaseReservation` only when no other `CONFIRMED` booking of the vehicle has `start_at <= now`, checked under the vehicle lock | none foreseen |
| Q12 | technical + **product** | Afonso, PO | (a) `excludedBookingId` on the shared facts and queries; (b) a successful change takes all the current rule values again; (c) the 5-minute lead applies only when the start moves, so a booking about to start can still be shortened; (d) the maximum duration applies to every change | (c): validate the lead on every change (one condition in `ChangeBooking`) |
| Q13 | technical | Afonso | `IN_PROGRESS`, `OVERDUE` or no trip yet on a `STARTED` booking: `BOOKING_IN_PROGRESS` (+ `tripId` when there is one); otherwise `BOOKING_ALREADY_USED` | rename the code |
| Q15(b) | technical | Afonso | `lockQuota` (organization `SHARE`, then department) before the booking lock, as create does | move the lock in `ChangeBooking` |
| Q16 | technical | XD-14 editors | Codes as in the REST contract | rename |
| Q21 | technical | Francisco (iam) | **Proposed for Francisco**: keep same-origin SPA with no CORS changes | add `PATCH` to the allowed methods |
| Q14 | **QA** | QA owner | Split WW-46 into the 13 in-scope Tests of [traceability.md](traceability.md); state `BOOKING_NOT_FOUND` for scenario 5 | QA decides another split |
| Q22 | **QA** | QA | One row per route in the WW-85 route registry; this story already has one test that a browser session without the CSRF token gets 403 | add scenarios here |

## Found while implementing (owners to decide)

1. **`VEHICLE_CHANGED` shape** (Afonso): the WW-30 booking body has `warnings` as a list of strings, so the warning is the string `VEHICLE_CHANGED`, not the object the first contract draft had. The contract is updated.
2. **Current vehicle in use right now** (Afonso, PO): the change uses the same live eligibility as create, so a future booking whose vehicle is on a trip at this moment may be moved to another vehicle, or refused `VEHICLE_UNAVAILABLE`.
3. **Batch cancel reasons** (Afonso, WW-87): the port still fails a `STARTING` attempt with `ACCOUNT_DEACTIVATED` and releases with `START_FAILED`, while the port contract draft says `BOOKING_CANCELLED`. Not changed here.
4. **Create during a deactivation** (Afonso, WW-30): the admission probe of create reads under `REPEATABLE READ`, so a deactivation committing meanwhile answers 503 `BOOKING_BUSY` instead of 403. It is retryable and nothing is written. Not changed here.
5. **Request that loses its tenant scope** (resolved in `BookingController.requireOrganizationId()`): when deactivation commits between the role gate and `TenantContextFilter`, `TenantContext.current()` is empty. `BookingController` now fails closed with `AccessDeniedException` (403) on `cancel`, `create`, `listMine`, and `getOne` (matching `ChangeBooking`), instead of letting RLS return 404 or dereferencing a null scope (500). `ChangeCancelConcurrencyIT.c14DeactivationAgainstTheOwnCancelAndANewBooking` keeps its strict `200`/`403` assertion.
