# 0020. The trip starts only after the deposit hold is accepted

**Status:** Accepted · 2026-12-01 (product-owner decisions D-03, D-08 and D-16 of I4, [WW-107](https://work-wheels-tqs.atlassian.net/browse/WW-107); see [I4 product decisions](../../requirements/product-decisions-i4.md)). It **refines** [ADR 0012](0012-deposit-overtime-and-overdue-trips.md) (when the deposit is held) and [ADR 0007](0007-charges-billed-to-departments.md) with [ADR 0019](0019-defer-payment-integration.md) (idempotency key and the Stripe call), and reverses none of their decisions.

**Context.** ADR 0012 holds the deposit "when the trip starts" but does not say whether the trip becomes active before or after the hold is confirmed, nor what happens when the payment provider refuses the hold or does not answer. The v1 sequence diagram activated the trip before holding the deposit. Under ADR 0019 billing calls Stripe (test mode) directly, so the trip start crosses a network call that can be refused or time out. A timeout does not mean that the original request was not processed.

**Decision.**
- **Order (D-16).** Request the deposit hold; confirm that it was accepted; only then activate the trip and let the user use the vehicle.
- **Refused hold (D-03).** The trip does not start; the user gets `PAYMENT_REFUSED`; the booking is kept until the no-show limit (BR21).
- **Timed-out hold (D-03).** The trip does not start; the payment stays `PENDING`; the operation may be repeated with the **same idempotency key**.
- **Idempotency key (D-08).** Identified by the **trip** and the **operation kind**: `DEPOSIT_HOLD`, `DEPOSIT_RELEASE`, `DEPOSIT_CAPTURE`, `OVERTIME`. Repeating the same logical request never produces a duplicate operation or charge. This is the key of ADR 0007 (trip and charge kind) with the kinds named; it is also sent to Stripe as its idempotency key (ADR 0019), which protects retries of the same POST only. Recovering a hold uses the stored PaymentIntent id (R-1 below).

**Consequences.**
- The ledger entry is recorded before Stripe is called (BR14) and stays `PENDING` until the result is known; the trip is activated only after an accepted result.
- A retried start after a timeout reuses the same key, so it cannot create a second hold.
- Tests: refused hold (no trip, `PAYMENT_REFUSED`, booking still there and released at the no-show limit); timeout (`PENDING`, no trip, retry with the same key, exactly one hold); accepted hold (trip active only afterwards); repeated release, capture and overtime requests (no duplicates); a booking released at the no-show limit with a `PENDING` hold voids it once; the PaymentIntent id is stored before confirmation; recovery after a lost response or a restart retrieves by that id, never confirms and never activates a trip (R-1).

**Follow-up** (left open by D-03, D-08 and D-16; P-1 and P-4 answered by the product owner on 2026-12-01, R-1 on 2026-12-14, see [I4 product decisions](../../requirements/product-decisions-i4.md#follow-up-answers-p-1-to-p-5)).
- **P-1:** BR13 charges overtime per started 15-minute block, and a key made of trip and `OVERTIME` alone cannot distinguish several block operations. *Answer: overtime is **one** `OVERTIME` operation per trip, the number of started blocks × the rate, charged at the end of the trip or when an overdue trip is closed; the key of D-08 is unchanged.*
- **P-4:** a `PENDING` hold that is never retried. *Answer: when a booking ends without a trip (no-show or cancellation), the system queries Stripe with the same idempotency key and voids the hold if it exists, otherwise closes the entry; automatic and idempotent.* Refined by R-1: the hold is retrieved by its stored PaymentIntent id, not looked up by idempotency key.
- **R-1** (review of PR #80, answered by the product owner on 2026-12-14, see [I4 product decisions](../../requirements/product-decisions-i4.md#r-1-payment-reconciliation-and-paymentintent-recovery)): how a hold accepted by Stripe whose response was lost is recovered, also after a restart and when the booking ends meanwhile. *Answer: a **two-step hold**: create the PaymentIntent, **store its id** on the ledger entry, then confirm. Recovery retrieves the PaymentIntent **by that id** and never relies on search or on idempotency keys after 24 hours. The reconciler **only voids or closes** holds: it **never confirms and never activates a trip**. If the booking was cancelled or expired before activation, the hold is voided.*

**Rejected.**
- Activating the trip before the hold is confirmed (the order in the v1 sequence diagram): the vehicle would be in use without an accepted deposit.
- Treating a timeout as a refusal: the original request may have been processed.
