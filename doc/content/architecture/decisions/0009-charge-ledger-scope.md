# 0009. Charge ledger scope

**Status:** Accepted · 2026-11-23 (proposed 2026-11-19). It **refines** [ADR 0007](0007-charges-billed-to-departments.md) and reverses none of its decisions.

**Refined by** [ADR 0012](0012-deposit-overtime-and-overdue-trips.md) (deposit timing, overtime blocks, overdue trips and sandbox values), 2026-11-24.

**Context.** ADR 0007 records charges against the user's department. The guidelines require a deposit and an overtime charge in a payment sandbox or simulated gateway, and a user dashboard that shows the user's uses and charges (§4.1). They put invoicing the institutional client, and real payments, out of scope (§4.3). ADR 0007 does not say that department attribution is not an invoice, and leaves the deposit timing open.

**Decision.**
- The `billing` module keeps a **ledger** of entries: deposit hold, deposit release, overtime charge. Each entry references the trip, the user and the department, and carries the idempotency key defined in ADR 0007.
- The end user sees *their own* entries on the dashboard, labelled "billed to department". The client manager sees totals per department as a report.
- No invoice, statement, payment request or collection from the client is produced. Amounts are sandbox values with no monetary effect.
- Deposit amount, overtime rate and grace period are per-organization rules. Their default values are **hypotheses** to confirm with the product owner. *Set by [ADR 0012](0012-deposit-overtime-and-overdue-trips.md): 10 EUR deposit, 2 EUR per 15-minute block, 10-minute grace.*
- The deposit is held at booking confirmation and released when the trip ends within the booked period; this is the open default stated in ADR 0007 and stays open until accepted. *Superseded by [ADR 0012](0012-deposit-overtime-and-overdue-trips.md) on 2026-11-24: held when the trip starts, captured if the vehicle is not returned.*

**Consequences.**
- Everything stays inside the accepted payment-gateway port and sandbox boundary. *The port is superseded by [ADR 0019](0019-defer-payment-integration.md) on 2026-12-01: the sandbox boundary stays (Stripe test mode, called directly).*
- Exposing a department total as a report is not B2B billing, but a future invoice export would be and needs its own decision.
- Tests need cases for idempotent retry, gateway timeout, deposit release and overtime boundary values.

**Rejected.** Charging the individual user: contradicts ADR 0007 and the service-pool context. Producing client invoices: out of scope.
