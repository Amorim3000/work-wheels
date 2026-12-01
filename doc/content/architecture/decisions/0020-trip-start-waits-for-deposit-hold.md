# 0020. The trip starts only after the deposit hold is accepted

**Status:** Accepted · 2026-12-01 (product-owner decisions D-03, D-08 and D-16 of I4, [WW-107](https://work-wheels-tqs.atlassian.net/browse/WW-107); see [I4 product decisions](../../requirements/product-decisions-i4.md)). It **refines** [ADR 0012](0012-deposit-overtime-and-overdue-trips.md) (when the deposit is held) and [ADR 0007](0007-charges-billed-to-departments.md) with [ADR 0019](0019-defer-payment-integration.md) (idempotency key and the Stripe call), and reverses none of their decisions.

**Context.** ADR 0012 holds the deposit "when the trip starts" but does not say whether the trip becomes active before or after the hold is confirmed, nor what happens when the payment provider refuses the hold or does not answer. The v1 sequence diagram activated the trip before holding the deposit. Under ADR 0019 billing calls Stripe (test mode) directly, so the trip start crosses a network call that can be refused or time out. A timeout does not mean that the original request was not processed.

**Decision.**
- **Order (D-16).** Request the deposit hold; confirm that it was accepted; only then activate the trip and let the user use the vehicle.
- **Refused hold (D-03).** The trip does not start; the user gets `PAYMENT_REFUSED`; the booking is kept until the no-show limit (BR21).
- **Timed-out hold (D-03).** The trip does not start; the payment stays `PENDING`; the operation may be repeated with the **same idempotency key**.
- **Idempotency key (D-08).** Identified by the **trip** and the **operation kind**: `DEPOSIT_HOLD`, `DEPOSIT_RELEASE`, `DEPOSIT_CAPTURE`, `OVERTIME`. Repeating the same logical request never produces a duplicate operation or charge. This is the key of ADR 0007 (trip and charge kind) with the kinds named; it is also sent to Stripe as its idempotency key (ADR 0019).

**Consequences.**
- The ledger entry is recorded before Stripe is called (BR14) and stays `PENDING` until the result is known; the trip is activated only after an accepted result.
- A retried start after a timeout reuses the same key, so it cannot create a second hold.
- Tests: refused hold (no trip, `PAYMENT_REFUSED`, booking still there and released at the no-show limit); timeout (`PENDING`, no trip, retry with the same key, exactly one hold); accepted hold (trip active only afterwards); repeated release, capture and overtime requests (no duplicates).

**Open** (not decided by D-03, D-08 or D-16; listed in the [I4 product decisions](../../requirements/product-decisions-i4.md#open-points)).
- **P-1:** BR13 charges overtime per started 15-minute block and ADR 0012 foresees ledger entries per overtime block; a key made of trip and `OVERTIME` alone does not distinguish several block operations of one trip. Whether overtime is one operation per trip or one per block needs the product owner.
- **P-4:** how a `PENDING` hold that is never retried (for example, the booking reaches the no-show limit) is reconciled.

**Rejected.**
- Activating the trip before the hold is confirmed (the order in the v1 sequence diagram): the vehicle would be in use without an accepted deposit.
- Treating a timeout as a refusal: the original request may have been processed.
