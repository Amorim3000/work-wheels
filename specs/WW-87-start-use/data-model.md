> Status: **Draft / Pending independent approval.** Domain classes have no Spring or JPA. Instants are `timestamptz`; ranges are half-open `[)`. The migration is named by purpose, `trip_and_ledger`; its number is the first free one at rebase (XD-20). Order: WW-30 `booking`, then this one; WW-88, WW-29 and WW-31 add no migration.

# Data model — WW-87

Both tables: `organization_id uuid NOT NULL`, `ENABLE` + `FORCE ROW LEVEL SECURITY`, policy `<table>_tenant` identical to the existing tenant policies (`organization_id` match, bypass only with `app.cross_organization = 'on'`), a two-organization test (ADR 0016, XD-16). The booking table and its columns belong to WW-30 (`branch WW-30-booking, specs/WW-30-booking/data-model.md`); WW-30's `data-model.md` §2 is the only column list. This story **reads** `id`, `organization_id`, `department_id`, `subject`, `hub_id`, `vehicle_type`, `vehicle_id`, `start_at`, `end_at`, `no_show_deadline` (stored by WW-30 through `BookingDeadlines.noShowDeadline`; WW-87 never computes it), `status`, `client_request_id`, `request_fingerprint` and the XD-09 snapshot `deposit_cents`, `deposit_currency`, `min_battery_pct` if it exists; it **writes** `status` (`CONFIRMED → STARTED | RELEASED`, with `status_changed_at` set once), `vehicle_id` (only through `reassignBooking`) and the idempotency columns of `POST /trips` through WW-30's `CreateBooking`. There is no `cancelled_at` column.

## `trip` (owner: booking; WW-88 and WW-118 use the later columns)

| Column | Type | Notes |
|---|---|---|
| `id` | uuid PK | generated at Tx1; it is the id of the start attempt and, if it succeeds, of the trip. Used in every idempotency key. |
| `organization_id` | uuid | |
| `booking_id` | uuid FK booking | |
| `subject` | text | owner (OIDC `sub`) |
| `department_id` | uuid | copied from the booking at Tx1 (BR19; charges attributed to it, BR15) |
| `vehicle_id` | uuid | the vehicle of the attempt; `reassignBooking` updates it in the same transaction as `booking.vehicle_id` while `STARTING` |
| `vehicle_swapped` | boolean NOT NULL DEFAULT false | set when a safe equivalent vehicle is selected before the hold; exposed in `TripView`. Added by the additive V26 implementation migration so existing trips retain `false`. |
| `status` | text CHECK in (`STARTING`,`IN_PROGRESS`,`OVERDUE`,`COMPLETED`,`RECOVERED`,`START_FAILED`) | this story writes the first, second and last; WW-88/WW-118 the others |
| `start_requested_at` | timestamptz NOT NULL | when Tx1 committed; the deadline test of Tx2 uses it |
| `actual_start` | timestamptz null | set at activation |
| `planned_end` | timestamptz null | = booking `end_at` at activation |
| `actual_end`, `end_hub_id`, `full_hub_extension_at` | null | WW-88 (columns, FK and CHECKs created here: WW-88 adds no migration) |
| `start_hub_id` | uuid null | booking hub at activation |
| `failure_reason` | text null CHECK in (`PAYMENT_REFUSED`,`BOOKING_CANCELLED`,`BOOKING_RELEASED`,`ACCOUNT_DEACTIVATED`,`NO_VEHICLE`,`PAYMENT_UNRESOLVED`,`ACTIVE_TRIP_EXISTS`) | only with `START_FAILED` |
| `created_at`, `version` | | optimistic version |

Constraints and indexes
- `UNIQUE (booking_id) WHERE status <> 'START_FAILED'` — at most one live attempt or trip per booking; "one booking produces zero or one trip" (Spec §3.1).
- `UNIQUE (vehicle_id) WHERE status IN ('IN_PROGRESS', 'OVERDUE')` (`uq_trip_active_vehicle`) — DB safeguard for `(I-T2)`, preventing two active trips on the same vehicle.
- **No FKs from `trip` or `ledger_entry` to `organization` or `department`:** prevents implicit PostgreSQL `FOR KEY SHARE` locks on `organization`/`department` after `booking`/`vehicle` locks (deadlock freedom).
- `CHECK (status <> 'IN_PROGRESS' OR (actual_start IS NOT NULL AND planned_end IS NOT NULL AND start_hub_id IS NOT NULL))`.
- For WW-88: FK `(end_hub_id, organization_id) → hub (id, organization_id)`; `CHECK (status <> 'COMPLETED' OR (actual_end IS NOT NULL AND end_hub_id IS NOT NULL AND actual_end >= actual_start))`; `CHECK (full_hub_extension_at IS NULL OR status IN ('IN_PROGRESS','OVERDUE','COMPLETED','RECOVERED'))` (as requested in branch `WW-88-end-use`, `specs/WW-88-end-use/data-model.md`).
- `INDEX (status, planned_end) WHERE status IN ('IN_PROGRESS','OVERDUE')` for WW-118; `INDEX (subject, actual_start DESC)`; `INDEX (organization_id, actual_end) WHERE status='COMPLETED'` for the reporting read; `INDEX (booking_id)`.
- Implementation migration V25 adds the partial unique subject index that prevents two simultaneous `IN_PROGRESS`/`OVERDUE` trips for one employee; V26 adds `vehicle_swapped`. Both are additive to V24 and preserve existing rows. (Numbered V23 to V25 until 2026-12-18, when WW-29's `V23__booking_quota_by_end` reached `main` first.)
- **A product trip is a row with status in (`IN_PROGRESS`,`OVERDUE`,`COMPLETED`,`RECOVERED`).** `STARTING` and `START_FAILED` never appear in My trips, KPIs, `CompletedTripSource`, `hasActiveTrip` or `TripReads`. One predicate in one class (`TripReads`), covered by a contract test shared with WW-24 and WW-89.

Invariants (checked by tests, enforced where marked): (I-T1) `IN_PROGRESS` implies the booking `STARTED` and a ledger `DEPOSIT_HOLD` `SUCCEEDED` for the same trip id (transaction; verified by an after-run query in the integration tests; at the return, `Settlement.onTripEnded` finding nothing to release is an anomaly); (I-T2) a vehicle `IN_USE` has exactly one trip `IN_PROGRESS|OVERDUE`; (I-T3) no `STARTING` attempt older than the start grace (`start_requested_at` + a fixed length equal to the billing lease) once the no-show deadline has passed survives a job tick (it is released or activated).

## `ledger_entry` (owner: billing)

| Column | Type | Notes |
|---|---|---|
| `id` | uuid PK | |
| `organization_id`, `department_id` | uuid | BR15 attribution; no invoice; **no FK to `organization` or `department`** (prevents lock-order inversion) |
| `trip_id` | uuid NOT NULL | **no FK**: billing must not depend on booking's tables, and the ledger outlives a rolled-back attempt row. Integrity checked by an after-run query. |
| `kind` | text CHECK in (`DEPOSIT_HOLD`,`DEPOSIT_RELEASE`,`DEPOSIT_CAPTURE`,`OVERTIME`) | D-08. This story writes `DEPOSIT_HOLD` and `DEPOSIT_RELEASE`; WW-88/WW-118 use the others. |
| `idempotency_key` | text NOT NULL UNIQUE | `trip:{tripId}:{kind}` (D-08; ≤ 255 chars) |
| `amount_cents` | bigint NOT NULL CHECK (> 0) | frozen at insertion |
| `currency` | char(3) NOT NULL | `EUR` |
| `payment_method_ref` | text NOT NULL | the Stripe PaymentMethod id configured for the deposit; frozen. Never a card number. |
| `status` | text CHECK in (`PENDING`,`SUCCEEDED`,`FAILED`,`CLOSED`) | proposed set, see below |
| `provider_ref` | text null | Stripe PaymentIntent id; null until `create` answered |
| `provider_status` | text null | last PaymentIntent status seen (diagnostic) |
| `confirm_requested_at` | timestamptz null | set **before** `confirm` is sent |
| `lease_owner` | uuid null | random token set together with `lease_until`; every `executeHold` write is `… AND lease_owner = :me AND lease_until > now()` |
| `lease_until` | timestamptz null | single-flight guard |
| `attempts` | int, `last_error` text (redacted), `next_attempt_at` timestamptz | backoff for the reconciler |
| `created_at`, `settled_at` | timestamptz | |

Constraints and indexes
- `UNIQUE (trip_id, kind)` — **exactly one operation per trip and kind** in the database (SLO7 oracle, D-08).
- `CHECK (status <> 'SUCCEEDED' OR provider_ref IS NOT NULL)` — a settled success always names its PaymentIntent (every kind uses a PaymentIntent: a release or capture targets the hold's intent, so its row stores the same `provider_ref`).
- `CHECK (confirm_requested_at IS NULL OR provider_ref IS NOT NULL)` — the funds-can-be-held invariant.
- `INDEX (next_attempt_at) WHERE status = 'PENDING'` for the reconciler; `INDEX (trip_id)`.
- `CHECK ((lease_owner IS NULL) = (lease_until IS NULL))`.
- Append-only protection for settled rows (status terminal): an `UPDATE` trigger refusing changes to a row in a terminal status except `last_error`/`provider_status` is recommended (planned).

### Status set and transitions (proposed; no source defines the set, Q-02)

```mermaid
stateDiagram-v2
    direction LR
    [*] --> PENDING: intent recorded before any Stripe call
    PENDING --> SUCCEEDED: hold: PaymentIntent requires_capture; release: canceled
    PENDING --> FAILED: definitive refusal (declined, action required, invalid)
    PENDING --> CLOSED: nothing was or will be held (release found no provider_ref and the hold is older than 24 h; or the cancel found the intent already canceled)
    SUCCEEDED --> [*]
    FAILED --> [*]
    CLOSED --> [*]
```

Settlement is independent per row ("the ledger has independent settlement status", Spec §3.3.2): a hold stays `SUCCEEDED` after it is voided; the void is its own `DEPOSIT_RELEASE` row. "Is a deposit currently held for trip T" = hold `SUCCEEDED` and no `DEPOSIT_RELEASE` or `DEPOSIT_CAPTURE` in `SUCCEEDED|CLOSED`.

Transition table for `DEPOSIT_HOLD`

| From | Event | To | Side effect |
|---|---|---|---|
| (none) | Tx1 | PENDING | lease set |
| PENDING | `create` answered with id | PENDING | `provider_ref` stored |
| PENDING | before `confirm` | PENDING | `confirm_requested_at` stored |
| PENDING | PaymentIntent `requires_capture` | SUCCEEDED | lease cleared, `settled_at` |
| PENDING | declined / `requires_payment_method` with a payment error / `requires_action` | FAILED | attempt `START_FAILED` |
| PENDING | booking ended (a `DEPOSIT_RELEASE PENDING` row now exists) | unchanged by booking and by `requestRelease`; the reconciler settles it by the table in the billing contract: no ref and older than 24 h → `CLOSED`; no ref younger → replay `create`, store the ref, cancel; with ref → retrieve, settle, cancel | reconciler |
| PENDING | unresolved for more than 24 h after the last replayable call | the `DEPOSIT_RELEASE PENDING` row is inserted first (BR14), then the same release path | |

`requestRelease` never writes to the hold row; there is no "PENDING without `provider_ref` → `CLOSED`" shortcut outside the reconciler's age rule.

## Per-organization parameters used
`UseRulesApi.rulesFor(organizationId)`: `minBatteryPercent`, `noShow`, `depositAmountCents`, `depositCurrency` (deposit is a constant `RuleDefaults` today, not editable). Booking snapshot (XD-09, pending PO) takes precedence when it exists. Telemetry limit: `FreshnessPolicy` (default 50 s, technical, not per organization).

## Not stored here
Card data, secret keys, Stripe response bodies (only the diagnostic status and a redacted error code).
