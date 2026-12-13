> Status: **Draft / Pending independent approval.** Approver: none. Only genuinely open items. Existing decision ids are reused; `Q` ids are local to this spec.

# Review questions: WW-31

## Product (owner: PO; Afonso Amorim holds the PO role for the recorded decisions, so an independent confirmation is needed: Jira WW-107 comments 10120 and 10121 record the decisions, there is no separate PO approval artifact)

**Q1 Cancel between `start_at` and the trip start.** "Free before start" is Jira AC1, UC5 and ADR 0010; BR9 only says an in-progress booking cannot be cancelled, and AC3 forbids cancelling a booking "in progress" and says "end the trip", which implies a trip exists. The window between is not covered. *A (recommended):* the owner may cancel until the trip starts. *B:* refused after `start_at` with `BOOKING_IN_PROGRESS`. Example: an immediate-use booking whose deposit is refused (D-03) stays until no-show; with B the user cannot free the quota for 15 minutes. Consequence: A needs `releaseReservation` on cancel; B makes cancel a pure future-only operation and leaves the port (which cancels open-window bookings) inconsistent with the user route.

**Q2 Who owns BR26 extension of a trip in progress?** Source: BR26, Jira WW-31 and WW-88 scope (no story owns it). Options: none in I4 (recommended, recorded, no endpoint); WW-31 (change duration of a `STARTED` booking); WW-88 (it owns the trip's end); WW-87; WW-118 (overdue and overtime depend on the planned end); a new story. Example: a rider asks for 30 more minutes at 10:50 on a 10:00-11:00 booking while a colleague holds 11:10. Consequence of absorbing it in WW-31: a started booking stops being immutable, XD-22, the overdue threshold and the deposit must be revisited. The Product Specification traces BR26 to WW-46 and WW-95, and WW-46 mentions "PO Q7", which is not this spec's Q7 (404/403) and is not found in WW-107, so QA expects an answer to an unlocatable question.

**Q3 / XD-15b.** (D-10 in PR #80 says future bookings; XD-15b in PR #102 and the `PersonBookingsPort` javadoc, WW-86-account-admin c4700fc, say open window too.) Deactivation cancels open-window bookings without a trip (port as written) or only future ones (D-10 literal). Example: booking 14:00, deactivation at 14:07. Recommendation: XD-15b.

**Q4 / XD-15c.** Removing `EMPLOYEE` cancels bookings in the same transaction and is refused during a trip; related WW-22 Q14 (`LAST_ROLE`). Recommendation: accept.

**Q5 / XD-09.** A change is admitted under the current rules (D-09); which rule values it then stores on the booking is open. Example: buffer 10 → 15 minutes after booking; a change makes the booking block 15 minutes only if the new buffer is stored. Recommendation (one text across stories; WW-30 `review-questions.md` RQ-03 owns it): freeze at acceptance only the values that define the booking's own admission (for example the buffer and the rule parameters used to admit it), as the `booking` table in WW-30 `data-model.md` defines. Proposed, pending PO. Also covers the no-show formula: BR21 and Jira WW-87 AC6 (`start + no_show`) vs XD-09 option B (`min(start + no_show, end)`); the formula lives only in WW-30's `BookingDeadlines`.

**Q6 Shrink above a lowered quota.** Quota lowered from 3 to 2 while three bookings overlap 10:00-11:00 (BR2 keeps them). A user shortens one to 10:00-10:30: strict D-09 refuses (others 2, +1 = 3 > 2). Proposal: a change whose new usage interval lies inside the old one skips the quota test, since it cannot raise simultaneity. Recommendation: accept. Consequence: one extra branch in `validateInterval`.

**Q7 / XD-14 Other employee's booking: 404 or 403.** XD-14 gives 404 for "outside the caller's organization" and 403 for role; a colleague in the same organization is not defined. WW-46 scenario 5 says "denied". Recommendation: 404 `BOOKING_NOT_FOUND` for any booking not owned by the caller (no existence leak, one rule); 403 only for role. Owners: PO for the product reading, QA for the oracle. ADR 0016 describes the no-existence-leak test and RLS; the status table is XD-14 (engineering proposal).

**Q8 / D-14 Scope.** Jira comment 10116 (2026-11-29) says "moved to the backlog as a stretch item", but the description, WW-107 D-14 and the sprint say I4 (ends 2026-12-15; MoSCoW Should, priority Medium). Resolver: PO to confirm I4, Francisco (reporter of the comment) to correct it. Recommendation: I4, as the description says.

## Cross-story contracts to confirm (developers)

**Q9 Cause on `PersonBookingsPort` (Francisco).** WW-30 ships the single adapter and `BookingCancellation.cancelAllOf` in its first PR (ArchUnit forces it); WW-31 adds `cancelOne` and the tests. Today a deactivation and a role removal both store `cancel_reason = PERSON_UNAVAILABLE`. Splitting them needs a cause parameter on Francisco's port; if he agrees, WW-30 edits the CHECK before first release. `hasActiveTrip` is WW-87's (WW-30 answers from `STARTED` meanwhile).

**Q10 Deposit release for a `SUCCEEDED` hold (Afonso, WW-87).** `Deposits.requestRelease(tripId, BOOKING_CANCELLED)` inserts `DEPOSIT_RELEASE PENDING` for a `PENDING` or `SUCCEEDED` hold and never changes the hold row; confirm it is in WW-87's billing contract. Example: user presses start, Stripe authorises, user cancels before Tx2.

**Q11 `releaseReservation(vehicleId)` (Francisco, fleet A2).** Tolerant outcome (`RELEASED`, `NOT_RESERVED`, `NOT_APPLICABLE`), no `BookingRef`; booking calls it only when no other `CONFIRMED` booking of that vehicle has `start_at <= now`.

**Q12 `Availability`, quota SQL, booking body (Afonso, WW-30).** `excludeBookingId`, `EligibilityMode.LIVE` for a change (SNAPSHOT if XD-09 keeps the stored type), body `vehicle {id, identifier}`, list `GET /bookings` shows cancelled bookings.

**Q13 Trip read for a `STARTED` booking (Afonso, WW-87).** `TripReads.productTripStatusOfBooking(bookingId)` under the booking lock; the booking stays `STARTED` after the trip, so no `COMPLETED` booking status. Confirm the code `BOOKING_ALREADY_USED`.

**Q15 Lock order text (Afonso).** (a) Cancel takes account SHARE first; the proposed register row for cancel has none. (b) The modify row must include the organization SHARE inside `lockQuota` (code wins). Both are corrections of the XD-17 register text.

**Q16 `MAX_DURATION` and the other new codes (XD-14 editors).** The code name `MAX_DURATION` is official (BR3); 422 with `fields[{field:"durationMinutes"}]`, only after syntax checks passed. XD-14 says 422 is only `VALIDATION_FAILED` and needs one amendment. The codes `BOOKING_WINDOW_OPEN`, `BOOKING_IN_PROGRESS`, `BOOKING_VERSION_CONFLICT`, `BOOKING_CANCELLED`, `BOOKING_RELEASED` and `ACTIVE_TRIP` appear in no official source (only `ACTIVE_TRIP` in XD-14, pending); they are Proposed contract names, and the oracles for them are tagged `@contract_proposal` (status and content asserted, code in a comment) until the editors agree.

**Q18 `OVERLAP` for a time-blocked change (PO, QA; WW-30 RQ-01).** BR1 text: end plus buffer equal to the next start is accepted, one minute less is refused with `OVERLAP`. WW-31 follows WW-30's `RefusalClassifier`. Xray WW-111/WW-112/WW-114 (WW-30's oracles) expect `VEHICLE_UNAVAILABLE`: QA correction pending, and this story's own oracles that expect `VEHICLE_UNAVAILABLE` for time conflicts need re-approval (see `test-design/README.md`).

**Q19 Cancel while a release is still owed (Afonso).** A cancel answers 200 once the `DEPOSIT_RELEASE` row is inserted, even if Stripe is down; the reconciler finishes it. Recommendation: yes, the ledger row is the intent.

**Q20 Manager-initiated cancel (PO).** No source specifies it; every non-employee role gets 403. If a Client Manager should cancel for the department, AC4 and the oracles change. Recommendation: out of I4.

**Q21 CORS for `PATCH` (Francisco, iam).** `PATCH` and `Idempotency-Key` are not allowed cross-origin (`SecurityConfiguration` allows `GET, POST, PUT, OPTIONS`). The SPA is same-origin, so this matters only for a cross-origin browser client. Request, not a blocker.

## QA and Jira (owner: Francisco as QA owner)

**Q14** Split WW-46 into the 14 atomic Tests of the independent design (traceability.md), correct "capacity" in scenario 1, state the expected code for scenario 5, remove or answer the "Q7 extension" note. Also reword AC2 to "the same rules as a new booking" (buffer, horizon, department, swap are not in the AC text; owner Afonso, QA). No Xray Test is created or edited by this spec.

**Q22 CSRF and abuse limits (QA, WW-85).** No scenario states that a cookie session without a CSRF token is refused on `PATCH` and `POST .../cancel`, nor a rate limit for these routes. Options: one scenario per route here, or one row per story route in WW-85's route registry matrix (recommended: the registry, so one place covers all booking routes). Example: a forged cross-site `POST /bookings/{id}/cancel` with the session cookie. Owner: QA.

**Q17 UI (Afonso, PO).** No AC specifies a screen for modify/cancel. Recommendation: API first in I4; "My bookings" actions as a follow-up, to stay within SLO8 reasoning later.
