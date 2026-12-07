> Status: Draft for review, not approved. Prepared 2026-12-07.

# Contract: technical metrics API and panel (producer WW-117)

**Owner:** WW-117. **Consumers:** the client, fleet and admin areas of the frontend; WW-86 AC6 (admin platform health) reuses it unchanged. Consumers cite this file; they do not redefine the shape.
**Status of the shape:** proposed, pending review. Fields marked *(RQn)* depend on an open decision in [review-questions.md](../review-questions.md).

## Endpoint

`GET /api/v1/reporting/technical-metrics?from=<instant>&to=<instant>`

- `from`, `to`: ISO-8601 instants with offset (`2026-12-07T10:00:00Z`). Both required. Allowed range and any presets *(RQ5)*.
- Authentication: browser session (BFF, ADR 0014) or bearer token, like every `/api/v1` route.
- Authorization: roles `CLIENT_MANAGER`, `FLEET_MANAGER`, `ADMIN`. `EMPLOYEE` gets 403. `TECHNICIAN` *(RQ7)*. The response is the same for every allowed role (no role-specific fields), so WW-86 can reuse it as is.
- Read-only, no side effects, no CSRF token needed (GET).

## Response `200 application/json`

The endpoint answers 200 whenever the request is valid and authorised, **including when the metrics source is down**: unavailability is data, reported per metric (Jira AC2).

```json
{
  "from": "2026-12-07T09:00:00Z",
  "to": "2026-12-07T10:00:00Z",
  "scope": "PLATFORM",
  "apiLatencyP95":   { "status": "AVAILABLE",   "value": 182.0, "unit": "ms",    "sampleCount": 5231, "reason": null },
  "errorRate":       { "status": "AVAILABLE",   "value": 0.0042, "unit": "ratio", "sampleCount": 5231, "reason": null },
  "telemetryLagP95": { "status": "UNAVAILABLE", "value": null,  "unit": "ms",    "sampleCount": 12,   "reason": "INSUFFICIENT_SAMPLES" }
}
```

| Field | Type | Meaning |
| --- | --- | --- |
| `from`, `to` | instant | The period actually queried (echo of the request). |
| `scope` | `"PLATFORM"` | What the values cover. Platform-wide is the only scope possible without tenant labels *(RQ1)*. |
| `apiLatencyP95` | Metric | p95 of API request duration in the period. Route set: *(RQ4)*. `sampleCount` = number of API requests. |
| `errorRate` | Metric | Technical failures ÷ API requests, as a ratio 0–1. `sampleCount` is the request count the rate is based on (AC1 "with the number of requests"). Which statuses count as failures: *(RQ3)*. |
| `telemetryLagP95` | Metric | p95 of `observed_at` → committed latest-state update, for applied telemetry messages. `sampleCount` = applied messages measured. |

**Metric object**

| Field | Type | Rule |
| --- | --- | --- |
| `status` | `"AVAILABLE"` \| `"UNAVAILABLE"` | Never omitted. |
| `value` | number \| null | `null` if and only if `status` is `UNAVAILABLE`. Never `0` as a stand-in for missing data. |
| `unit` | `"ms"` \| `"ratio"` | Fixed per metric. |
| `sampleCount` | integer \| null | Whole samples in the period (rounded down). `null` when the source did not answer; present (possibly below the minimum) when it answered. |
| `reason` | `null` \| `"SOURCE_UNAVAILABLE"` \| `"INSUFFICIENT_SAMPLES"` | Set only when `UNAVAILABLE`. `SOURCE_UNAVAILABLE` = the source did not answer usably: connection refused, timeout, non-2xx, Prometheus `status:"error"`, or an empty/`NaN` value despite enough samples. `INSUFFICIENT_SAMPLES` = the source answered and the sample count is below the minimum *(RQ2)*, whatever the value (zero requests in the period lands here). |

Each metric is evaluated independently: one metric can be `UNAVAILABLE` while the others are `AVAILABLE`.

## Errors (RFC 9457 Problem Details, ADR 0016)

| Status | `code` | When |
| --- | --- | --- |
| 401 | `UNAUTHENTICATED` | No session or token. |
| 403 | `ACCESS_DENIED` | Role not allowed (employee). |
| 422 | `VALIDATION_FAILED` | `from`/`to` missing or not an instant, `from` ≥ `to`, or outside the allowed bounds *(RQ5)*; `fields: [{field, message}]`. |

## Panel (UI contract)

- One reusable panel component shows the three metrics with their sample counts and the selected period. Placed in `/app/client`, `/app/fleet` and `/app/admin`; WW-86 places health status beside it on the admin page.
- `UNAVAILABLE` is rendered as the word "unavailable" with the reason in plain words ("metrics source not reachable", "too few samples: N"); never as 0, a dash that could read as zero, a green state or "healthy".
- No colour-only meaning; WCAG 2.2 AA (QA Manual, axe in Playwright).
- Help text states that the error rate is server-side and does not include network failures seen by clients (research R4), and that values are platform-wide *(RQ1)*.

## Compatibility

Additive changes only after approval (new optional fields). Renaming or removing a field, or changing a unit, needs a new contract version agreed with WW-86.
