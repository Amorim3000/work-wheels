> Status: Draft / Pending independent approval. Approver: none.

# Data model: WW-29

WW-29 **adds no table, column, index or migration.** It reads existing tables through module APIs and one adapter that reads the `booking` table created by WW-30 (the adapter ships in WW-30's first pull request together with the `Availability` service; see [plan.md](plan.md)). Instants are `timestamptz`; ranges are half-open `[)`. The domain model has no Spring or JPA.

## Read model (not stored)

| Object | Fields | Source |
|---|---|---|
| `AvailabilityRequest` | organization, department, hub, type, start, duration, startsNow, now, excludeBookingId, eligibility mode | caller and parameters |
| `VehicleFacts` | id, identifier, type, state, active, organizationId, currentHubId, relocating | fleet candidate read (proposed) |
| `BlockedInterval` | vehicleId, start_at, blocked_until | `booking` rows `CONFIRMED`/`STARTED` |
| `AssignResult` | ranked vehicles, excluded vehicle id to first failing reason | see the query contract |
| `BatteryView` | percent or null, unknown, observedAt | latest telemetry + freshness policy |
| `AvailabilityResult` | see [contracts/availability-query.md](contracts/availability-query.md) | computed |

## Tables read

| Table | Owner | Columns used | Notes |
|---|---|---|---|
| `vehicle` | fleet (V1, V5, V12) | id, identifier, type, state, active, organization_id, current_hub_id, relocating_to_hub_id | through the fleet read; RLS forced since V7 |
| `hub` | organization (V12) | id, organization_id, name, latitude, longitude | through `Hubs`; RLS |
| `department`, `use_rules` | organization (V13, V14) | quota and rules | through `DepartmentQuotaQuery`, `UseRulesApi` |
| `telemetry_state` | telemetry (V2) | battery_percent, observed_at, received_at | through `LatestTelemetryQuery` |
| `booking` | **WW-30** (column list in branch `WW-30-booking`, `specs/WW-30-booking/data-model.md`) | `id`, `organization_id`, `vehicle_id`, `department_id`, `status`, `start_at`, `blocked_until`, `quota_end` | read by the adapter; must have RLS enabled and forced with a tenant policy |

## What the design relies on from the `booking` table (list owned by WW-30; not restated here)

- Columns `start_at`, `blocked_until` (end plus the turnaround read at acceptance; never shrinks), `quota_end` (= `end_at`; shrinks only by the XD-22 early-return rule, if accepted), `status` in (`CONFIRMED`, `STARTED`, `CANCELLED`, `RELEASED`).
- **No generated range columns.** The constraint `booking_no_overlap` uses `tstzrange(start_at, blocked_until, '[)')`. The search reads compare the two ends instead: under row-level security PostgreSQL cannot use a range `&&` in an index condition (the operator is not leakproof), so the reads went through the whole history (measured 2026-12-16, [performance evidence](test-design/performance/README.md)).
- `booking_no_overlap`: `EXCLUDE USING gist (vehicle_id WITH =, tstzrange(start_at, blocked_until, '[)') WITH &&) WHERE (status IN ('CONFIRMED','STARTED'))`. Guarantees BR1 (the index is tenant-independent, WW-30 R18); the overlap read keeps its explicit organization predicate and uses `booking_vehicle_previous`. The search may list a vehicle blocked by another organization's leftover booking; booking refuses it, search stays advisory.
- `booking_quota`: GiST `(department_id, tstzrange(start_at, quota_end, '[)'))` partial on the same statuses. Not used by the quota read, see above; WW-29 adds `booking_department_quota_end (department_id, quota_end)` in V23 ([AD-29-05](autonomous-decisions.md)).
- `booking_vehicle_previous`: btree `(vehicle_id, blocked_until DESC)` partial on the same statuses. Serves the overlap read and the previous-booking read.
- Existing indexes used on the other side: `ix_vehicle_current_hub (current_hub_id)`, `ix_vehicle_organization (organization_id)`, `uq_hub_name_ci`.

## The three reads (shape, not final SQL)

```sql
-- overlap: bookings that block the candidates in the requested blocked interval
SELECT vehicle_id FROM booking
 WHERE organization_id = :org AND vehicle_id = ANY(:candidateIds) AND status IN ('CONFIRMED','STARTED')
   AND blocked_until > :start AND start_at < :end + :turnaround
   AND id IS DISTINCT FROM :excludeBookingId;

-- previous booking per candidate (gap for the ranking), one index lookup each
SELECT b.* FROM unnest(:candidateIds) v(id) CROSS JOIN LATERAL (
  SELECT vehicle_id, end_at, blocked_until FROM booking
   WHERE vehicle_id = v.id AND status IN ('CONFIRMED','STARTED') AND blocked_until <= :start
   ORDER BY blocked_until DESC, end_at DESC, id DESC LIMIT 1) b;

-- quota maximum simultaneity (the BR2 predicate shared with WW-30 and WW-24)
WITH o AS (SELECT start_at, quota_end FROM booking
            WHERE department_id = :d AND status IN ('CONFIRMED','STARTED')
              AND quota_end > :start AND start_at < :end AND quota_end > start_at AND id IS DISTINCT FROM :excludeBookingId)
SELECT coalesce(max((SELECT count(*) FROM o WHERE o.start_at <= p AND p < o.quota_end)), 0)
FROM (SELECT :start AS p UNION SELECT start_at FROM o WHERE start_at > :start) pts;
```

The effective quota is `min(configured quota, allocated vehicles F)` from `DepartmentQuotaQuery.quotaOf`. The maximum-simultaneity fragment must exist once and be reused by WW-30 enforcement and the WW-24 usage read (contract with those stories).

## Invariants the search must preserve

1. A listed vehicle belongs to the caller's organization and sits at the requested hub (the hub-organization link is enforced by the vehicle foreign key `(current_hub_id, organization_id)` of WW-105).
2. No listed vehicle has a `CONFIRMED` or `STARTED` booking whose blocked range overlaps the request's blocked range.
3. Nothing is written, locked or counted by a search.
4. The same inputs and the same state give the same list and the same order (deterministic tie-break).

## Seed data the performance test needs (planned; WW-84 owns the dataset)

| Item | Needed | Why |
|---|---|---|
| Organizations, departments | 3 and 6 | mixed-organization load; tenant policy active |
| Hubs | 4 (for example 2, 1, 1 per organization) | `GET /api/v1/hubs` per token as the k6 script does |
| Vehicles | 60 in 2 types, about 15 per hub; most active and AVAILABLE; a few inactive, in MAINTENANCE, RESERVED, in transit (no hub) | exercises every filter |
| Bookings | 10,000 rows with a stated status mix; the large majority in the past (`STARTED`, `CANCELLED`, `RELEASED`), **plus a documented number of future `CONFIRMED` bookings** spread over the 30-day horizon (proposal: at least 5 percent of rows, so that some searches overlap and some return empty) | an all-past dataset never exercises the overlap read |
| Quota | at least one department at quota for some periods | exercises `QUOTA_EXCEEDED` |
| Telemetry | readings for all 60 vehicles, refreshed during the run (the simulator or a refresh step), a small share never reported or silent for over 50 s | otherwise the 50-second freshness limit turns every reading to "unknown" within a minute of seeding |
| Tokens | one EMPLOYEE token per organization | the route is EMPLOYEE only |
