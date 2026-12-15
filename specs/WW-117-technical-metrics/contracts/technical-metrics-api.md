> Status: Draft — review consolidated 2026-12-07, updated 2026-12-11; not approved. Pending: XD-18 (organization scope; `clientId` parameter for FLEET_MANAGER/ADMIN).

# Contract: technical metrics API and panel (producer WW-117)

**Owner:** WW-117 — collection, formulas, this contract and the reusable panel. **Consumers:** client and fleet areas of the frontend (placed by WW-117); WW-86 platform health places the same panel unchanged in the admin area and reads `platformHealth` (Reviewer decision RQ10, XD-18; `platformHealth`: Developer contract with WW-86, same author). Consumers cite this file; they do not redefine the shape.

> **As implemented (2026-12-12, pending review).** A fifth metric status, `SCOPE_NOT_COLLECTED` (value, count and coverage `null`), answers an organization scope while per-organization collection is off (XD-18 pending): a client manager never receives platform figures instead. The panel reads "not collected per organization yet", and "too few samples: N" without the minimum, which the response does not carry.

## Endpoint

`GET /api/v1/reporting/technical-metrics?period=<preset>[&clientId=<uuid>]`

The organization parameter follows the reporting convention agreed with the WW-26 developer (`clientId`, `type`; PR #107). The response field `scope.organizationId` keeps its name, since it describes the data, not a filter.

- `period`: `PT15M`, `PT1H` (default when absent), `PT24H`, `P7D` (Reviewer decision RQ5). The server sets `to` = request time truncated to whole seconds and `from` = `to − period`; every query of the request uses that `from`/`to`.
- `clientId` (optional):
  - `CLIENT_MANAGER`: may be omitted (own organization). Equal to their own organization → served. Any other value → `404 ORGANIZATION_NOT_FOUND`, the same answer as for an unknown organization (XD-14).
  - `FLEET_MANAGER`, `ADMIN`: **Pending PO approval** (XD-18). Until approved, a request from these roles carrying the parameter gets `422 VALIDATION_FAILED`. If approved: a known organization → its figures; unknown → 404.
  - If XD-18 is rejected, the parameter is removed and the endpoint is platform-only for every role.
- Authentication: browser session (BFF, ADR 0014) or bearer token.
- Authorization (Reviewer decision RQ7): `CLIENT_MANAGER`, `FLEET_MANAGER`, `ADMIN`. `EMPLOYEE`, `TECHNICIAN` → 403 (default deny).
- Scope resolution (Engineering recommendation): `VehicleController.organizationScope` gives the platform scope only to `FLEET_MANAGER`; this endpoint extends that rule with `ADMIN`. `FLEET_MANAGER` or `ADMIN` → platform; otherwise the organization of the `CLIENT_MANAGER` membership, read server-side; none → 403. `TenantContext` is not used for this decision.
- Read-only, no side effects, no CSRF token needed (GET).

## Response `200 application/json`

200 whenever the request is valid and authorised, **including when the metrics source is down**: unavailability is data, reported per metric (Jira AC2).

```json
{
  "from": "2026-12-07T09:00:00Z",
  "to": "2026-12-07T10:00:00Z",
  "period": "PT1H",
  "scope": { "type": "ORGANIZATION", "organizationId": "7f3c…" },
  "apiLatencyP95":   { "status": "AVAILABLE",            "value": 182.0,  "unit": "ms",    "sampleCount": 2150, "sampleCountEstimated": true, "coverage": 0.98 },
  "errorRate":       { "status": "AVAILABLE",            "value": 0.0014, "unit": "ratio", "sampleCount": 2150, "sampleCountEstimated": true, "coverage": 0.98 },
  "telemetryLagP95": { "status": "INSUFFICIENT_SAMPLES", "value": null,   "unit": "ms",    "sampleCount": 42,   "sampleCountEstimated": true, "coverage": 0.97 }
}
```

For `FLEET_MANAGER` and `ADMIN` the response also carries `platformHealth`:

```json
{ "scope": { "type": "PLATFORM" }, "platformHealth": "UP", "apiLatencyP95": { … }, "errorRate": { … }, "telemetryLagP95": { … } }
```

| Field | Type | Meaning |
| --- | --- | --- |
| `from`, `to`, `period` | instant, instant, preset | The window actually queried. |
| `scope` | `{type: "PLATFORM"}` or `{type: "ORGANIZATION", organizationId}` | What the values cover. Never an organization name. |
| `apiLatencyP95` | Metric | p95 of `/api/v1/**` requests (except `/api/v1/status`) in the scope; `sampleCount` = requests. Does not prove any per-endpoint SLO. |
| `errorRate` | Metric | 5xx ÷ requests of the same population, ratio 0–1; the frontend shows a percentage. `sampleCount` = requests. |
| `telemetryLagP95` | Metric | p95 of `observed_at` → committed latest-state update for applied messages with valid duration; `sampleCount` = those messages. |
| `platformHealth` | `UP` \| `DOWN` \| `UNKNOWN` | Present only for `FLEET_MANAGER` and `ADMIN`; omitted for `CLIENT_MANAGER`. Computed server-side, at request time, from the backend's own aggregated health indicator (in-process; the browser cannot reach `/actuator/health`: `app/frontend/nginx.conf:16,29`, `app/compose.deploy.yml:27-28`). Mapping: `UP` → `UP`; `DOWN` or `OUT_OF_SERVICE` → `DOWN`; `UNKNOWN`, an error or no answer within the request budget → `UNKNOWN`. Independent of Prometheus: a Prometheus outage does not change it. Never shown as healthy unless `UP`. Coordinator decision 2026-12-07; Developer contract with WW-86 (same author). |

**Metric object**

| Field | Type | Rule |
| --- | --- | --- |
| `status` | `AVAILABLE` \| `SOURCE_UNAVAILABLE` \| `INSUFFICIENT_COVERAGE` \| `INSUFFICIENT_SAMPLES` | Never omitted. First matching state in this order: source unreachable → `INSUFFICIENT_COVERAGE` (coverage < 0.90) → `INSUFFICIENT_SAMPLES` (floor(count) < 100) → `SOURCE_UNAVAILABLE` for an invalid value (empty, NaN, ±Inf, negative, ratio > 1) → `AVAILABLE`. Same policy as [data-model.md](../data-model.md). |
| `value` | number \| null | Non-null only when `AVAILABLE`. Never `0` as a stand-in for missing data. ms values in milliseconds (converted from seconds); `errorRate` as a ratio. |
| `unit` | `"ms"` \| `"ratio"` | Fixed per metric. |
| `sampleCount` | integer \| null | `floor` of the `increase()` estimate; `null` when the source did not answer. |
| `sampleCountEstimated` | boolean | `true`: counts come from `increase()` and are extrapolated estimates. |
| `coverage` | number \| null | Fraction 0–1 of the period during which the metric was collected; `null` when the source did not answer. |

`sampleCount` and `coverage` are `null` only when the source did not answer; when it answers with an invalid value (NaN, ±Inf) they are still reported and only `value` is `null` (aligned with data-model.md; test-design finding).

Each metric is evaluated independently.

## Errors (RFC 9457 Problem Details with `code`, ADR 0016, XD-14)

| Status | `code` | When |
| --- | --- | --- |
| 401 | `UNAUTHENTICATED` | No session or token. |
| 403 | `ACCESS_DENIED` | Role not allowed (employee, technician), or a client manager without exactly one organization. |
| 404 | `ORGANIZATION_NOT_FOUND` | `clientId` unknown or outside the caller's organization. |
| 422 | `VALIDATION_FAILED` | `period` not one of the presets, `clientId` not a UUID, or `clientId` sent by a role not allowed to choose (until XD-18 decides); `fields: [{field, message}]`. |

## Panel (UI contract)

- One reusable component shows the period selector (four presets, 1 h selected), the scope ("Your organization" or "Whole platform"), the three metrics with sample counts (marked approximate) and coverage. WW-117 places it in `/app/client` (`ClientArea`) and `/app/fleet` (`FleetArea`); WW-86 alone places it in `/app/admin` (platform health) and owns that E2E check.
- Unavailable states are shown as the word "unavailable" plus the reason in plain words: "metrics source not reachable", "data collected for only N % of the period", "too few samples: N (minimum 100)". Never 0, never a dash that could read as zero, never a green or "healthy" state.
- Error rate shown as a percentage. Help text: the error rate counts server errors (5xx) seen by the backend; network failures seen by clients are not included; the latency figure is an aggregate and does not show per-endpoint SLOs.
- No colour-only meaning; WCAG 2.2 AA (axe in Playwright).

## Compatibility

Additive changes only after approval (new optional fields); `platformHealth` is such an additive field, agreed with WW-86. Renaming or removing a field, or changing a unit, needs a new contract version agreed with WW-86.
