# 0007. Charges are billed to the department

**Status:** Accepted · 2026-11-16

**Refined by** [ADR 0009](0009-charge-ledger-scope.md) and [ADR 0012](0012-deposit-overtime-and-overdue-trips.md) (deposit timing, overtime and overdue trips).

**Superseded in part by** [ADR 0019](0019-defer-payment-integration.md) (2026-12-01): no `PaymentGateway` port and no simulated gateway; Stripe is called directly when the payment story is developed. Department billing and the idempotency rule below still hold.

**Refined by** [ADR 0020](0020-trip-start-waits-for-deposit-hold.md) (2026-12-01): the idempotency key below is confirmed as trip and operation kind, with the kinds named (D-08).

**Context.** The MVP requires a deposit and an overtime charge in a payment sandbox. In a service-pool client such as a hospital, staff do not pay personally.

**Decision.** Charges are recorded against the user's department. A `PaymentGateway` port hides the provider: a simulated gateway first, Stripe test mode as a second adapter later. Each call carries an idempotency key built from the trip and the charge kind, and the charge is recorded before the gateway is called and updated with the result. *The port and the simulated gateway are superseded by [ADR 0019](0019-defer-payment-integration.md) on 2026-12-01: Stripe directly, an interface only for a concrete need.*

**Consequences.**
- A retry cannot charge a department twice.
- The user dashboard shows charges attributed to the department.
- Tests use a gateway that can be told to succeed, fail or time out.

**Open.** When the deposit is charged. Default: at booking confirmation, released when the trip ends on time. *Resolved by [ADR 0012](0012-deposit-overtime-and-overdue-trips.md) on 2026-11-24: held when the trip starts.*
