# Product-owner decisions for I4 (WW-107)

!!! note "Interim record: the Product Specification is still the authority"
    Recorded on 2026-12-01 from [WW-107 — Open product decisions for I4](https://work-wheels-tqs.atlassian.net/browse/WW-107). The [Product Specification](../development/information-ownership.md) (Google Doc) stays the authority for requirements. Until its owner adds these decisions and the [product baseline](product-baseline.md) is regenerated, this page is the repository's record of them. The [v1 specification snapshot](product-specification.md) and its diagrams are dated and are **not** changed; where they differ from this page, these later decisions apply. Updated on 2026-12-14 with the product owner's answers to the review of PR #80 ([R-1 to R-4](#follow-up-answers-to-the-pr-80-review-r-1-to-r-4)).

Business-rule identifiers (BRn, FR, UC) refer to the [product baseline](product-baseline.md). No new rule identifier is created here: each decision says which existing rule it clarifies. Architectural consequences are in [ADR 0019](../architecture/decisions/0019-defer-payment-integration.md) and [ADR 0020](../architecture/decisions/0020-trip-start-waits-for-deposit-hold.md).

## Summary

| ID | Topic | Status | Recorded in |
| --- | --- | --- | --- |
| D-01 | Payment integration | **Decided** | [ADR 0019](../architecture/decisions/0019-defer-payment-integration.md) |
| D-02 | Unknown or stale battery | **Decided** (option A) | [D-02](#d-02-unknown-or-stale-battery) |
| D-03 | Deposit refused or timed out | **Decided** (option A); payment recovery [R-1](#r-1-payment-reconciliation-and-paymentintent-recovery) answered | [D-03](#d-03-deposit-refused-or-timed-out), [ADR 0020](../architecture/decisions/0020-trip-start-waits-for-deposit-hold.md) |
| D-04 | Blocking fault during an active trip | **Decided** (option A); recovery and overtime [R-4](#r-4-faults-during-a-trip-recovery-overtime-and-future-bookings) answered | [D-04](#d-04-blocking-fault-during-an-active-trip) |
| D-05 | Vehicles and hubs | **Decided** (option A) | [D-05](#d-05-vehicles-and-hubs) |
| D-06 | Full hub and the overtime grace | **Decided** (option A); follow-up [P-2](#follow-up-answers-p-1-to-p-5), [R-2](#r-2-overtime-cap-br25) and [R-3](#r-3-concurrent-returns-hub-capacity-and-one-extension-per-trip) answered | [D-06](#d-06-full-hub-and-the-overtime-grace) |
| D-07 | No hub with a free place | **Discarded**: covered by an existing rule (BR23); not a product decision | [D-07](#d-07-no-hub-with-a-free-place-discarded) |
| D-08 | Idempotency key of charges | **Decided** (option A); follow-up [P-1](#follow-up-answers-p-1-to-p-5) and [R-1](#r-1-payment-reconciliation-and-paymentintent-recovery) answered | [D-08](#d-08-idempotency-key-of-charges), [ADR 0020](../architecture/decisions/0020-trip-start-waits-for-deposit-hold.md) |
| D-09 | Changing an existing booking | **Decided** (option A) | [D-09](#d-09-changing-an-existing-booking) |
| D-10 | Account deactivation | **Decided** (options A and C combined) | [D-10](#d-10-account-deactivation) |
| D-11 | Offline use by technicians | **Decided** (option A) | [D-11](#d-11-offline-use-by-technicians) |
| D-12, D-13, D-15, D-17 | (see WW-107) | **Previously answered**; no new validation needed | WW-107 only: their content is not restated here |
| D-14 | User-story scope of I4 | **Decided** (product owner's own option); backlog planning, not a product rule | [D-14](#d-14-user-story-scope-of-i4) |
| D-16 | Deposit before the trip starts | **Decided** (option A); payment recovery [R-1](#r-1-payment-reconciliation-and-paymentintent-recovery) answered | [D-16](#d-16-deposit-before-the-trip-starts), [ADR 0020](../architecture/decisions/0020-trip-start-waits-for-deposit-hold.md) |

## Decisions

### D-01 Payment integration

Recorded in [ADR 0019](../architecture/decisions/0019-defer-payment-integration.md): no `PaymentGateway`, simulated gateway or equivalent abstraction is built now; the payment requirements (deposit hold, release and capture, overtime and overdue charges) stay; when payments are developed, billing calls Stripe in test mode directly; an abstraction is introduced only for a concrete need. D-03, D-08 and D-16 below are consistent with it.

### D-02 Unknown or stale battery

- A battery level that is **unknown or stale** is treated as **insufficient**.
- The system tries to find an **equivalent vehicle with sufficient battery**.
- If there is no suitable alternative, the **trip does not start**.

Clarifies BR4 (battery checked at the start of use), BR5 (stale telemetry is unknown, never fresh) and BR20 (swap for an equivalent vehicle). Where the staleness check is implemented: [P-3](#follow-up-answers-p-1-to-p-5).

### D-03 Deposit refused or timed out

The two cases are distinct, because a timeout does not mean that the original request was not processed.

| Case | Trip | Result | Booking and payment |
| --- | --- | --- | --- |
| Deposit **refused** | Does not start | `PAYMENT_REFUSED` | The booking is kept until the no-show limit (BR21) |
| **Timeout** | Does not start | The payment stays `PENDING` | The operation may be repeated with the **same idempotency key** |

Clarifies BR12 and BR14 and UC3; see [ADR 0020](../architecture/decisions/0020-trip-start-waits-for-deposit-hold.md). A pending hold that is never retried: [P-4](#follow-up-answers-p-1-to-p-5). How a hold whose result was lost is recovered (two-step hold, stored PaymentIntent id): [R-1](#r-1-payment-reconciliation-and-paymentintent-recovery).

### D-04 Blocking fault during an active trip

- The trip **stays active**.
- The user **ends the trip normally at a hub**.
- There is **no additional charge** because of the fault.
- After the return, the vehicle **goes to maintenance**.
- The vehicle's **future bookings are reassigned** where possible.

Clarifies BR6, BR18 and UC6 for a vehicle that is in use; [ADR 0013](../architecture/decisions/0013-vehicle-availability-faults-and-maintenance.md) (a blocking fault makes the vehicle unavailable, future bookings reassigned) is unchanged. The v1 vehicle-lifecycle diagram (`InUse → Maintenance` when the fault is reported) is replaced by the [vehicle lifecycle below](#diagrams). A vehicle that cannot safely reach a hub, overtime caused by the fault and when future bookings are reassigned: [R-4](#r-4-faults-during-a-trip-recovery-overtime-and-future-bookings).

### D-05 Vehicles and hubs

- Each vehicle has an optional **`currentHub`**.
- While it is **in use or in transit**, a vehicle has **no** current hub.
- A hub's capacity counts **only the vehicles whose current hub is that hub**.
- Vehicles not yet placed at a hub may stay at the **operator's location**.
- A vehicle's current hub (where it is) is distinct from the **organization it is allocated to**.

Clarifies BR10, BR11 and BR23 and [ADR 0011](../architecture/decisions/0011-hub-capacity-and-returns.md). The v1 conceptual model ("Hub holds Vehicle") is replaced by the [vehicle and hub diagram below](#diagrams).

### D-06 Full hub and the overtime grace

- When the user arrives at a **full hub**, they receive **15 additional minutes**.
- This extension is granted **only once per trip**.
- The 15 minutes are **added to the normal overtime grace** (default 10 minutes, BR13).
- The delay is still **measured from the planned end** of the trip.

Clarifies BR24 ("15 extra minutes without overtime") and BR13. With the defaults, a trip that met a full hub has no overtime up to planned end + 25 minutes. Because the delay is measured from the planned end, the overdue threshold of BR25 is unchanged. Block counting and a full hub met after the grace: [P-2](#follow-up-answers-p-1-to-p-5). The BR25 cap and an extension granted after the overdue threshold: [R-2](#r-2-overtime-cap-br25). Concurrent returns and a second full hub: [R-3](#r-3-concurrent-returns-hub-capacity-and-one-extension-per-trip).

### D-07 No hub with a free place (discarded)

**Not a product decision.** The situation is prevented by an existing rule, so it was discarded.

- **Rule:** BR23 (blocking part), [ADR 0011](../architecture/decisions/0011-hub-capacity-and-returns.md): per organization, the sum of the hubs' effective capacities is at least the number of vehicles allocated to the organization; a change that breaks it is refused. ADR 0011 validates capacity on vehicle allocation, relocation, capacity changes and trip end, and states the consequence "every vehicle always has a free place somewhere".
- **Why it covers the scenario:** a vehicle being returned is in use, so under D-05 it occupies no place. The vehicles parked at the organization's hubs are therefore at most the allocated vehicles minus the one being returned, which is less than the sum of the capacities: at least one hub of the organization has a free place. A trip ends only at a hub of the user's organization (BR10).
- **Conditions the coverage depends on** (already decided, nothing new): the counting of D-05, and BR23 being checked on allocation and relocation as well as on capacity changes. ADR 0011 states the allocation and relocation check; the BR23 text in the baseline names only capacity changes, so the Google Doc wording should be aligned (see [external sync](#external-sync-pending)).

### D-08 Idempotency key of charges

- The idempotency key is identified by the **trip** and the **operation kind**.
- Kinds: `DEPOSIT_HOLD`, `DEPOSIT_RELEASE`, `DEPOSIT_CAPTURE`, `OVERTIME`.
- Repeating the same logical request **never** produces a duplicate operation or charge.

Confirms BR14 and the key of [ADR 0007](../architecture/decisions/0007-charges-billed-to-departments.md) (trip and charge kind) and names the kinds; see [ADR 0020](../architecture/decisions/0020-trip-start-waits-for-deposit-hold.md). Overtime is one `OVERTIME` operation per trip: [P-1](#follow-up-answers-p-1-to-p-5). The key identifies the logical operation; recovery of a hold uses the stored PaymentIntent id, not the key: [R-1](#r-1-payment-reconciliation-and-paymentintent-recovery).

### D-09 Changing an existing booking

The change is **atomic**:

1. Validate the new period.
2. Check availability, quota and maximum duration.
3. Apply the change **only if every check passes**.
4. If any check fails, the original booking stays **completely unchanged**.

A user never loses a valid booking because a change was not possible. Clarifies UC5 with BR1, BR2, BR3 and BR22.

### D-10 Account deactivation

- The user's **future bookings are cancelled automatically**.
- The corresponding **quota is released**.
- There is **no charge** for these cancellations.
- If the user has an **active trip**, deactivating the account is **blocked**; the account can be deactivated only after all the user's active trips have ended.

Cancelling future bookings is not the same as closing a trip that has already started: a started trip is never closed by deactivation. Relates to BR2, BR9 and UC11.

### D-11 Offline use by technicians

- **No offline support** in the MVP; the application requires an Internet connection.
- When the connection is lost, the application shows an **error**; the user can **repeat the operation** when the connection returns.
- No offline synchronization or local queue of operations is built in this scope.

The historical inputs of [US15](user-stories/us15.md) (AC3 and AC6, offline queue) differ from this decision; Jira owns the current criteria; WW-35 already excludes offline synchronization (see [external sync](#external-sync-pending)).

### D-14 User-story scope of I4

Backlog planning, not a product rule. Jira owns scope ([information ownership](../development/information-ownership.md)).

| Story | Jira | I4 |
| --- | --- | --- |
| US07 | [WW-27](https://work-wheels-tqs.atlassian.net/browse/WW-27) | **Removed from I4**, kept in the backlog |
| US11 | [WW-31](https://work-wheels-tqs.atlassian.net/browse/WW-31) | Stays in I4 |
| US12 | [WW-32](https://work-wheels-tqs.atlassian.net/browse/WW-32) | Stays in I4 |
| US01 | [WW-13](https://work-wheels-tqs.atlassian.net/browse/WW-13) | Stays in I4 |
| US13 | [WW-33](https://work-wheels-tqs.atlassian.net/browse/WW-33) | Stays in I4 |

### D-16 Deposit before the trip starts

1. Request the deposit hold.
2. Confirm that the hold was accepted.
3. Only then activate the trip and let the user use the vehicle.

If the deposit is refused, or stays pending after a timeout, the trip cannot start (D-03). Clarifies BR12 ("held when the trip starts") and UC3, whose v1 text lists the trip in progress before the deposit; see [ADR 0020](../architecture/decisions/0020-trip-start-waits-for-deposit-hold.md).

## Affected business rules

The rules keep their identifiers and wording in the baseline; the clarifications below are to be added to the Google Doc by its owner.

| Rule | Clarified by | What the decision adds |
| --- | --- | --- |
| BR4, BR5, BR20 | D-02 | Unknown or stale battery counts as below the minimum at the start of use; swap, otherwise the start is refused |
| BR6, BR18 | D-04, R-4 | A blocking fault during an active trip does not end the trip; maintenance after the return; no charge for the fault. A vehicle that cannot safely reach a hub is left stopped in a safe place and recovered by the operator (ticket, technician); no overtime accrues once the fault is reported and the vehicle has been stationary for at least 1 minute; the deposit is released when the operator closes the trip; future bookings are reassigned as soon as the fault is known |
| BR10, BR11, BR23 | D-05, D-07, R-3 | Capacity counts vehicles whose current hub is the hub; vehicles in use or in transit have none; BR23 is checked on allocation and relocation too (as ADR 0011 states); at the actual return the capacity is re-checked atomically under the hub lock (first return wins); no exceptional capacity |
| BR12, BR21 | D-16, D-03, P-4, R-1 | The trip becomes active only after the hold is accepted; refused: `PAYMENT_REFUSED`, booking kept until no-show; timeout: `PENDING`, retry with the same key; two-step hold, the PaymentIntent id stored before confirming; recovery retrieves the PaymentIntent by that id; the reconciler only voids or closes, never confirms and never activates a trip; a booking cancelled or expired before activation has its hold voided |
| BR13, BR24, BR25 | D-06, P-1, P-2, R-2, R-3, R-4 | Blocks counted from the end of the grace (10 minutes, or 25 after a full hub); full hub: 15 minutes added to the grace once per trip; overtime is one operation per trip, computed at the end (or at closure of an overdue trip), and respects the BR25 cap (a 30-minute booking returned 90 minutes late costs 4 €, not 12 €); an extension granted after the overdue threshold changes neither the frozen charge nor the threshold; a second full hub shows the nearest hub with space, with no new extension; the overdue delay is measured from the planned end; no overtime accrues during a fault recovery once the vehicle is stationary (R-4) |
| BR5 | D-02, P-3 | The staleness check used at trip start is implemented with the trip-start story; the staleness display stays with US07 |
| BR14 | D-08 | Key = trip + kind (`DEPOSIT_HOLD`, `DEPOSIT_RELEASE`, `DEPOSIT_CAPTURE`, `OVERTIME`) |
| BR1, BR2, BR3, BR22 (UC5) | D-09 | A change is validated as a whole and applied atomically, or not at all |
| BR2, BR9 (UC11) | D-10 | Deactivation cancels future bookings free of charge and frees quota; blocked while a trip is active |

## Follow-up answers (P-1 to P-5)

The audit of D-01 to D-17 against the existing rules raised five points; the product owner answered them on 2026-12-01.

| # | Question | Answer (product owner, 2026-12-01) |
| --- | --- | --- |
| P-1 | BR13 charges per started 15-minute block, but under D-08 the key is trip + `OVERTIME`, so several block charges of one trip would share a key | **One overtime charge per trip.** At the end of the trip (or when an overdue trip is closed, BR25) the number of started blocks × the rate is charged as **one** `OVERTIME` operation. D-08 is unchanged; the 15-minute warnings stay warnings |
| P-2a | From when are overtime blocks counted? | **From the end of the grace**: 10 minutes by default, 25 after a full hub (D-06). The grace is always free. "Delay measured from the planned end" (D-06) applies to the overdue threshold (BR25). Example: a trip ending 25 minutes late with the normal grace pays 1 block; with the full-hub extension, a trip ending 26 minutes late pays 1 block |
| P-2b | Does the full-hub extension apply when the user reaches the full hub after the grace has ended? | **Yes, always**: the 15 minutes are added to the grace whenever the full hub is met, once per trip. *Refined on 2026-12-14 by [R-2](#r-2-overtime-cap-br25): after the overdue threshold the extension changes nothing* |
| P-3 | D-02 needs the staleness check of BR5, whose story (US07, WW-27) left I4 | The minimal check (a reading older than the staleness limit counts as unknown, hence insufficient) is implemented, backend only, **in the story that implements the trip start**. The staleness display and history of US07 stay in the backlog with WW-27 |
| P-4 | A `PENDING` deposit hold that is never retried (the user gives up, or the booking reaches the no-show limit) | **Reconciled when the booking ends without a trip** (no-show or cancellation): the system queries Stripe with the same idempotency key, voids the hold if it exists, otherwise closes the entry. Automatic and idempotent. *Refined on 2026-12-14 by [R-1](#r-1-payment-reconciliation-and-paymentintent-recovery): the hold is retrieved by its stored PaymentIntent id, not looked up by idempotency key or search* |
| P-5 | SLO7 names a "gateway fake", but ADR 0019 has no gateway of its own | The SLO7 setup becomes "**a stub of Stripe's HTTP API (or Stripe test mode) that fails and times out**". The threshold (0 duplicates after 100 forced retries and timeouts) is unchanged. To be applied in the Google Doc |

## Follow-up answers to the PR #80 review (R-1 to R-4)

The review of PR #80 (2026-12-07) asked four questions that the decisions above did not settle. The product owner answered them on 2026-12-14 in the comments of PR #80; the answers below are final. They clarify existing rules and add no new rule identifier. The detailed design (locking, retry bounds, job scheduling) stays in the implementation stories.

### R-1 Payment reconciliation and PaymentIntent recovery

Question: if Stripe accepts the deposit hold but the response never arrives, how is the hold neither duplicated nor left blocked when the booking ends?

- The deposit hold is a **two-step hold**: the PaymentIntent is **created**, its **id is stored locally** on the ledger entry (trip + `DEPOSIT_HOLD`, D-08), and only then is it **confirmed**.
- **Recovery**, also after a restart, **retrieves the PaymentIntent by its stored id**. It never relies on PaymentIntent search, and never on idempotency keys after 24 hours (Stripe idempotency keys protect retries of the same POST and may be pruned after 24 hours; search is eventually consistent).
- The **reconciler only voids or closes holds**: it **never confirms a hold and never activates a trip**.
- If the booking was **cancelled or expired** (no-show, BR21) **before the trip was activated**, the hold is **voided**.

Refines D-03, D-16 and P-4 and [ADR 0020](../architecture/decisions/0020-trip-start-waits-for-deposit-hold.md); same contract as WW-87 Q-02/Q-08 (PR #125).

Acceptance scenarios:

- **Given** a trip start, **when** the deposit hold is requested, **then** a PaymentIntent is created and its id is stored on the `DEPOSIT_HOLD` ledger entry **before** the PaymentIntent is confirmed.
- **Given** a `PENDING` hold whose confirmation result was lost (timeout or restart), **when** the reconciler runs, **then** it retrieves the PaymentIntent by the stored id, does not use search, does not confirm it and does not activate the trip.
- **Given** a hold that Stripe accepted while the booking was cancelled or expired before activation, **when** the reconciler runs, **then** the hold is voided and no trip becomes active.
- **Given** a hold already voided or closed, **when** the reconciler runs again, **then** no second void or other operation is made (D-08, SLO7).

### R-2 Overtime cap (BR25)

Question: is the maximum overtime charge still respected when a vehicle is returned very late?

- **The BR25 cap is kept.** The single final overtime charge (P-1) respects it.
- **Example (defaults):** a 30-minute booking with the 10-minute grace, returned **90 minutes late**, costs **4 €, not 12 €**: the trip is overdue 30 minutes after the planned end, the charge stops growing there, and the 20 minutes between the end of the grace and the threshold are 2 started 15-minute blocks × 2 €.
- A full-hub extension granted **after the overdue threshold changes nothing**: the charge is already frozen and the threshold does not move.

Clarifies BR13, BR24 and BR25, P-1 and P-2b, and [ADR 0012](../architecture/decisions/0012-deposit-overtime-and-overdue-trips.md).

Acceptance scenarios:

- **Given** a 30-minute booking with grace 10 minutes, rate 2 € per started 15-minute block and F = 2, **when** the vehicle is returned 90 minutes after the planned end, **then** exactly one `OVERTIME` charge of 4 € is recorded.
- **Given** a trip that is already overdue, **when** the user meets a full hub, **then** the overtime charge and the overdue threshold are unchanged.

### R-3 Concurrent returns, hub capacity and one extension per trip

Question: what happens when two users return to the last free place at the same time, or the next hub is also full?

- At the **actual return**, the hub capacity is **re-checked atomically, under the hub lock**.
- The **first return wins**; the second is **refused and gets BR24** (nearest hub with space shown).
- The full-hub extension is granted **once per trip** (D-06, P-2): at a **second full hub** the nearest hub with space is shown, with **no new extension**.
- **No exceptional capacity** for returns (XD-05, rejected on PR #109): BR11 stays a hard limit.

Clarifies BR10, BR11, BR23 and BR24, D-05 to D-07 and [ADR 0011](../architecture/decisions/0011-hub-capacity-and-returns.md). ADR 0011 already validates capacity on allocation, relocation, capacity changes and trip end; the locking design belongs to WW-105 (PR #109) and the related implementation stories.

Acceptance scenarios:

- **Given** a hub with one free place and two trips ending there at the same time, **when** both returns are processed, **then** exactly one succeeds, the other is refused with the nearest hub with space, and the hub never exceeds its capacity.
- **Given** a trip that has not yet used its extension, **when** its return is refused at a full hub, **then** 15 minutes are added to its overtime grace.
- **Given** a trip that already used its extension, **when** its return is refused at a second full hub, **then** the nearest hub with space is shown and no new extension is granted.

### R-4 Faults during a trip: recovery, overtime and future bookings

Question: what does the user do when a vehicle breaks down during a trip and cannot safely reach a hub, and can the delay caused by the fault be charged?

- The user **reports the fault** (WW-32) and **leaves the vehicle stopped in a safe place**.
- The operator handles it as a **recovery**: a ticket, and a technician collects the vehicle.
- **No overtime accrues from the moment both of these hold:** the fault has been reported, **and** the vehicle has been **stationary (same GPS position) for at least 1 minute**. Overtime accrued before that moment still counts.
- The **deposit is released** when the operator **closes the trip**.
- The vehicle's **future bookings are reassigned as soon as the fault is known** (XD-11).

Complements D-04 (whose return at a hub is unchanged) and clarifies BR6, BR12, BR13 and BR18, and [ADR 0013](../architecture/decisions/0013-vehicle-availability-faults-and-maintenance.md).

**Dependency:** telemetry schema v1 has no position field. The stationary condition needs an additive position field in the simulator and in the consumer; the [telemetry contract](../architecture/telemetry-contract.md) allows it ("unknown extra fields are ignored"). This page does not change the contract; the field is added by the story that implements the rule.

Acceptance scenarios:

- **Given** an active trip, **when** the user reports a blocking fault, **then** the vehicle's future bookings are reassigned at once (XD-11) and a recovery ticket is opened for the operator.
- **Given** a reported fault, **when** the vehicle has stayed at the same GPS position for at least 1 minute, **then** no overtime accrues from that moment, and overtime accrued before it is kept.
- **Given** a reported fault and a vehicle that is still moving, **when** the planned end and the grace pass, **then** overtime accrues as usual.
- **Given** a fault recovery, **when** the operator closes the trip, **then** the deposit is released (`DEPOSIT_RELEASE`), not captured.

## External sync pending

This repository has no access to the Google Doc or to Jira; the following stay to be done by their owners. The Jira state below is the one reported in the review of PR #80 (2026-12-07); it was not checked from this repository.

- **Product Specification (Google Doc):** add D-02 to D-11 and D-16, the answers P-1 to P-4 and R-1 to R-4 (section 3.2 rules and section 2.6 use cases as listed in [affected business rules](#affected-business-rules)), the BR23 wording on allocation and relocation (D-07), the SLO7 setup wording (P-5); then regenerate the [product baseline](product-baseline.md) with `doc/tools/product_baseline.py` (with `--decision` if an approved parameter changes). No approved parameter changes in R-1 to R-4.
- **Jira, still to do:**
  - WW-107: record the decisions above, the answers to P-1 to P-5 and R-1 to R-4; D-12, D-13, D-15 and D-17 are answered and need no new validation. WW-107 is not Done until the Google Doc and the baseline are synchronized.
  - WW-31 (US11), WW-32 (US12): check the acceptance criteria against D-09 and D-04 with R-4 respectively.
  - R-4: the stationary condition needs a position field in telemetry (simulator and consumer); attach it to the story that implements the rule.
- **Jira, already aligned** (per the review; nothing to change):
  - WW-86 already includes D-10 (account deactivation).
  - WW-35 (US15) already excludes offline synchronization (D-11).
  - WW-27 (US07) is already outside I4 (D-14).
  - WW-30 already records the trip-start staleness decision (P-3, D-02).

## Diagrams

These diagrams show the current intent after the I4 decisions; the v1 snapshot diagrams stay as they were.

**Trip start: battery check, two-step deposit hold before activation** (D-01, D-02, D-03, D-08, D-16, R-1)

![Trip start sequence](diagrams/i4/trip-start.svg)

**Trip end: full hub, concurrent returns, fault during the trip, release and capped overtime** (D-04, D-05, D-06, D-08, R-2, R-3, R-4)

![Trip end sequence](diagrams/i4/trip-end.svg)

**Booking, trip and deposit hold states** (D-03, D-04, D-09, D-10, D-16, R-1, R-4)

![Booking, trip and deposit states](diagrams/i4/booking-trip-payment-states.svg)

**Vehicle lifecycle** (D-04, D-05, R-4)

![Vehicle lifecycle](diagrams/i4/vehicle-lifecycle.svg)

**Vehicles, hubs and organizations** (D-05, D-07)

![Vehicle and hub association](diagrams/i4/vehicle-hub.svg)
