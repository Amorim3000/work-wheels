# Product-owner decisions for I4 (WW-107)

!!! note "Interim record: the Product Specification is still the authority"
    Recorded on 2026-12-01 from [WW-107 — Open product decisions for I4](https://work-wheels-tqs.atlassian.net/browse/WW-107). The [Product Specification](../development/information-ownership.md) (Google Doc) stays the authority for requirements. Until its owner adds these decisions and the [product baseline](product-baseline.md) is regenerated, this page is the repository's record of them. The [v1 specification snapshot](product-specification.md) and its diagrams are dated and are **not** changed; where they differ from this page, these later decisions apply.

Business-rule identifiers (BRn, FR, UC) refer to the [product baseline](product-baseline.md). No new rule identifier is created here: each decision says which existing rule it clarifies. Architectural consequences are in [ADR 0019](../architecture/decisions/0019-defer-payment-integration.md) and [ADR 0020](../architecture/decisions/0020-trip-start-waits-for-deposit-hold.md).

## Summary

| ID | Topic | Status | Recorded in |
| --- | --- | --- | --- |
| D-01 | Payment integration | **Decided** | [ADR 0019](../architecture/decisions/0019-defer-payment-integration.md) |
| D-02 | Unknown or stale battery | **Decided** (option A) | [D-02](#d-02-unknown-or-stale-battery) |
| D-03 | Deposit refused or timed out | **Decided** (option A) | [D-03](#d-03-deposit-refused-or-timed-out), [ADR 0020](../architecture/decisions/0020-trip-start-waits-for-deposit-hold.md) |
| D-04 | Blocking fault during an active trip | **Decided** (option A) | [D-04](#d-04-blocking-fault-during-an-active-trip) |
| D-05 | Vehicles and hubs | **Decided** (option A) | [D-05](#d-05-vehicles-and-hubs) |
| D-06 | Full hub and the overtime grace | **Decided** (option A); open point [P-2](#open-points) | [D-06](#d-06-full-hub-and-the-overtime-grace) |
| D-07 | No hub with a free place | **Discarded**: covered by an existing rule (BR23); not a product decision | [D-07](#d-07-no-hub-with-a-free-place-discarded) |
| D-08 | Idempotency key of charges | **Decided** (option A); open point [P-1](#open-points) | [D-08](#d-08-idempotency-key-of-charges), [ADR 0020](../architecture/decisions/0020-trip-start-waits-for-deposit-hold.md) |
| D-09 | Changing an existing booking | **Decided** (option A) | [D-09](#d-09-changing-an-existing-booking) |
| D-10 | Account deactivation | **Decided** (options A and C combined) | [D-10](#d-10-account-deactivation) |
| D-11 | Offline use by technicians | **Decided** (option A) | [D-11](#d-11-offline-use-by-technicians) |
| D-12, D-13, D-15, D-17 | (see WW-107) | **Previously answered**; no new validation needed | WW-107 only: their content is not restated here |
| D-14 | User-story scope of I4 | **Decided** (product owner's own option); backlog planning, not a product rule | [D-14](#d-14-user-story-scope-of-i4) |
| D-16 | Deposit before the trip starts | **Decided** (option A) | [D-16](#d-16-deposit-before-the-trip-starts), [ADR 0020](../architecture/decisions/0020-trip-start-waits-for-deposit-hold.md) |

## Decisions

### D-01 Payment integration

Recorded in [ADR 0019](../architecture/decisions/0019-defer-payment-integration.md): no `PaymentGateway`, simulated gateway or equivalent abstraction is built now; the payment requirements (deposit hold, release and capture, overtime and overdue charges) stay; when payments are developed, billing calls Stripe in test mode directly; an abstraction is introduced only for a concrete need. D-03, D-08 and D-16 below are consistent with it.

### D-02 Unknown or stale battery

- A battery level that is **unknown or stale** is treated as **insufficient**.
- The system tries to find an **equivalent vehicle with sufficient battery**.
- If there is no suitable alternative, the **trip does not start**.

Clarifies BR4 (battery checked at the start of use), BR5 (stale telemetry is unknown, never fresh) and BR20 (swap for an equivalent vehicle). See open point [P-3](#open-points) on staleness detection.

### D-03 Deposit refused or timed out

The two cases are distinct, because a timeout does not mean that the original request was not processed.

| Case | Trip | Result | Booking and payment |
| --- | --- | --- | --- |
| Deposit **refused** | Does not start | `PAYMENT_REFUSED` | The booking is kept until the no-show limit (BR21) |
| **Timeout** | Does not start | The payment stays `PENDING` | The operation may be repeated with the **same idempotency key** |

Clarifies BR12 and BR14 and UC3; see [ADR 0020](../architecture/decisions/0020-trip-start-waits-for-deposit-hold.md) and open point [P-4](#open-points).

### D-04 Blocking fault during an active trip

- The trip **stays active**.
- The user **ends the trip normally at a hub**.
- There is **no additional charge** because of the fault.
- After the return, the vehicle **goes to maintenance**.
- The vehicle's **future bookings are reassigned** where possible.

Clarifies BR6, BR18 and UC6 for a vehicle that is in use; [ADR 0013](../architecture/decisions/0013-vehicle-availability-faults-and-maintenance.md) (a blocking fault makes the vehicle unavailable, future bookings reassigned) is unchanged. The v1 vehicle-lifecycle diagram (`InUse → Maintenance` when the fault is reported) is replaced by the [vehicle lifecycle below](#diagrams).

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

Clarifies BR24 ("15 extra minutes without overtime") and BR13. With the defaults, a trip that met a full hub has no overtime up to planned end + 25 minutes. Because the delay is measured from the planned end, the overdue threshold of BR25 is unchanged. Open point [P-2](#open-points) asks how overtime blocks are counted after the extended grace.

### D-07 No hub with a free place (discarded)

**Not a product decision.** The situation is prevented by an existing rule, so it was discarded.

- **Rule:** BR23 (blocking part), [ADR 0011](../architecture/decisions/0011-hub-capacity-and-returns.md): per organization, the sum of the hubs' effective capacities is at least the number of vehicles allocated to the organization; a change that breaks it is refused. ADR 0011 validates capacity on vehicle allocation, relocation, capacity changes and trip end, and states the consequence "every vehicle always has a free place somewhere".
- **Why it covers the scenario:** a vehicle being returned is in use, so under D-05 it occupies no place. The vehicles parked at the organization's hubs are therefore at most the allocated vehicles minus the one being returned, which is less than the sum of the capacities: at least one hub of the organization has a free place. A trip ends only at a hub of the user's organization (BR10).
- **Conditions the coverage depends on** (already decided, nothing new): the counting of D-05, and BR23 being checked on allocation and relocation as well as on capacity changes. ADR 0011 states the allocation and relocation check; the BR23 text in the baseline names only capacity changes, so the Google Doc wording should be aligned (see [external sync](#external-sync-pending)).

### D-08 Idempotency key of charges

- The idempotency key is identified by the **trip** and the **operation kind**.
- Kinds: `DEPOSIT_HOLD`, `DEPOSIT_RELEASE`, `DEPOSIT_CAPTURE`, `OVERTIME`.
- Repeating the same logical request **never** produces a duplicate operation or charge.

Confirms BR14 and the key of [ADR 0007](../architecture/decisions/0007-charges-billed-to-departments.md) (trip and charge kind) and names the kinds; see [ADR 0020](../architecture/decisions/0020-trip-start-waits-for-deposit-hold.md). Open point [P-1](#open-points): compatibility with overtime charged per 15-minute block (BR13).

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

The historical inputs of [US15](user-stories/us15.md) (AC3 and AC6, offline queue) differ from this decision; Jira owns the current criteria (see [external sync](#external-sync-pending)).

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
| BR6, BR18 | D-04 | A blocking fault during an active trip does not end the trip; maintenance after the return; no charge for the fault |
| BR10, BR11, BR23 | D-05, D-07 | Capacity counts vehicles whose current hub is the hub; vehicles in use or in transit have none; BR23 is checked on allocation and relocation too (as ADR 0011 states) |
| BR12 | D-16, D-03 | The trip becomes active only after the hold is accepted; refused: `PAYMENT_REFUSED`, booking kept until no-show; timeout: `PENDING`, retry with the same key |
| BR13, BR24 | D-06 | Full hub: 15 minutes added to the grace, once per trip; delay measured from the planned end |
| BR14 | D-08 | Key = trip + kind (`DEPOSIT_HOLD`, `DEPOSIT_RELEASE`, `DEPOSIT_CAPTURE`, `OVERTIME`) |
| BR1, BR2, BR3, BR22 (UC5) | D-09 | A change is validated as a whole and applied atomically, or not at all |
| BR2, BR9 (UC11) | D-10 | Deactivation cancels future bookings free of charge and frees quota; blocked while a trip is active |

## Open points

None of these is decided here. Each needs the product owner (or the named owner) before the story that depends on it is implemented.

| # | Point | Why it is open | Owner |
| --- | --- | --- | --- |
| P-1 | How each overtime block is identified under D-08 | BR13 charges per started 15-minute block, and ADR 0012 and the v1 domain model foresee ledger entries per overtime block. A key made only of trip and `OVERTIME` distinguishes one overtime operation per trip; if several blocks are charged as separate operations, the key cannot tell them apart. D-08 is not changed; whether overtime is one operation per trip or one per block must be clarified | Product owner |
| P-2 | Counting overtime blocks after the full-hub extension (D-06) | BR13 counts started 15-minute blocks after planned end + grace; D-06 measures the delay from the planned end. With the defaults, a trip ending 26 minutes late after a full hub has 1 started block if counted from the end of the extended grace (25 minutes), and 2 if counted from the planned end. Also undecided: a user who reaches a full hub after the grace has already ended | Product owner |
| P-3 | Detecting stale battery for D-02 | D-02 depends on knowing that a reading is stale (BR5). The staleness display belongs to US07 (WW-27, AC4 and AC6), which D-14 removes from I4; the [divergence register](po-divergences.md) (row 3) also places BR5 in US07. Which I4 story implements the staleness check used at trip start must be planned | Product owner, planning |
| P-4 | A `PENDING` deposit hold that is never retried (D-03) | If the user does not repeat the start, for example because the booking reaches the no-show limit (BR21), how the pending hold is reconciled with Stripe is not decided | Product owner |
| P-5 | SLO7 setup wording | The baseline's SLO7 names a "gateway fake"; under ADR 0019 the fake is a stub of Stripe's HTTP API or Stripe test mode. The threshold is unchanged; only the wording of the setup needs the Google Doc owner | Product Specification owner |

## External sync pending

This repository has no access to the Google Doc or to Jira; the following stay to be done by their owners.

- **Product Specification (Google Doc):** add D-02 to D-11 and D-16 (section 3.2 rules and section 2.6 use cases as listed above), the BR23 wording on allocation and relocation (D-07), the SLO7 wording (P-5); then regenerate the [product baseline](product-baseline.md) with `doc/tools/product_baseline.py` (with `--decision` if an approved parameter changes).
- **Jira:**
  - WW-107: record the decisions above and the open points P-1 to P-5; D-12, D-13, D-15 and D-17 are answered and need no new validation.
  - WW-27 (US07): move out of I4, keep in the backlog (D-14).
  - WW-35 (US15): AC3 and AC6 describe an offline queue, contrary to D-11.
  - WW-30 (US10), WW-31 (US11), WW-32 (US12): check the acceptance criteria against D-02, D-09 and D-04 respectively.
  - D-10: no existing story covers account deactivation (the v1 snapshot drafts account management as N5); attach the decision to that story when it is created.

## Diagrams

These diagrams show the current intent after the I4 decisions; the v1 snapshot diagrams stay as they were.

**Trip start: battery check, deposit hold before activation** (D-01, D-02, D-03, D-08, D-16)

![Trip start sequence](diagrams/i4/trip-start.svg)

**Trip end: full hub, fault during the trip, release and overtime** (D-04, D-05, D-06, D-08)

![Trip end sequence](diagrams/i4/trip-end.svg)

**Booking, trip and deposit hold states** (D-03, D-04, D-09, D-10, D-16)

![Booking, trip and deposit states](diagrams/i4/booking-trip-payment-states.svg)

**Vehicle lifecycle** (D-04, D-05)

![Vehicle lifecycle](diagrams/i4/vehicle-lifecycle.svg)

**Vehicles, hubs and organizations** (D-05, D-07)

![Vehicle and hub association](diagrams/i4/vehicle-hub.svg)
