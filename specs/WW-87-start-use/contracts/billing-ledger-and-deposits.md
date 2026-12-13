> Status: **Draft / Pending independent approval. Approver: none.** Owner: billing (this story builds the module, the hold and the single release operation; WW-88 calls `Settlement.onTripEnded`; WW-118 adds `OVERTIME` and `DEPOSIT_CAPTURE`, with Nuno). Proposed; no billing code exists anywhere. Table: [../data-model.md](../data-model.md). Stripe details: [stripe-usage-and-test-layers.md](stripe-usage-and-test-layers.md). This file is the only text of these operations; other stories cite it (WW-31 cancel, WW-88 return, WW-118).

# Billing ledger and deposit-state contract

## Rules (official or recorded)
Ledger entry recorded **before** the provider call (BR14, ADR 0020); key = trip + kind (D-08), `trip:{tripId}:{kind}`; charges attributed to the department, no invoice (BR15); a repeat never duplicates an operation (D-08); kinds `DEPOSIT_HOLD`, `DEPOSIT_RELEASE`, `DEPOSIT_CAPTURE`, `OVERTIME` (D-08); one `OVERTIME` per trip (P-1). The status set `PENDING|SUCCEEDED|FAILED|CLOSED` is **[ENG]** (Q-02): no source defines it.

Dependencies: booking calls `billing.api` only (`Deposits`, `Settlement`). Billing never reads booking tables or `booking.api`, and the ledger has no foreign key to `trip`. Billing depends only on `organization.api.TenantContext` and the JDK `Clock`; no shared-kernel package exists in the code (packages today: `api fleet iam maintenance organization reporting seed telemetry`, branch composed from WW-33 a797945 + WW-24 00954d9). A new `BillingArchitectureTest` forbids billing → booking.

## `billing.api.Deposits` (called only by booking)
| Method | Transaction | Semantics | Outcomes (returned, not thrown) |
|---|---|---|---|
| `prepareHold(DepositRequest)`, `DepositRequest = {tripId, organizationId, departmentId, amountCents, currency}` | **`MANDATORY`** in the caller's Tx1; ledger is the last lock | if a `DEPOSIT_RELEASE` row exists for the trip: nothing. Else insert `DEPOSIT_HOLD PENDING` if absent (`ON CONFLICT (trip_id, kind) DO NOTHING`), freeze amount, currency and the configured payment method, and try to take the lease: one conditional update that sets `lease_owner = <new random uuid>` and `lease_until = now + lease` only when the lease is free or expired. Returns a `HoldClaim {entryId, leaseOwner}` when taken | `NEW`, `RESUMED` (lease taken on an existing `PENDING` row), `BUSY` (lease live elsewhere), `RELEASE_REQUESTED`, `ALREADY_SUCCEEDED`, `ALREADY_FAILED`, `ALREADY_CLOSED` |
| `executeHold(HoldClaim)` | **none** (no transaction, no row lock held by the caller; internal short transactions only) | the protocol below; classifies the answer (plan §2), settles the row, clears the lease | `SUCCEEDED`, `REFUSED`, `PENDING` (unknown, lease lost or Stripe not called; lease released, `next_attempt_at` set), `RELEASE_REQUESTED` (a release row exists; `confirm` was not sent) |
| `holdStatus(tripId)` | read-only | current status of the hold row | `NONE` or the status |
| **`ReleaseOutcome requestRelease(UUID tripId, ReleaseReason reason)`** | **`MANDATORY`** in the caller's transaction; `ledger_entry` is the last lock; no Stripe call | the one operation "stop holding for this trip". If a `DEPOSIT_HOLD` row exists in `PENDING` or `SUCCEEDED`, insert `DEPOSIT_RELEASE PENDING` (`ON CONFLICT (trip_id, kind) DO NOTHING`). If the hold is `FAILED`, `CLOSED` or absent, insert nothing. **It never changes the hold row.** | `QUEUED`, `ALREADY_QUEUED`, `NOTHING_HELD` |
| `Settlement.onTripEnded(TripEndFacts)` | **`MANDATORY`**, called by WW-88's return transaction | calls `requestRelease(tripId, TRIP_ENDED)` and returns its outcome. `NOTHING_HELD` at return is an anomaly (invariant I-T1 of the data model): metric `workwheels.billing.release.nothing_held` + alert; the return is not blocked. WW-118 extends it with `OVERTIME` (capture from the hold or a separate charge stays open: Q-14, Nuno, P-1) | as `requestRelease` |

`ReleaseReason` = `BOOKING_CANCELLED`, `BOOKING_RELEASED`, `START_FAILED`, `TRIP_ENDED`: a metric tag only, no column. `ReleaseOutcome` is billing's type; fleet's is `ReservationReleaseOutcome`. `TripEndFacts(tripId, organizationId, departmentId, plannedEnd, actualEnd, bookedDuration, fullHubExtensionGranted, wasOverdue)` is the record WW-88 fills; defined here so WW-88 and WW-118 do not restate it.

Callers of `requestRelease`: the shared per-booking cancel step (WW-30 `BookingCancellation`, used by WW-31's cancel and by the person-unavailable port; extended by this story, see [trip-lifecycle.md](trip-lifecycle.md)), the booking clock's no-show release, Tx2 failures, and `Settlement.onTripEnded`. The names `voidIfHeld` and `requestVoid` do not exist.

Failure behaviour: an unexpected exception inside `prepareHold`/`requestRelease` rolls back the caller (it is in the caller's transaction); `executeHold` never throws for a provider outcome and never throws on timeout.

## Hold protocol and the lease token (closes the cancel-during-`create` race)
`lease_owner uuid` sits next to `lease_until`. **Every write of `executeHold` is conditional**: `… WHERE id = :id AND status = 'PENDING' AND lease_owner = :me AND lease_until > now()`. Zero rows means the lease was lost: stop, report `PENDING`, change nothing else.

| Step | Write | Extra condition |
|---|---|---|
| 1 | bulkhead permit (see below), then `create` if `provider_ref` is null; store `provider_ref` | none |
| 2 | set `confirm_requested_at` | `AND NOT EXISTS (SELECT 1 FROM ledger_entry r WHERE r.trip_id = :trip AND r.kind = 'DEPOSIT_RELEASE')`. Zero rows → stop **before** `confirm` |
| 3 | `confirm`, classify | none |
| 4 | settle (`SUCCEEDED` or `FAILED`), clear the lease | none |

If a release commits after the check of step 2, `confirm` may hold funds. That is covered, not prevented: the reconciler, finding a `DEPOSIT_RELEASE PENDING` row, cancels them (next section). So **money is never held without a release path**, and `confirm` is never sent once a release row is visible.

## Reconciler (billing job)
- Runs once at startup and every 60 s. The listing runs in its own short read-only transaction in system scope (`TenantContext.system(() -> tx.execute(...))`, pattern of `JdbcMembershipService.inSystemScope`); each row is then processed in a new transaction opened under `TenantContext.call(Scope.of(row.organizationId()), …)`; the organization comes from the listed row or event, never from a payload; system scope is not authorization (XD-16). A row is claimed with `FOR UPDATE SKIP LOCKED` in `Scope.of(row.organizationId())` (the `DEPOSIT_HOLD` listing skips rows that already have a `DEPOSIT_RELEASE` row, and any `DEPOSIT_RELEASE` reconciler path also claims/leases `DEPOSIT_HOLD` if `PENDING`, locking `DEPOSIT_HOLD` → `DEPOSIT_RELEASE` by `id` order so two workers never process the same `trip_id` concurrently), the claim commits, Stripe is called outside any transaction, and the result is settled in a new short transaction under the row's organization.
- Allowed provider operations: **retrieve**, **replay `create`**, **cancel**. Never `confirm`, never `capture`.
- Billing acts on its own rows only. There is **no void sweep that joins `trip`**: the `DEPOSIT_RELEASE` row is the intent.
- On a `DEPOSIT_HOLD PENDING` row without a release row: classification table and 24-hour rules in plan §7.
- On a `DEPOSIT_RELEASE PENDING` row:

| Hold row | Action | Release row ends |
|---|---|---|
| lease live | wait (next tick) | `PENDING` |
| `FAILED` or `CLOSED` | no Stripe call | `CLOSED` |
| `PENDING`, no `provider_ref`, `created_at` younger than 24 h | replay `create` with the same key to get the id (same parameters, so Stripe returns the same PaymentIntent), store `provider_ref` on the hold, then cancel; in the settlement tx transition `DEPOSIT_HOLD -> CLOSED` and `DEPOSIT_RELEASE -> SUCCEEDED` (copying `provider_ref`) | `SUCCEEDED` (hold `CLOSED`) |
| `PENDING`, no `provider_ref`, older than 24 h | no call: no `confirm` can have been sent (`CHECK (confirm_requested_at IS NULL OR provider_ref IS NOT NULL)`) | hold `CLOSED`, release `CLOSED` |
| has `provider_ref` (`PENDING` or `SUCCEEDED`) | retrieve; **unconditionally** call `POST /cancel` with key `trip:{id}:DEPOSIT_RELEASE` whenever status is not `canceled` (even on `requires_payment_method`/`requires_confirmation`, closing the in-flight `confirm` race); in settlement tx (locking `DEPOSIT_HOLD -> DEPOSIT_RELEASE` by `id`), transition `DEPOSIT_HOLD` out of `PENDING` (`requires_capture` → `SUCCEEDED`; declined/error → `FAILED`; `requires_payment_method`/`requires_confirmation`/`canceled` without capture → `CLOSED`) and set `DEPOSIT_RELEASE` (copying `provider_ref`) to `SUCCEEDED` (or `CLOSED` if already `canceled` with no capture — unify on one rule, `Q-02`) | `SUCCEEDED` (hold terminal) |

The age is taken from the hold row's `created_at`: Stripe's key retention starts at the first execution, which cannot be earlier, so "younger than 24 h" is the safe side.
- The "unresolved for more than 24 h" path of the hold also inserts the `DEPOSIT_RELEASE PENDING` row first, through the same insert (BR14: no provider call without its ledger row); only then is a cancel sent.
- Idempotent: running it twice, or two instances at once, cannot create a second PaymentIntent or a second cancel effect (same keys, `SKIP LOCKED`, lease).

## Abuse control around Stripe (Proposed; values pending PO)
Hold and release calls come from request threads on one platform key shared by every organization. Controls, owned by this story:
- **Bulkhead:** at most N concurrent Stripe calls process-wide (N Proposed; Stripe allows 25 requests per second per endpoint and in sandbox, 100 in live mode, research S25). When no permit is free, `executeHold` does not call Stripe, releases its lease, the row stays `PENDING`, the start answers `409 PAYMENT_PENDING` and the reconciler continues.
- Per-subject rate limit and per-booking attempt cap: [trip-start-api.md](trip-start-api.md).
- Metric `workwheels.billing.provider.calls{outcome=RATE_LIMITED}` counts Stripe `429` answers and bulkhead refusals, with an alert.

## Lock order
Global order: `account (SHARE for the acting user, UPDATE for admin) -> membership -> organization (SHARE inside lockQuota, UPDATE for allocation or capacity) -> department (UPDATE) -> maintenance advisory lock -> ticket -> booking -> trip -> vehicle (FOR NO KEY UPDATE) -> hub (FOR UPDATE) -> ledger_entry`; rows of one type ascending by id; `lockQuota` never after a booking, trip, vehicle or hub lock. Billing-only transactions touch nothing else. No Stripe call under any lock (invariant I3).

## Invariants (checked by tests after every concurrency and recovery run)
1. `COUNT(*) GROUP BY (trip_id, kind) > 1` is 0.
2. A trip `IN_PROGRESS` has a `DEPOSIT_HOLD` row `SUCCEEDED` with a `provider_ref`.
3. A trip `START_FAILED` or a booking `CANCELLED/RELEASED` whose hold is `PENDING` or `SUCCEEDED` has a `DEPOSIT_RELEASE` row, and it ends `SUCCEEDED` or `CLOSED` (eventually, within the reconciler backoff).
4. No row with `confirm_requested_at` but no `provider_ref`.
5. In the stub: at most one PaymentIntent per trip; at most one PaymentIntent with funds held per trip; after the release settles, none holds funds.
6. No `confirm` executed after a `DEPOSIT_RELEASE` row was committed, except one already in flight at that commit (then the release cancels it).

## Approval and contract tests
Approval: ADR 0019/0020 and D-xx/P-x are recorded on PR #80 (unmerged); the two-step hold (Q-02) pending Afonso and Francisco; the `onTripEnded` extension for WW-118 pending Nuno. Contract tests: `prepareHold` twice → one row; `BUSY` while leased; `requestRelease` in every hold state (`PENDING`, `SUCCEEDED`, `FAILED`, `CLOSED`, absent) and twice; a stale `executeHold` (lease taken over) writes nothing; no `confirm` when a release row exists; `executeHold` against the stub for accepted / declined / timeout / reset / 500 / 409 / replay; reconciler on each row of the table above and at each crash point of plan §7. SLO7 gains one oracle: a cancel or a deactivation injected between "`create` sent" and "`create` answered" ends with no funds held and one release.
