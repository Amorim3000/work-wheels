> Status: Draft for review, not approved. Prepared 2026-12-07.

# Data model: WW-23 (proposed, pending review)

Migration: **next free Flyway version at merge time (V9 is taken by PR #84)**; must run after WW-105's hub migration if `hub.rule_capacity` is added there (RQ-11).

## `use_rules` (new, organization module)

| Column | Type | Rule |
| --- | --- | --- |
| `organization_id` | uuid PK, FK `organization(id)` | one row per CLIENT organization |
| `max_duration_minutes` | integer NOT NULL | default 120 (BR3); limits RQ-01 |
| `min_battery_percent` | integer NOT NULL | default 20 (BR4); limits RQ-02 |
| `turnaround_minutes` | integer NOT NULL | default 10 (BR22); limits RQ-03 |
| `no_show_minutes` | integer NOT NULL | default 15 (BR21); limits RQ-04 |
| `deposit_amount_cents` | integer NOT NULL | default 1000 (BR12); RQ-05 |
| `deposit_currency` | char(3) NOT NULL | 'EUR' |
| `version` | bigint NOT NULL | +1 on each change; optimistic check |
| `updated_at` | timestamptz NOT NULL | |
| `updated_by` | varchar(64) | OIDC subject of the client manager |

- Only physical sanity CHECKs (`> 0`, percent `BETWEEN 0 AND 100`) are proposed now; product limits are added once RQ-01..RQ-05 are decided.
- Backfill: one row with defaults for every existing `organization.kind = 'CLIENT'`. `Organizations.createClient` inserts one for new organizations. The operator organization gets none (it does not book) — confirm with WW-30.
- RLS: `ENABLE`, `FORCE`, policy as `vehicle_tenant` in V7.

## `department.quota` (new column on WW-22's table)

| Column | Type | Rule |
| --- | --- | --- |
| `quota` | integer, nullability per RQ-07 | `CHECK (quota >= 0)`; upper bound (≤ allocated vehicles, BR2) is checked by the service because it depends on another table |

- This is the row WW-30 locks (ADR 0003).
- RLS on `department`: WW-22 decision (RQ-15).

## `department_vehicle_type` (new)

| Column | Type | Rule |
| --- | --- | --- |
| `department_id` | uuid FK `department(id)` ON DELETE CASCADE | |
| `organization_id` | uuid NOT NULL FK `organization(id)` | for RLS; must equal the department's organization |
| `vehicle_type` | varchar(32) NOT NULL | `CHECK (vehicle_type IN ('ELECTRIC_BIKE','CARGO_BIKE'))`, parity-tested against `VehicleType` (RQ-13) |
| PK | (`department_id`, `vehicle_type`) | |

- Meaning of a row (allowed or forbidden) and of no rows: RQ-08.
- RLS as above.

## `hub.rule_capacity` (column on WW-105's table, if RQ-11 option a)

| Column | Type | Rule |
| --- | --- | --- |
| `rule_capacity` | integer NULL | `CHECK (rule_capacity >= 0)`; `≤ physical_capacity` enforced by the service under WW-105's lock; NULL meaning per RQ-11 |

## Relationships

```text
organization 1 ── 1 use_rules
organization 1 ── * department ── quota (lockable row)
department   1 ── * department_vehicle_type
organization 1 ── * hub (WW-105) ── rule_capacity
organization 0..1 ── * vehicle (allocation, fleet)  → allocated count (RQ-14)
```

## State and validation summary

| Change | Valid when | Otherwise |
| --- | --- | --- |
| Quota | lower bound (RQ-07) ≤ q ≤ allocated vehicles | 422 `QUOTA_ABOVE_ALLOCATION` / `VALIDATION_FAILED`; unchanged |
| Rules | each value within its limits (RQ-01..05), `version` current | 422 per field / 409; unchanged |
| Eligibility | every type known | 422; unchanged |
| Rule capacity | ≤ physical; RQ-06 case; BR23 blocking passes | 422; unchanged. BR23 warning → saved + warning |
