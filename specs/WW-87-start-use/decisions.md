# WW-87 implementation decisions and authorization

## PO authorization

Afonso Amorim, acting as Product Owner and responsible for WW-87 and WW-88, explicitly authorized integral implementation in this session on 2026-12-16, incorporating the decisions already published. This is implementation authorization only; it is not represented as an independent QA approval, test-design approval, human code review, Xray execution, or acceptance sign-off.

## Product decisions incorporated

Source: [PO comment on PR #125, Q-23](https://github.com/Amorim3000/work-wheels/pull/125#issuecomment-7776316568), Afonso Amorim, 2026-12-16. The following existing test oracles now govern implementation:

1. Freshness uses the existing `FreshnessPolicy`; age equal to its limit is fresh and only greater age is stale.
2. Battery, freshness, and start eligibility are checked immediately before requesting the hold. A drop in battery or freshness during that payment does not alone refuse activation. Activation still rechecks hard safety, authorization and lifecycle conditions: blocking fault/maintenance, physical availability at the hub, relocation, cancellation/release and account deactivation. A replacement must itself be eligible. Trip activation requires a confirmed deposit.
3. A new start is rejected at or after the stored deadline `min(start + noShow, end)`. An operation initiated before that deadline retains the approved 45-second in-flight grace.
4. Reuse WW-30's shared BR20 selector: up to 60 minutes, slack first and battery on a tie; at or above 60 minutes, battery first then actual slack. No previous booking means unbounded slack. Unknown battery ranks last where permitted; identifier/id ties stay deterministic. Sixty minutes is a ranking threshold only.
5. One employee can have only one active trip, including overdue trips. Concurrent distinct starts cannot both activate; same-operation retries remain idempotent.
6. A late returned or maintenance released vehicle can be reserved on the next clock tick for the next confirmed booking only while its start window remains open and it is still assigned and eligible. Cancelled/released bookings and expired windows are excluded.
7. Deposit amount and currency are frozen from the booking; retries preserve the original provider parameters.
8. Refusal precedence follows the start plan/REST contract, first failure wins; retain WW-30's refusal classifier and authorization/tenant-existence protections.
9. UI copy/presentation is an implementation choice within the existing states and accessibility oracles; no extra PO wording approval is needed.

Other applicable published WW-87 decisions incorporated from [PR #125](https://github.com/Amorim3000/work-wheels/pull/125): XD-09 stores `min(start + noShow, end)`; Q-02/Q-08 use a two-step PaymentIntent hold whose id is stored before confirmation, and the reconciler retrieves by that id but never confirms or activates; Q-04 allows the 45-second in-flight grace for a start initiated before the no-show deadline; Q-06 refusal of immediate use cancels the just-created booking and frees vehicle/quota, while a future booking remains until its deadline; Q-07 uses `pm_card_visa` in Stripe test mode; Q-12 keeps the planned end on a late start; Q-13 requires start at/after `start_at` and equivalent vehicles to match organization, hub and type while active and not in maintenance (no department vehicle-type restriction); Q-14 keeps overtime separate from the deposit hold, with overdue hold expiry an acknowledged MVP limitation; Q-19 relocation first attempts all-or-nothing reassignment of future bookings; Q-21 uses the shared per-subject limiter, a Stripe-call bulkhead and at most three refused attempts per booking; Q-22 aligns Table 4.4. These remain product input, not independent review evidence.

## Decisions confirmed for this implementation continuation

- **D-03 over Q-06 (2026-12-19, confirmed by the user):** a refused deposit keeps the booking `CONFIRMED` until the no-show limit, for immediate use as well. This replaces the earlier Q-06 answer (cancel the immediate-use booking). Code, UI (same `Idempotency-Key` after `PAYMENT_REFUSED`), tests and contract follow D-03.

- **Q-21:** at most 10 start requests per employee subject in a rolling 60-second window, shared by `POST /bookings/{id}/trip` and `POST /trips`. Configure the request count and window. The MVP limiter is in backend memory for one application instance. Retain the separate maximum of three refused payment attempts per booking.
- **XD-22:** an early completed return releases counted quota by shrinking `quota_end` to `min(quota_end, actual_end)`. Do not change `blocked_until`.

These are PO decisions from the user for the 2026-12-17 continuation. They replace the obsolete “pending” notes in earlier checkpoints; they do not imply independent QA approval.

The published decision also requests reconciliation of both Spec Kits and their affected oracles. It explicitly implies no independent QA sign-off or test execution.
