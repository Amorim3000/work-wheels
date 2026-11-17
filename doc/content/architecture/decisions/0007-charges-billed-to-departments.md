# 0007. Charges are billed to the department

**Status:** Accepted · 2026-11-16

**Context.** The MVP requires a deposit and an overtime charge in a payment sandbox. In a service-pool client such as a hospital, staff do not pay personally.

**Decision.** Charges are recorded against the user's department. A `PaymentGateway` port hides the provider: a simulated gateway first, Stripe test mode as a second adapter later. Each call carries an idempotency key built from the trip and the charge kind, and the charge is recorded before the gateway is called and updated with the result.

**Consequences.**
- A retry cannot charge a department twice.
- The user dashboard shows charges attributed to the department.
- Tests use a gateway that can be told to succeed, fail or time out.

**Open.** When the deposit is charged. Default: at booking confirmation, released when the trip ends on time.
