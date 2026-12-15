# 0012. Deposit, overtime and overdue trips

**Status:** Accepted · 2026-11-24, sandbox values and dashboard display 2026-11-25 (product-owner review of the [product specification](../../requirements/product-specification.md)). It **refines** [ADR 0007](0007-charges-billed-to-departments.md) and [ADR 0009](0009-charge-ledger-scope.md) and resolves the deposit timing they left open.

**Refined by** [ADR 0020](0020-trip-start-waits-for-deposit-hold.md) (2026-12-01): the trip becomes active only after the deposit hold is accepted; refused and timed-out holds (D-03, D-16). **Clarified by** [I4 product decisions](../../requirements/product-decisions-i4.md) D-06 (full-hub extension added to the grace, delay measured from the planned end). Follow-up answers of 2026-12-01 (P-1, P-2): overtime is one charge per trip computed at its end, blocks counted from the end of the grace (10 minutes, or 25 after a full hub). Answers to the review of PR #80 (2026-12-14): R-2, the cap is **kept** for the single final charge (a 30-minute booking returned 90 minutes late costs 4 EUR, not 12 EUR) and a full-hub extension granted after the overdue threshold changes nothing; R-4, during a fault recovery no overtime accrues once the fault is reported and the vehicle has been stationary for at least 1 minute, and the deposit is **released** when the operator closes the trip.

**Context.** The guidelines (§4.1) require a deposit and an overtime charge processed in a payment sandbox, shown on the user's dashboard. Staff do not pay personally (ADR 0007); charges are a ledger attribution to the department, not an invoice (ADR 0009). Card pre-authorizations in bike and car sharing are taken when the ride starts and expire after a few days; car-sharing operators charge late returns per time block with a cap.

**Decision.**
- **Deposit:** held when the **trip starts**, released when the trip ends at a hub, **captured** when the user does not return the vehicle and the operator closes the trip after recovering it (see Overdue below; trigger confirmed by the product owner on 2026-11-25). Sandbox amount **10 EUR** (BR12).
- **Overtime:** starts after the planned end plus a **10-minute grace**, charged per **started 15-minute block**, sandbox rate **2 EUR per block** (BR13).
- **Warnings** to the user: 5 minutes before the end (bookings longer than 15 minutes), at the end ("return by HH:MM", the end of the grace) and every 15 minutes while overtime runs. In the MVP they are shown in the app; push or e-mail notifications are an extension (ADR 0017).
- **Overdue:** a trip is overdue when its delay reaches (F − 1) × the booked duration, with F = 2 by default (a 30-minute booking is overdue 30 minutes after its end). From then on the overtime charge stops growing (this is the cap), the operator is alerted and a recovery ticket is created for the operator to assign to a technician (BR25). The vehicle is never shut down remotely.
- **User dashboard:** always shows charges, minimally. A trip without overtime reads "no charge"; the deposit hold and release are not listed as two lines; overtime appears on the trip it belongs to, labelled "billed to department".
- Every value above is a per-organization rule with the stated default; amounts are sandbox values with no monetary effect.

**Consequences.**
- The ledger has entries for deposit hold, release and capture, and for overtime blocks, each with the idempotency key of ADR 0007.
- The deposit is never held for a booking that is cancelled or released as a no-show.
- Tests: grace boundary (no charge at exactly planned end plus grace, one block one minute later), block counting, the overdue threshold and cap, capture when the operator closes a trip after recovering an unreturned vehicle, retry and timeout idempotency.

**Rejected.**
- Deposit at booking confirmation (earlier default of ADR 0007/0009): a booking can be 30 days ahead, longer than a card hold lasts.
- Per-minute overtime: harder to read and gives no real incentive.
- Remote shutdown after the cap: unsafe for a rider in traffic, and there is no real vehicle hardware (§4.3).
- Hiding charges from the end user: the guidelines require them on the user dashboard.
- A no-show fee: in an internal pool it only discourages cancelling.
