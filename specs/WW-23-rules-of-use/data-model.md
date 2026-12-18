> Status: Draft — review consolidated 2026-12-07; not approved. Pending: see [spec.md](spec.md) status line.

# Data model: WW-23 (Engineering recommendation unless labelled)

Migrations (numbers fixed 2026-12-12, see [foundation.md](foundation.md)): `V13__department_quota.sql` (quota column and backfill) and `V14__rules_of_use.sql` (`use_rules`, restrictions, `UNIQUE (id, organization_id)` on `department`). Originally: next free Flyway number at rebase time (XD-20); runs after WW-105's hub migration. It does **not** touch the `hub` table: `hub.rule_capacity` is added by WW-105's migration and WW-23 only writes it (Developer contract with WW-105, coordinator resolution 2026-12-07).

## `use_rules` (new, organization module)

| Column | Type | Rule |
| --- | --- | --- |
| `organization_id` | uuid PK, FK `organization(id)` | one row per CLIENT organization |
| `max_duration_minutes` | integer NOT NULL | default 120 (BR3); `CHECK (> 0)`; product limits RQ-01 |
| `min_battery_percent` | integer NOT NULL | default 20 (BR4); `CHECK (BETWEEN 0 AND 100)`; product limits RQ-02 |
| `turnaround_minutes` | integer NOT NULL | default 10 (BR22); `CHECK (>= 0)`; product limits RQ-03 |
| `no_show_minutes` | integer NOT NULL | default 15 (BR21); `CHECK (> 0)`; product limits RQ-04 |
| `version` | bigint NOT NULL | +1 on each change; optimistic check |
| `updated_at` | timestamptz NOT NULL | |
| `updated_by` | varchar(64) | OIDC subject of the client manager |

- Only technical-domain CHECKs now; product limits are added once RQ-01..RQ-04 are decided (Pending PO approval).
- The deposit (€10) and the other Organisation-scope values are not columns: they come from `RuleDefaults` (not editable in this story; Reviewer decision, listed for PO confirmation (WW-153), RQ-05/RQ-09). A later story that makes one editable adds its column.
- Backfill: one row with defaults for every existing `organization.kind = 'CLIENT'`. `Organizations.createClient` inserts one for new organizations. The operator organization gets none (it does not book).
- RLS: `ENABLE`, `FORCE`, policy as `vehicle_tenant` in V7 (XD-16).

## `department.quota` (new column on the `department` table)

| Column | Type | Rule |
| --- | --- | --- |
| `quota` | integer NOT NULL | configured quota; `CHECK (quota >= 0)`; the upper bound (≤ F at the moment of change, BR2) is checked by the service because F lives in fleet |

- Effective quota = min(`quota`, F), computed on read, never stored (Reviewer decision, XD-07).
- Initial value: F at department creation (Reviewer decision, XD-07). A new organization's General department therefore starts at 0 (consequence Pending PO approval, XD-07; see spec FR-003).
- Backfill of existing rows: F of the department's organization at migration time (Engineering recommendation, XD-07), e.g. `UPDATE department d SET quota = (SELECT count(*) FROM vehicle v WHERE v.organization_id = d.organization_id)`, counting every allocated vehicle whatever its state (XD-02). The backfill MUST first run `SET LOCAL app.cross_organization = 'on'`: V7 forces RLS on the table owner and Flyway runs as owner, so without it `count(*) FROM vehicle` is 0 and every quota is backfilled as 0. `FlywayUpgradeIT` asserts that backfilled quotas equal F (non-zero with seeded vehicles).
- This is the row WW-30 locks (ADR 0003). RLS on `department`: WW-22 (XD-16).

## `department_vehicle_type_restriction` (new; deny-list)

| Column | Type | Rule |
| --- | --- | --- |
| `department_id` | uuid NOT NULL | |
| `organization_id` | uuid NOT NULL | for RLS; equal to the department's organization, enforced by the composite FK below |
| FK | (`department_id`, `organization_id`) → `department(id, organization_id)` ON DELETE CASCADE | needs a `UNIQUE (id, organization_id)` on `department`; a row can never point at another organization's department |
| `vehicle_type` | varchar(32) NOT NULL | a value of the fleet's `VehicleType` catalogue, read through the `organization.api.VehicleTypeCatalogue` port and validated by the service (no CHECK list, so a new type needs no migration) |
| PK | (`department_id`, `vehicle_type`) | |

- A row means "this department may not use this type". No rows = every catalogue type allowed. All types restricted = none allowed (Reviewer decision, listed for PO confirmation (WW-153); Pending PO approval because it changes Jira AC3 (removal of the Q10 reference), RQ-08).
- RLS as above.

## `hub.rule_capacity` (column added by WW-105's migration, written by WW-23; XD-03)

| Column | Type | Rule |
| --- | --- | --- |
| `rule_capacity` | integer NULL | defined by WW-105: `CHECK (rule_capacity >= 0 AND rule_capacity <= physical_capacity)`; NULL = effective capacity is physical; ≤ physical (`RULE_ABOVE_PHYSICAL`), ≥ occupancy and BR23 enforced by WW-105's `HubCapacity.changeRuleCapacity(hubId, newRuleCapacityOrNull)` under organization → hub locks |

- Developer contract with WW-105 (coordinator resolution 2026-12-07): WW-105's migration adds the column; WW-23 writes it only through `changeRuleCapacity`, which writes the value itself. WW-105 refuses lowering physical below an explicit rule capacity (XD-03).

## Relationships

```text
organization 1 ── 0..1 use_rules           (one per CLIENT organization)
organization 1 ── * department ── quota     (lockable row)
department   1 ── * department_vehicle_type_restriction
organization 1 ── * hub (WW-105) ── rule_capacity
organization 1 ── * vehicle (allocation, fleet)  → F through WW-105's count port (XD-02)
```

## State and validation summary (codes per XD-14)

| Change | Valid when | Otherwise |
| --- | --- | --- |
| Quota | whole number, 0 ≤ q ≤ F at the moment of change | 422 `VALIDATION_FAILED` (negative / not a number); 409 `QUOTA_ABOVE_ALLOCATION`; unchanged |
| Rules | each value in its technical domain (product limits after RQ-01..04); `version` current | 422 `VALIDATION_FAILED` per field; 409 `USE_RULES_VERSION_CONFLICT`; unchanged |
| Restrictions | every type in the catalogue | 422 `VALIDATION_FAILED`; unchanged |
| Rule capacity | ≥ 0; ≤ physical; ≥ occupancy; BR23 blocking passes | 422 `VALIDATION_FAILED`; 409 `RULE_CAPACITY_ABOVE_PHYSICAL` / `HUB_CAPACITY_BELOW_OCCUPANCY` / `HUB_CAPACITY_BELOW_FLEET`; unchanged. BR23 margin → saved + `HUB_MARGIN_LOW` warning |
