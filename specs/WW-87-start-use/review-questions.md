> Status: **PO implementation authorization recorded; independent QA/oracle approval remains pending.** Product answers published on PR #125 are recorded with provenance in `decisions.md`; do not treat this implementation authorization as a QA review or acceptance.

# Review questions — WW-87

**Id legend.** `Q-nn` are this story's questions; `CS-n` are cross-story contracts to confirm (table at the end). Proposals of this spec are written out where they appear (two-step hold Q-02, attempt rows Q-03, in-flight grace Q-04, `Idempotency-Key` on immediate use Q-05, refused immediate use Q-06, payment method Q-07); they come from an engineering draft that is not in the repository, and each is re-argued here. `D-xx`, `P-x` are PR #80 (branch `WW-107-open-product-decisions-for-i-4`); `XD-xx` are PR #102.

## Product (PO)

**Q-01 No-show deadline and what is frozen at acceptance (BR21 and Jira AC6 against XD-09). Answered by PO:** use the stored deadline `min(start + no_show, end)`; equality is released, subject to the 45-second grace for an operation admitted before the deadline. The booking snapshot is owned by WW-30; WW-87 reads its stored deadline. Source and exact oracle are in `decisions.md` and the feature file.

**Q-06 Refused deposit on an immediate use. Superseded 2026-12-19 by Product Specification D-03 (booking kept for retry until no-show, immediate use included; confirmed by the user, not a new PO approval). Earlier PO answer, no longer applied:** cancel the just-created immediate-use booking on refusal and release its reservation/quota immediately. A refused start against a future booking leaves that booking confirmed until its no-show deadline. Source: PR #125 comment 7698131072, recorded in `decisions.md`.

**Q-07 Whose payment method holds the deposit.** Staff do not pay (ADR 0007), yet a PaymentIntent needs a PaymentMethod. Options: one configured test PaymentMethod per environment; one per department/organization. *Recommendation:* per environment in I4 (`pm_card_visa`), explicitly "test mode only". *Consequence:* nothing in production-like use exists; the real source of a payment method is a later decision.

**Q-12 Planned end of a late start; quota after start (XD-22).** A 09:00–10:00 booking started at 09:10 keeps planned end 10:00 here (the booking is the plan; BR13 measures overtime from the planned end). Alternative: shift the end. *Recommendation:* keep 10:00. *Consequence:* overtime sooner for a late starter.

**Q-13 D-15 (start window) and D-17 (equivalent vehicle) text.** Both are "previously answered" but their text is not in PR #80 or the WW-107 table. This spec uses: start allowed from `start_at`; equivalence = same organization, hub and type, allowed for the department, active, not in maintenance, as quoted in XD-11. Also "hasn't been returned yet" and "at the booking hub" (AC2) are defined here as "the vehicle is not / is at the booking hub now" (the API has no location input; test design F-05). *Owner:* Afonso to publish the text; PO to confirm the reading. *Consequence:* AC2 oracles.

**Q-19 Do future bookings block relocation (WW-33 Q2)?** If a booking 29 days ahead does not block a relocation, a vehicle can be in transit when the window opens; the start must then swap (this spec handles it, `IN_TRANSIT`). If it does block, the case disappears. *Owner:* PO with Francisco. *Consequence:* the relocation-race scenarios of the test design (X.02, C-08).

## Engineering contracts (Afonso, Francisco, Nuno)

**Q-02 Two-step hold, ledger states, key suffixes (PR #80 review Q1; P-4, D-08 wording).** Options: (1) single `create+confirm` call keyed `trip:{id}:DEPOSIT_HOLD`; (2) `create` then `confirm`, keys `…/create` and `…/confirm`, PaymentIntent id stored between, `confirm_requested_at` before the second call. Example: the process dies right after Stripe authorizes: with (2) recovery is a retrieve by stored id; with (1) after 24 h only an eventually consistent search could find the hold (it would expire alone within 7 days). Stripe facts: `research.md` S6–S10, S13. *Recommendation:* (2), with the corrections that the reconciler never confirms, that every hold write is conditional on a lease owner token, and that `confirm` is never sent once a release row exists (billing contract; closes the cancel-during-`create` race). *Consequence:* a derived header key (D-08 says the key "is also sent to Stripe": the ledger key is unchanged, only the wire key carries a suffix); P-4's sentence "query Stripe with the same idempotency key" is replaced by "retrieve the PaymentIntent whose id was stored; replay `create` only within 24 h" with identical behaviour (void if held, otherwise close). The ledger status set `PENDING|SUCCEEDED|FAILED|CLOSED` is also proposed here because no source defines it.

**Q-03 Attempt rows in `trip`.** Options: (a) `STARTING`/`START_FAILED` rows in `trip`, new row per attempt; (b) a separate attempt table, `trip` row only on activation; (c) key by booking + counter. Reason a new attempt is needed: Stripe replays a saved decline for a reused key (S6). *Recommendation:* (a) for consistency with the other Booking/Trip specs, with one read predicate. *Consequence:* every reader must use `TripReads`; WW-88/89/24 contract tests. "One booking produces zero or one trip" stays true only for product trips.

**Q-04 In-flight start against the no-show deadline — PO answer recorded.** The official boundary is BR21 / Jira AC6: released 15 minutes after the start time, and start and release never both happen. The PO accepted the fixed 45-second grace for a start requested before the deadline; the release skips that booking meanwhile. Example: start tapped 09:14:59, Stripe answers 09:15:03. This changes the observable BR21 boundary and the AC6 oracle; use the approved outcome recorded in [`decisions.md`](decisions.md). The job uses only the booking-side `trip.start_requested_at`, never a billing read. Independent QA approval of the oracle remains pending.

**Q-05 Required `Idempotency-Key` on `POST /trips`.** Without it two taps create two bookings and take two vehicles. Option: derive de-duplication from subject + hub + now (ambiguous). *Recommendation:* required header, generated by the client when the form opens. *Consequence:* frontend change; `422 VALIDATION_FAILED` when missing. WW-30's optional header on `POST /bookings` is a different, optional case. Key format, replay (200) and reuse (409 `IDEMPOTENCY_KEY_REUSED`, one namespace per organization and subject) follow WW-30's contract; the test design's oracle for A3.08 says 422 (see its README).

**Q-08 The reconciler never confirms and never activates.** Settling and voiding only. Example: user closes the app after a timeout; the hold is accepted later; nobody activates; the booking lapses and the hold is voided. Alternative: activate automatically if still in the window (a vehicle in use with nobody present). *Recommendation:* as specified. *Consequence:* the user's retry is always required.

**Q-09 `StripeClient` as a concrete class (ADR 0019).** `ArchitectureTest` forbids `application → adapter`; ADR 0019 allows an interface only for a concrete, recorded need. Options: concrete class in `billing.application` (recommended); an interface named after Stripe operations with one implementation (record the layering need in an ADR note). Neither is a `PaymentGateway`. *Owner:* Afonso with Francisco. Also RestClient vs the official SDK (S23 unverified).

**Q-10 Webhooks.** Not in I4 (polling and retrieve by id). Revisit before leaving test mode. *Owner:* Afonso.

**Q-11 Fleet methods `reserve`, `releaseReservation` (A2), `leaveHubForTrip` (A3a), four lifecycle causes (A4), `HubVehicles.candidate` (A8), `AccountGuard` (A5).** Signatures, outcome values and history causes in `contracts/fleet-vehicle-effects.md`; none exists; WW-105 `vehicle-current-hub.md:41-42` promised `leaveHubForTrip(vehicleId)` and left state changes to the caller: Francisco must change that line. There is no booking reference on `reserve`/`release`; booking guards the release. *Owner:* Francisco (approves) and the WW-28/WW-91 owners (they changed `FleetApi` on their branches). *Consequence:* blocks activation code.

**Q-14 Hold expiry versus an overdue trip; overtime from the hold or separately (Jira WW-88 "overtime is in WW-118", Jira WW-118 scope, P-1).** A hold lasts about 5–7 days for cards (S15); an overdue trip can last longer, and capture of an expired hold is impossible. Overtime by partial capture (Stripe allows one capture, S17) changes the release flow. Options: capture overtime from the hold; separate PaymentIntent; request an extended authorization (card-network dependent). *Owner:* Nuno (WW-118) with Afonso/PO; also Nuno: the `onTripEnded` extension, `TransitionOutcome`, `overdueCandidates` (`OverdueCandidate` has five fields, including `organizationId`), the recovery gap (no vehicle effect of `closeAfterRecovery`, Q88-4 in branch `WW-88-end-use`) and the overdue job's scope pattern. *Consequence:* ledger rows for `OVERTIME`/`DEPOSIT_CAPTURE`; this story only reserves the kinds. Also decides whether the WW-88 release treats `canceled`-by-expiry as already released (this spec says yes).

**Q-15 Another employee's booking: 404 or 403?** XD-14 says 404 for unknown or other-organization ids and 403 for role refusals. Same organization, other owner: this spec returns 404 (no existence leak; matches WW-30/31 "owner only"). Alternative 403. *Owner:* Francisco/Afonso, QA oracle.

**Q-16 Is the deposit editable per organization?** ADR 0010/0012 say every value is per organization; today only four rules are editable and the deposit is a constant (WW-23). This spec reads whatever `UseRulesApi` returns. *Owner:* WW-23 owner (Francisco).

**Q-20 Status for `PAYMENT_REFUSED` and `PAYMENT_PENDING`.** 409 (XD-14) vs 402. *Recommendation:* 409 for consistency; QA to fix the oracle.

**Q-21 Abuse limits on the start routes and retry after a refusal — decided.** The PO set a shared quota of 10 requests per employee subject in 60 seconds across both start routes. Configure the quota/window; the MVP backend limiter is in memory for a single application instance. Retain the Stripe bulkhead and a maximum of three refused payment attempts per booking. This decision is recorded in `decisions.md`; independent QA approval of the oracle remains separate.

**Q-22 Booking → telemetry/maintenance and billing wording against Product Specification Table 4.4 (owner: Product Specification owner via Francisco; Afonso).** Table 4.4 lets billing depend on a "shared kernel" (no such package exists; this spec says `TenantContext` + `Clock`) and lists no booking → `telemetry.api` or `maintenance.api` arrow, which every Booking/Trip story needs. No ArchUnit rule forbids them. *Recommendation:* update the table.

**Q-23 — answered by the PO.** All nine decisions and affected oracles are recorded in [decisions.md](decisions.md), with provenance at [PR #125 comment 7776316568](https://github.com/Amorim3000/work-wheels/pull/125#issuecomment-7776316568). This does not imply independent QA approval or test execution.

## QA

**Q-17 Split WW-94.** See `traceability.md` §2: 13 Tests (+ optional recovery). Does WW-94 stay as AC1, become a legacy umbrella, or leave WW-87? The Xray import needs one existing Test per scenario.

**Q-18 Stub fidelity and the recorded test-mode run.** Which person runs the opt-in suite and attaches the evidence? Items to confirm there: S4 (error code on cancel of a cancelled intent), S14 (retrieve read-after-write), S20 (decline status and body), S21 (`return_url`), S7 (error on key/parameter mismatch). Also: update the SLO7 setup text "gateway fake" to the P-5 wording (PO, the payment-wording contradiction in spec.md). The SLO7 negative control of the contract was replaced by a control client and an oracle self-test (test design F-21); QA to approve.

## Cross-story contracts to confirm (assumptions taken from the shared design; the four other Booking/Trip specs are written in parallel)

| Id | Assumption | Owner story |
|---|---|---|
| CS-1 | WW-30 owns the one `booking` column list (`data-model.md` §2), including `no_show_deadline` stored through `BookingDeadlines`; this story reads/writes only what its data model lists. Answered by the shared ruling; to confirm | WW-30 (branch `WW-30-booking`) |
| CS-2 | WW-30 exposes `HubVehicles.candidates(hubId, type)` and `candidate(vehicleId)` (A8) with `currentHubId` and `relocating`, and `BookingReassignment.reassignBooking(bookingId, at)` as the only swap (`REQUIRES_NEW`, no lock held by the caller); this story extends it with the fleet effects and the `STARTING` attempt's vehicle | WW-30 / fleet |
| CS-3 | `FleetApi.reserve/releaseReservation` are implemented by this story and called by its Tx1 and clock; WW-30's create never reserves (it reuses `CreateBooking.create` for immediate use) | WW-30 / WW-87 |
| CS-4 | `AccountGuard.requireActiveShared(subject)` (A5) is added by WW-30 or the WW-86 owner with Francisco's yes; booking cannot read `account` directly (ADR 0001); refusal is `409 ACCOUNT_DEACTIVATED` | WW-30 / WW-86 / Francisco |
| CS-5 | WW-31's cancel and the person-unavailable port share WW-30's `BookingCancellation` step, which this story extends (`STARTING` attempt → `START_FAILED` + `Deposits.requestRelease`; `releaseReservation` guarded) | WW-30 / WW-31 |
| CS-6 | WW-88 calls `Settlement.onTripEnded` (→ `requestRelease`), implements `TripLifecycle` and `historyOf`, adds the `TripView` fields, and ends only trips `IN_PROGRESS`/`OVERDUE`; WW-118 owns overdue and capture | WW-88 / WW-118 |
| CS-7 | WW-31 step 6 reads `TripReads.productTripStatusOfBooking`; before this story merges it answers `BOOKING_IN_PROGRESS` without `tripId` | WW-31 |

## Decisions of this author that deviate from, or sharpen, the shared design
Reconciler never confirms (Q-08); `confirm_requested_at` marker and conditional writes on a lease owner token (Q-02); a booking-side grace based on `trip.start_requested_at` instead of reading billing's lease (Q-04); required `Idempotency-Key` for immediate use (Q-05); every swap is WW-30's `reassignBooking` called with no lock held (plan §2); ledger-frozen parameters (research R-09); refusal ends the attempt (research R-04); one release operation that never touches the hold row (billing contract).
