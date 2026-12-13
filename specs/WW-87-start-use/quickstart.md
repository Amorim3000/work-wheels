> Status: **Draft / Pending independent approval.** How a reviewer or implementer validates WW-87 end to end **once implemented**. Nothing here ran; do not read any step as a result. Use test-mode or stub only; never real credentials or live keys.

# Quickstart — validating WW-87

Prerequisites: the integration base of Francisco's stack (see [handoff.md](handoff.md)); Docker; `make up`; backend configured with `work-wheels.billing.stripe.base-url` pointing to the Stripe stub (a separate WireMock process or image; `work-wheels.billing.stub=true`; tests start it themselves) **or** a personal Stripe **test** key in `STRIPE_SECRET_KEY` for the opt-in suite.

1. Seed: one organization, one department (quota ≥ 1), one hub with a free place, one active `ELECTRIC_BIKE` allocated and placed at the hub with fresh telemetry at 80%, an employee persona.
2. **AC1/AC7:** create a booking starting now (WW-30). After at most one clock tick the vehicle is `RESERVED`. `POST /api/v1/bookings/{id}/trip` → `201`, vehicle `IN_USE` with no current hub, booking `STARTED`, ledger `DEPOSIT_HOLD SUCCEEDED`; the stub log shows one PaymentIntent created, one confirm.
3. **AC4:** repeat the call → `200`, same trip; stub log unchanged.
4. **AC2:** set the vehicle battery to 19 → start swaps to a second eligible vehicle; with no second vehicle → `409 VEHICLE_UNAVAILABLE`, no ledger row, zero stub requests. Stop the telemetry for the vehicle for longer than the staleness limit → same behaviour.
5. **AC3:** `POST /api/v1/trips` with an `Idempotency-Key`; repeat with the same key → `200`, same booking; same key with another body → `409 IDEMPOTENCY_KEY_REUSED`; `GET /api/v1/trips/{id}` of the new trip → `200`.
6. **AC5:** call the start route as another employee → `404`.
7. **AC8a/8b/8c:** configure the stub to decline → `409 PAYMENT_REFUSED`, booking present; start again → new attempt. Configure a timeout after execution → `409 PAYMENT_PENDING`, ledger `PENDING`; repeat → one hold. Cancel the booking while the hold is accepted but the trip not active → the hold is cancelled once (stub log).
8. **AC6:** move the injected clock past the deadline → booking `RELEASED`, vehicle `AVAILABLE`, quota free.
9. **Restart:** stop the application between steps of AC8b and start it again; the reconciler resolves the entry; no duplicate in the stub log.
10. Checks: `make test`, `make integration`, `make frontend-build`, `make verify`; opt-in `-Dgroups=stripe-test-mode` by a person with a test key.

Expected invariants after every run: [contracts/billing-ledger-and-deposits.md](contracts/billing-ledger-and-deposits.md) "Invariants".
