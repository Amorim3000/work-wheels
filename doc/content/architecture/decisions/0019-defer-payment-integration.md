# 0019. Defer the payment integration; use Stripe directly when it is built

**Status:** Accepted · 2026-12-01 (open product decision D-01 of I4, [WW-107](https://work-wheels-tqs.atlassian.net/browse/WW-107)). It **supersedes in part** [ADR 0007](0007-charges-billed-to-departments.md): only the `PaymentGateway` port, the simulated gateway and the later Stripe adapter. Department billing, the ledger ([ADR 0009](0009-charge-ledger-scope.md)) and the deposit and overtime rules ([ADR 0012](0012-deposit-overtime-and-overdue-trips.md)) are unchanged.

**Refined by** [ADR 0020](0020-trip-start-waits-for-deposit-hold.md) (2026-12-01): order of the deposit hold and the trip start, refused and timed-out holds, idempotency key kinds.

**Context.** ADR 0007 put a `PaymentGateway` port in front of the payment provider: a simulated gateway first, Stripe test mode as a second adapter later. No billing code exists yet ([implementation gaps](../implementation-gaps.md)). Building a port and a simulated adapter now would add an abstraction with one real provider in view and no story that needs it yet.

**Decision.**
- **For now, no payment integration is built:** no `PaymentGateway` port, no simulated gateway and no other payment-integration abstraction.
- **The payment requirements stay:** deposit hold, release and capture, and overtime and overdue charges (FR-P1, FR-P2, BR12 to BR14, BR25, SLO7), with the department attribution of ADR 0007 and the ledger of ADR 0009.
- **When the payment story is developed,** billing calls **Stripe (test mode) directly**.
- **An interface is introduced only for a concrete need** that justifies it (for example, a second provider or a test that cannot be written against Stripe test mode or a stub of its HTTP API), and that need is recorded when it is introduced.

**Consequences.**
- The idempotency rule of ADR 0007 still holds: each charge carries a key built from the trip and the charge kind, and is recorded in the ledger before Stripe is called (BR14). Stripe idempotency keys carry the same key.
- Retry and timeout tests (BR14, SLO7) stub Stripe's HTTP API or use test mode instead of an in-process fake gateway.
- Until the payment story is developed, the ledger has no payment provider behind it; nothing in the code may claim a sandbox payment exists.
- The architecture diagram and the component tables show the payment integration as deferred, not as a planned simulated adapter.

**Rejected.**
- Keeping the `PaymentGateway` port and the simulated gateway now: speculative abstraction before the payment story is developed.
- Dropping the payment requirements: they are required by the guidelines (§4.1).
