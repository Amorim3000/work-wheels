> Status: Draft / Pending independent approval; approver: none. Not written or approved by Afonso Amorim.

# WW-30 — Data model

Owner: the `booking` module (domain classes have no Spring or JPA). Everything here is **designed, not implemented**. Labels: **[OFF]** official (Product Specification, accepted ADR), **[REC]** recorded PO decision (PR #80, unmerged), **[XD]** proposal of PR #102, **[PROP]** proposed in this story. "C" is the composed reference tree (merge of `origin/WW-33-relocate-vehicles` a797945 and `origin/WW-24-department-usage` 00954d9); paths below are under `app/backend/src/main/java/pt/ua/workwheels/`.

## 1. Entities

| Entity | What it is | Notes |
|---|---|---|
| `Booking` (aggregate root) | The accepted plan of one use: who, which hub and type, which vehicle, which interval, which department. | Booking is not Trip (ADR 0016: `/bookings` is the plan, `/trips` is the actual use). A booking never holds money and never moves a vehicle. |
| `BookingInterval` (value) | `[start, end)` plus `blockedUntil = end + turnaround` and `quotaEnd`. | Half-open. Pure Java, framework-free. |
| `BookingDeadlines` | One pure function, `noShowDeadline(start, end, noShow)`. | Owned here; WW-31 and WW-87 call it. |
| `BookingStatus` (value) | `CONFIRMED`, `STARTED`, `CANCELLED`, `RELEASED`. | Names are **[PROP]**: the official Figure 3.4 was not readable as text when this was written (RQ-22). |
| `AcceptedConditions` (value) | The values frozen at acceptance (§4). | The group marked XD-09 is pending PO. |
| `VehicleSelector`, `QuotaPolicy`, `RefusalClassifier`, `BookingRequestPolicy` | Pure domain functions: BR20 ranking, BR2 peak, the single refusal choice for create, change and immediate use (rest-bookings.md), BR3/BR26 validation. | These are the targets of PIT and jqwik (test-strategy.md). |

No `Trip`, `LedgerEntry` or deposit data lives here (WW-87, WW-88, billing).

## 2. Table `booking` (one migration, named `booking`; number taken at rebase)

This is the **only** definition of the `booking` table. WW-29, WW-31, WW-87 and WW-88 cite it (branches `WW-29-availability-search`, `WW-31-modify-cancel`, `WW-87-start-use`, `WW-88-end-use`, under `specs/`) and never restate the columns.

The first free Flyway number in C is V22 and no remote branch uses V22 or higher at the time of writing. Do not reserve it: re-check at rebase (XD-20). Migration order by purpose: WW-30 `booking`, then WW-87 `trip_and_ledger`; WW-85's own migration (organization e-mail domains and invitation source) is independent; WW-29, WW-31 and WW-88 add none. The Jira text "after V8" is stale.

| Column | Type | Null | Meaning and source |
|---|---|---|---|
| `id` | uuid PK | no | |
| `organization_id` | uuid FK organization | no | RLS key (ADR 0016, XD-16). |
| `department_id` | uuid FK department | no | `MembershipService.bookingDepartmentOf(subject)` read inside the booking transaction, **never updated** [OFF BR19; XD-08 wording pending PO]. |
| `subject` | text | no | Owner, the OIDC `sub`. |
| `hub_id` | uuid FK hub | no | Hub requested (pick-up hub) [OFF UC2]. |
| `destination_hub_id` | uuid FK hub | yes | Optional destination [OFF UC2]. **Stored only**: no rule uses it in I4 (RQ-25). |
| `vehicle_type` | text | no | Requested type, a name of the fleet catalogue (`ELECTRIC_BIKE`, `CARGO_BIKE`). Needed to reassign (D-17) and to keep type eligibility. |
| `vehicle_id` | uuid FK vehicle | no | Assigned by the system [OFF BR20]. Changes only by swap (`BookingReassignment.reassignBooking`). |
| `start_at` | timestamptz | no | Start instant. For "now", the request instant, truncated to microseconds. |
| `end_at` | timestamptz | no | `start_at + durationMinutes` as an **instant** addition [OFF BR3]. |
| `blocked_until` | timestamptz | no | `end_at + turnaround` read at acceptance (or at a WW-31 change) [OFF BR1, BR22]. The vehicle is blocked for `[start_at, blocked_until)`. **Never shrinks.** |
| `quota_end` | timestamptz | no | `end_at` at creation. Counts for quota over `[start_at, quota_end)`; the buffer is excluded [OFF BR2]. The only later write is the XD-22 shrink at return (§6). |
| `no_show_deadline` | timestamptz | no | **Stored by WW-30.** Computed by the pure function `booking.domain.BookingDeadlines.noShowDeadline(start, end, noShow)`. Today: BR21 literal, `start + noShow` [OFF]. Option B, `min(start + noShow, end)` (XD-09, PO-pending), would be a one-line change in that function (WW-87 Q-01 recommends B; this spec recommends no formula change until the PO answers). WW-31 recomputes the column with the same function and the current rule on every change; WW-87 only reads it. It does not depend on the `no_show_min` snapshot, so dropping the XD-09 columns breaks nothing. |
| `status` | text | no | CHECK in (`CONFIRMED`,`STARTED`,`CANCELLED`,`RELEASED`). |
| `status_changed_at` | timestamptz | yes | Set once, when the status leaves `CONFIRMED`; never changed afterwards. There is **no `cancelled_at` column**: WW-31's API field `cancelledAt` is the `status_changed_at` of a `CANCELLED` row. |
| `cancel_reason` | text | yes | CHECK in (`USER`,`PERSON_UNAVAILABLE`): `USER` by the owner (WW-31), `PERSON_UNAVAILABLE` by the port (contracts/booking-ports.md). Splitting the second into `ACCOUNT_DEACTIVATED` and `ROLE_REMOVED` needs a cause parameter on Francisco's port (RQ-10); if he agrees, the CHECK is edited before the first release. |
| `rules_version` | bigint | no | `UseRules.version` read at acceptance. Information only (`UseRules.java:9-10` in C). |
| `max_duration_min`, `min_battery_pct`, `no_show_min` | int | no | **XD-09-dependent** snapshot (§4). |
| `deposit_cents` (bigint), `deposit_currency` (text) | | no | **XD-09-dependent** snapshot, consumed by WW-87. |
| `client_request_id` | text | yes | Optional `Idempotency-Key` [PROP, RQ-08]. One namespace per `(organization_id, subject)`. |
| `request_fingerprint` | text | yes | SHA-256 of route + canonical request body; set with `client_request_id`. |
| `created_at` | timestamptz | no | |
| `version` | bigint | no | Optimistic version; WW-31 bumps it on change and cancel, a replay does not. |

Deliberately **not** stored:
- `turnaround_min`: it is `blocked_until - end_at`.
- `needs_reassignment_since`: the warning is derived when the booking is read (XD-11), so nothing stored can go stale.
- Generated range columns. The exclusion constraint and the GiST indexes use the range **expressions** `tstzrange(start_at, blocked_until, '[)')` and `tstzrange(start_at, quota_end, '[)')`. Every query that must use an index repeats the exact expression.

## 3. Constraints and indexes

```sql
CREATE EXTENSION IF NOT EXISTS btree_gist;   -- trusted since PostgreSQL 13; verify the migration role (RQ-19)

ALTER TABLE booking ADD CONSTRAINT booking_no_overlap
  EXCLUDE USING gist (vehicle_id WITH =,
                      tstzrange(start_at, blocked_until, '[)') WITH &&)
  WHERE (status IN ('CONFIRMED','STARTED'));        -- final safeguard of BR1 (ADR 0003); tenant-independent on purpose

ALTER TABLE booking ADD CONSTRAINT booking_interval_ok
  CHECK (end_at > start_at AND blocked_until >= end_at
         AND quota_end >= start_at AND quota_end <= end_at);
ALTER TABLE booking ADD CONSTRAINT booking_cancel_reason_ok
  CHECK ((status = 'CANCELLED') = (cancel_reason IS NOT NULL));
ALTER TABLE booking ADD CONSTRAINT booking_status_changed_ok
  CHECK ((status = 'CONFIRMED') = (status_changed_at IS NULL));

CREATE INDEX booking_quota ON booking USING gist (department_id, tstzrange(start_at, quota_end, '[)'))
  WHERE status IN ('CONFIRMED','STARTED');                         -- BR2 read
CREATE INDEX booking_vehicle_previous ON booking (vehicle_id, blocked_until DESC)
  WHERE status IN ('CONFIRMED','STARTED');                         -- BR20 slack, VehicleBookingsQuery
CREATE INDEX booking_mine ON booking (organization_id, subject, start_at DESC);
CREATE UNIQUE INDEX booking_idempotency ON booking (organization_id, subject, client_request_id)
  WHERE client_request_id IS NOT NULL;
CREATE INDEX booking_clock ON booking (start_at) WHERE status = 'CONFIRMED';  -- WW-87 clock: window opening, no-show release
```

`quota_end >= start_at` (not `>`) because a zero-length trip gives an empty range, which counts nothing.

Row-level security: `ENABLE` and `FORCE ROW LEVEL SECURITY` and a policy `booking_tenant` identical in shape to `vehicle_tenant` (`app.cross_organization = 'on'` or `organization_id = app.organization_id`), as in V7, V12, V14 and V19 (XD-16, ADR 0016 addendum). Exclusion, unique and foreign-key checks are **not** filtered by RLS. That is why `booking_no_overlap` has **no** `organization_id` column (Proposed; Codex review finding, research.md R18): BR1 is a physical invariant of the vehicle, not of a tenant. If a vehicle is re-allocated to another organization while it still has a `CONFIRMED` booking of the old one (RLS hides that row; the reassignment sweep has not run yet), the new organization must not be able to insert an overlapping booking. The accepted cost: a leftover row of another organization can make an insert fail with 23P01. The vehicle IS blocked for that interval, so the failure is classified exactly like any time-blocked vehicle (the candidate loop moves on; `OVERLAP` when no candidate is left), and the response and the log disclose nothing about the other organization's row (no id, organization, interval or count). The availability search (WW-29) is an RLS-bound read and may still list such a vehicle; booking then refuses it. Search stays advisory. Reads that must stay tenant-scoped keep an explicit `organization_id = :org` predicate; the `vehicle_id`/range GiST of the constraint may serve them, with the organization as a filter. Booking handles the leftover itself: the reassignment sweep treats "vehicle no longer allocated to the booking's organization" as unusable, so the booking is moved or kept with the derived warning, and a start on it is refused (contracts/booking-reassignment.md). A migration that backfills from a forced-RLS table must `SET LOCAL app.cross_organization = 'on'` (XD-20); this one has no backfill.

**Open (NEEDS-DEVELOPER-AGREEMENT, RQ-30).** Nothing in the database ties `hub_id`, `destination_hub_id`, `vehicle_id` and `department_id` to the booking's organization (foreign keys ignore RLS). Note: `hub` (`V12` `uq_hub_id_organization`) and `department` (`V14` `uq_department_id_organization`) **already have** `UNIQUE (id, organization_id)` in the existing schema — only `vehicle` lacks it. Add composite FKs `(hub_id, organization_id)`, `(destination_hub_id, organization_id)`, and `(department_id, organization_id)` immediately; **explicitly exclude `(vehicle_id, organization_id)`** from composite FKs on `booking`, because `VehicleService.confirmRemoval` sets `vehicle.organization_id = NULL` and a composite FK would fail removal with `23503` whenever any historical booking references that vehicle. Note on `btree_gist`: the PostgreSQL 18 spike confirmed `CREATE EXTENSION btree_gist` succeeds under the Flyway superuser role (`workwheels`) and fails under a `NOSUPERUSER` role without `CREATE` privilege.

## 4. Snapshot of the acceptance conditions

| Field | Why it is stored | Status |
|---|---|---|
| `department_id` | BR19: later transfers change nothing. | **Official** |
| `start_at`, `end_at`, `blocked_until`, `quota_end`, `no_show_deadline`, `vehicle_type`, `hub_id` | The rule needs them: BR1 and BR22 fix the blocked range, BR2 counts `quota_end`, BR21 fixes the release moment. A later rule change cannot move a stored range. | **Official or derived**; the **no-show formula** is PO-pending (XD-09, BR21) and lives in one function |
| `rules_version` | Audit; says which rules were read. | Engineering, information only |
| `max_duration_min`, `min_battery_pct`, `no_show_min`, `deposit_cents`, `deposit_currency` | WW-87 start and WW-31 modify read the conditions the booking was accepted with. | **Pending PO: XD-09** (which values are frozen) |
| Type eligibility "kept for this booking after the department's restriction changes or the employee moves" | Expressed by the fact that `vehicle_type` was eligible at acceptance and is never re-checked by the booking itself; reassignment uses it (rule 3 of contracts/booking-reassignment.md). | **Pending PO** (BR4 clarification, XD-09) |

If the PO rejects XD-09, the five XD-09-dependent columns are dropped **before** the first release by editing the migration; no enforcement in this story reads them (`no_show_deadline` does not use `no_show_min`). The enforcement of BR1, BR2, BR3, BR19, BR22 and BR26 never depends on XD-09.

Live checks that are **not** frozen (re-read each time): vehicle state, active flag, allocation, current hub, relocation marker, blocking faults, telemetry, account status, current rules (for WW-31 changes).

## 5. Which buffer governs a gap between two bookings

Each row carries its own `blocked_until`, so the **earlier** booking's buffer decides the gap. Example: A ends 10:00 and was accepted with a 10-minute buffer (blocked until 10:10). The organization later changes the buffer to 20. A booking B accepted afterwards may start at 10:10 (A's buffer governs) and keeps blocking its vehicle until its own end plus 20. Derived from the stored range, so it needs no extra rule, but it **freezes the buffer at acceptance**, which is the open decision XD-09 (not an official statement of BR22). Tag: **[XD-09]**; AC4.3 stays designed with a pending-PO flag (RQ-03).

## 6. States and transitions

```mermaid
stateDiagram-v2
    [*] --> CONFIRMED: create (WW-30)
    CONFIRMED --> CONFIRMED: swap vehicle (reassignment WW-30; start swap WW-87)
    CONFIRMED --> CONFIRMED: modify (WW-31, atomic, D-09)
    CONFIRMED --> CANCELLED: user cancels before start (WW-31, BR9)
    CONFIRMED --> CANCELLED: person unavailable (port, WW-30 core)
    CONFIRMED --> RELEASED: no start by the no-show deadline (WW-87, BR21)
    CONFIRMED --> STARTED: trip reaches IN_PROGRESS (WW-87)
    CANCELLED --> [*]
    RELEASED --> [*]
    STARTED --> [*]
```

| Transition | Who may call | Locks and effects |
|---|---|---|
| create → `CONFIRMED` | WW-30 | §3 of plan.md. Quota and vehicle are consumed by the row itself: the status is the reservation. |
| `CONFIRMED` → `CANCELLED` (`USER`) | WW-31 (`BookingCancellation.cancelOne`) | booking row, then vehicle (lock-only read of the booking first; write after). Quota and vehicle are released by the status change alone. |
| `CONFIRMED` → `CANCELLED` (`PERSON_UNAVAILABLE`) | `PersonBookingsPort` (`BookingCancellation.cancelAllOf`) | same, batched (I2); built on `Booking.cancel(now, reason)`. |
| `CONFIRMED` → `RELEASED` | WW-87 clock job | no fee. |
| `CONFIRMED` → `STARTED` | WW-87 | same transaction as the trip's activation. |
| `STARTED`: `quota_end := least(quota_end, actual_end)` | WW-88 | only if the PO accepts XD-22. `blocked_until` is not touched, so `blocked_until >= end_at` holds and an early return cannot fail the CHECK. Freeing the *vehicle* early is not part of XD-22 or any official text: not in I4; if the PO wants it, the change is "relax the CHECK to `blocked_until >= quota_end`" and a new PO question. |

Invariants (each one is a planned test, test-strategy.md §3):
1. At most one row with status `CONFIRMED` or `STARTED` per vehicle covers any instant, buffer included (BR1).
2. For every department and every instant, the number of `CONFIRMED` or `STARTED` rows with `start_at <= t < quota_end` is at most the effective quota **at the time each row was accepted** (BR2). A lowered quota can leave the current count above the new quota; existing rows stay.
3. `department_id`, `organization_id`, `subject`, `start_at`, `end_at`, `vehicle_type` and `hub_id` never change after insert (modify, WW-31, is the only exception for the interval and is its own transaction).
4. A row of organization O references only a vehicle, hub and department of O. **Enforced by the application and a planned test, not by the database** (RQ-30).
5. Every `blocked_until >= end_at` and `end_at = start_at + whole minutes`; `blocked_until` never decreases.
