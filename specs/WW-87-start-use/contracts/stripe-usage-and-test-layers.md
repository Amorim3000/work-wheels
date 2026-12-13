> Status: **Draft / Pending independent approval.** Owner: billing (this story). Describes how billing calls Stripe test mode directly (ADR 0019, D-01) and the four layers that must never be confused. Every Stripe statement is tagged with the verification record in [../research.md](../research.md) section A (S1–S25). Nothing here was executed; no credential was used.

# Stripe usage and test layers

## 1. The four layers (kept apart on purpose)

| Layer | What it is | Exists as | Status |
|---|---|---|---|
| **Production implementation** | `billing.application.StripeClient`: a concrete class using `RestClient` to call `https://api.stripe.com` (base URL configurable) with a **test-mode** secret key from the environment. No interface, no simulated adapter, no profile that skips the hold. | code | designed |
| **HTTP stub used in tests** | WireMock as a **test-scoped** dependency (`org.wiremock:wiremock-standalone`, `app/backend/pom.xml:145-149` on the composed tree WW-33 a797945 + WW-24 00954d9, introduced by WW-117; it is not on `origin/main` 20e7711) with a small response transformer that emulates Stripe's idempotency store, PaymentIntent state and failure injection. Replaces **Stripe over HTTP**, not our class. Used by Cucumber, integration and SLO7 tests. A stub for a dev/CI stack is a **separate WireMock process or image** reached through the configurable base URL: a test-scoped jar cannot back a Compose service. | test code (+ a separate stub image if wanted) | designed |
| **Stripe test-mode tests** | A small opt-in suite (`@Tag("stripe-test-mode")`, skipped without `STRIPE_TEST_SECRET_KEY`) that runs the same scenarios against real Stripe test mode and checks that the stub matches (S4, S14, S20, S21). Run by a person with a test key; never in default CI; never with live keys. | test code | designed |
| **Acceptance evidence** | Cucumber results against the stub (CI) **plus** one recorded test-mode run attached to the story, then QA/PO acceptance. A green stub run is **not** acceptance and is not evidence about Stripe (QA Manual §2.3). | evidence | none yet |

Contradiction: the Product Specification still says "sandbox or simulated gateway" (FR-P1, BR12) and "gateway fake" (SLO7, Table 4.2). ADR 0019 and P-5 (PR #80, unmerged) say Stripe directly and a stub of its HTTP API; the Product Specification owner must update. Until then this spec follows ADR 0019/P-5.

## 2. Configuration (all from the environment; none in the repository)

| Key | Meaning |
|---|---|
| `work-wheels.billing.stripe.secret-key` | `STRIPE_SECRET_KEY`. Startup check: must start with `sk_test_` (verified prefix, S22) or `rk_test_` (assumed, S22); anything else (including `sk_live_`) disables the client and every start answers `503 PAYMENT_NOT_CONFIGURED`. |
| `…base-url` | default `https://api.stripe.com`; tests and dev point to the stub. A host other than `api.stripe.com` is accepted only with a test-mode key prefix **and** an explicit `work-wheels.billing.stub=true`; otherwise the client is disabled (the key is never sent to an arbitrary host) |
| `…max-concurrent-calls` | the bulkhead N (Proposed, PO/Nuno); see the abuse-control section of [billing-ledger-and-deposits.md](billing-ledger-and-deposits.md) |
| `…api-version` | pinned dated version (S, docs show `2026-11-18.endive`); sent in the `Stripe-Version` header |
| `…connect-timeout`, `…read-timeout` | 3 s and 10 s (proposed) |
| `…deposit-payment-method` | PaymentMethod id used for every deposit; `pm_card_visa` in test mode (S18). Open: Q-07 (staff do not pay personally, ADR 0007). |

## 3. Operations (only four endpoints)

| Our step | Request | Idempotency-Key | Notes |
|---|---|---|---|
| hold, step 1 | `POST /v1/payment_intents` `amount`, `currency`, `capture_method=manual`, `payment_method_types[]=card`, `metadata[trip_id]`, `metadata[kind]`, `metadata[ledger_entry_id]` (no `confirm`) | `trip:{tripId}:DEPOSIT_HOLD/create` | creates, holds no funds (S2). Metadata per S12. |
| hold, step 2 | `POST /v1/payment_intents/{id}/confirm` `payment_method`, `error_on_requires_action=true` (and `return_url` only if S21 proves it necessary) | `trip:{tripId}:DEPOSIT_HOLD/confirm` | accepted → `requires_capture` (S1, S19) |
| read | `GET /v1/payment_intents/{id}` | none (GET, S5) | used by recovery; read-after-write consistency is assumed (S14) |
| release / void | `POST /v1/payment_intents/{id}/cancel` | `trip:{tripId}:DEPOSIT_RELEASE` | frees the hold (S3); "already canceled" is success after a retrieve (S4) |
| capture (WW-118) | `POST /v1/payment_intents/{id}/capture` | `trip:{tripId}:DEPOSIT_CAPTURE` | not called by this story |

Key rules: derived from the ledger row only; ≤ 255 characters (S5); parameters identical on every replay (S7); never a random key (a random key would defeat replay); the suffix exists only on the wire, the ledger key stays D-08's `trip:{tripId}:{kind}`. SDK-style automatic retries are not used: the only retries are ours, with the same key (S23).

## 4. Outcome classification (what the code must do with each answer)

| Observation | Meaning | Ledger | User sees |
|---|---|---|---|
| `create` 200 with id | intent exists, no funds | PENDING + `provider_ref` | continues |
| `confirm` 200, `status=requires_capture` | **hold accepted** (S1) | SUCCEEDED | trip activates |
| `confirm` 4xx `card_error` / payment error; intent back to `requires_payment_method` | refused (S19, S20 shape unverified) | FAILED | `PAYMENT_REFUSED` |
| `confirm` 200 with `requires_action` (or error because of `error_on_requires_action`) | cannot complete off-session | FAILED (no funds are held; the PaymentIntent is left as it is, `trip_id` in its metadata) | `PAYMENT_REFUSED` |
| `4xx` parameter error (`400`, `401`, `403`) | our bug or misconfiguration; Stripe did not execute or saved the same error | stays PENDING, alert; after N attempts FAILED with `PAYMENT_UNRESOLVED` | `503`/`PAYMENT_PENDING` per cause; never silently ignored |
| `409` | same key still executing (S11) | PENDING | `PAYMENT_PENDING`; retry same key |
| `429` | rate limited (Stripe: 25 requests per second per endpoint and in sandbox, 100 in live mode, S25) | PENDING, backoff; metric `workwheels.billing.provider.calls{outcome=RATE_LIMITED}` + alert | `PAYMENT_PENDING` |
| `5xx` (incl. `500`) | indeterminate (S10); **Stripe saves `500` responses for 24 h under the same `Idempotency-Key` (S6)**. On `confirm`, first `retrieve`: if `requires_capture` → `SUCCEEDED`; if declined → `FAILED`; if still unconfirmed (`requires_payment_method`/`requires_confirmation`) and `500` was returned, mark attempt `START_FAILED` + `requestRelease` so the user's next tap uses a new `tripId` instead of looping on a 24 h replayed `500`. Same on explicit `create` `500` with null `provider_ref` | `START_FAILED` (explicit `5xx` body) / `PENDING` (unknown) | `PAYMENT_PENDING` / retry opens fresh attempt |
| timeout, reset, DNS | unknown | PENDING | `PAYMENT_PENDING` |
| retrieve says `requires_capture` | hold exists | SUCCEEDED | next retry activates |
| retrieve says `canceled` | no hold (expired, cancelled by us) | FAILED if we never wanted it cancelled, CLOSED if the booking ended | |
| retrieve says `requires_confirmation` or `requires_payment_method` without payment error | `confirm` did not execute | PENDING, user retry will `confirm` (replay-safe within 24 h) | |

`Stripe-Should-Retry` is read but not authoritative. Response bodies are validated (status enum, id prefix `pi_`, amount equals the ledger amount) before being trusted.

## 5. The stub contract (what WireMock must emulate to be a fair oracle)

1. Idempotency store keyed by `Idempotency-Key`: first execution saved (status + body, **including 4xx/5xx after execution begins**); same key + same parameters → saved response with `Idempotent-Replayed: true`; same key + different parameters → Stripe-shaped error; concurrent same key → `409`; validation failures not saved (S5–S7, S11).
2. A switch to **forget keys after N seconds** to model the 24-hour pruning (S8), so post-prune behaviour can be tested without waiting.
3. PaymentIntent state machine: `requires_payment_method` → (confirm) → `requires_capture` | back to `requires_payment_method` with `last_payment_error`; `cancel` from any cancelable status → `canceled`; cancel of `canceled` → error (S3, S4); expiry after a configurable time → `canceled` (S15).
4. Test payment methods mapped to behaviours: `pm_card_visa` accepted; `pm_card_visa_chargeDeclined` declined; `pm_card_visa_chargeDeclinedInsufficientFunds` declined (S18).
5. Failure injection **per call**: delay beyond our timeout *after executing* (response lost), delay *before* executing, connection reset after executing, `500` after executing, `500` before executing, `409`, `429`; counters and a request log (operation, key, replayed?, parameters hash).
6. Counters the oracles read: PaymentIntents created per `metadata.trip_id`; confirm **executions** (not replays) per intent; intents holding funds per trip; cancel executions per intent.

## 6. SLO7 protocol (P-5: "stub of Stripe's HTTP API or test mode that fails and times out"; threshold 0 duplicates after 100 forced retries and timeouts)
- **Setup:** PostgreSQL via Testcontainers, the real application context, the stub. One scenario run = one start attempt driven to a final state under injected failures.
- **Forced retries/timeouts:** 100 injected events spread over runs: lost-after-execute timeouts and resets on `create`, on `confirm` and on `cancel`; `500` before and after execution; `409`; plus 100 parallel identical start requests per trip; plus the application context closed and reopened mid-flow (restart) in a fraction of the runs.
- **Oracle (independent of the implementation):** (a) ledger: `GROUP BY (trip_id, kind) HAVING COUNT(*) > 1` returns no row; (b) stub: exactly one PaymentIntent per `metadata.trip_id`, at most one executed `confirm` and at most one funds-held intent per trip, cancel executed at most once per intent; (c) final state consistent: trip `IN_PROGRESS` ⇔ hold `SUCCEEDED`.
- **Harness validity and negative control:** a control client that sends the same request twice **without** an idempotency key must create two PaymentIntents in the stub (proves the counters see duplicates), and an oracle self-test feeds the oracle a hand-made duplicate and expects a failure. Removing the key header from the application's own requests is informative only: a correct application may avoid duplicates through its own ledger, so zero duplicates there does not prove the oracle blind.
- **Added oracle (cancel during `create`):** a cancellation or a deactivation injected between "`create` sent" and "`create` answered" ends with no funds held and exactly one release (the conditional writes and the release row, see the billing contract).
- **Not a production-load test.** 100 is the official number; the suite may run more.
- **Limit:** what the stub cannot prove is Stripe's real behaviour; the test-mode suite and the recorded run cover S4, S14, S20, S21.

## 7. Security and privacy
Secret key never logged, never in the repository, never in test fixtures (the stub accepts any key). No card data enters our system, only a PaymentMethod id. Error messages from Stripe are stored redacted (code and type only). Never run payments: this spec describes calls only; the tests use the stub or a person's own test key.

## 8. Contract tests (planned)
`StripeClient` against the stub for every row of section 4; header and parameter assertions (key per step, identical parameters on replay, metadata present); startup refusal for a non-test key; redaction test; opt-in test-mode parity suite.
