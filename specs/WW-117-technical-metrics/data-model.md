> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-18.

# Data model: WW-117 — Technical metrics

Nothing is persisted: no table and no Flyway migration (if review adds one, it takes the next free number at rebase time). The only PostgreSQL read is the caller's organization, resolved outside reporting: `iam` reads the caller's local memberships (it already uses `organization.api.MembershipService` in `TenantContextFilter`) and hands reporting the authorized context as a request attribute; reporting never calls `MembershipService`, which WW-26's `ReportingArchitectureTest` forbids (Francisco Correia's engineering decision, 2026-12-11), inside the request's existing tenant context; it adds no RLS policy. All types below are plain Java in `reporting.domain`, free of Spring. Provenance: Engineering recommendation unless noted.

## MeasurementPeriod (value object)

| Field | Type | Rule |
| --- | --- | --- |
| `preset` | `PT15M` \| `PT1H` \| `PT24H` \| `P7D` | Reviewer decision RQ5; default `PT1H` |
| `to` | `Instant` | request time from the injected `Clock`, truncated to seconds |
| `from` | `Instant` | `to − preset` |

`rangeSeconds()` = `to − from` in whole seconds, used as `[Rs]` in every query of the request.

## MetricsScope (value object)

`Platform` or `Organization(UUID organizationId)`. Built only by the application service from the authenticated caller (research R7); never from request text except the optional, validated `organizationId` that must equal the caller's own organization (client manager) or, if XD-18 allows it, be chosen by a fleet manager or admin.

## MetricKind (enum)

`API_LATENCY_P95` (ms), `ERROR_RATE` (ratio), `TELEMETRY_LAG_P95` (ms).

## TechnicalMetric (value object)

| State | Carries |
| --- | --- |
| `AVAILABLE` | value (finite, ≥ 0; ratio ≤ 1), unit, `sampleCount` (≥ minimum), `coverage` (≥ minimum) |
| `SOURCE_UNAVAILABLE` | unit only |
| `INSUFFICIENT_COVERAGE` | unit, `sampleCount`, `coverage` |
| `INSUFFICIENT_SAMPLES` | unit, `sampleCount`, `coverage` |

There is no way to build an `AVAILABLE` metric without a valid value, enough samples and enough coverage. No zero default exists.

## Availability policy (pure function)

```
evaluate(kind, reading, minSamples = 100, minCoverage = 0.90):
  Unreachable                                    -> SOURCE_UNAVAILABLE
  Answered(value, count, coverage):
    coverage < minCoverage                       -> INSUFFICIENT_COVERAGE(floor(count), coverage)
    floor(count) < minSamples                    -> INSUFFICIENT_SAMPLES(floor(count), coverage)
    value empty / NaN / ±Inf / < 0 / ratio > 1   -> SOURCE_UNAVAILABLE
    otherwise                                    -> AVAILABLE(value, floor(count), coverage)
```

An empty count or coverage result is 0 (contracts/metrics-source-port.md), so "never existed" reaches the coverage or sample rule, not `SOURCE_UNAVAILABLE`.

Order of states (Engineering recommendation): source unavailable → coverage → samples → available. An invalid value with too few samples reports the sample problem, because an empty result with zero requests is the normal "no activity" case. `minSamples` (Reviewer decision RQ2) and `minCoverage` (Reviewer decision RQ11) are configuration, never hard-coded in the policy; boundary tests use 99/100 and 0.89/0.90.

## PlatformHealth (enum)

`UP`, `DOWN`, `UNKNOWN`. Mapped from the backend's own aggregated health status (`UP` → `UP`; `DOWN`, `OUT_OF_SERVICE` → `DOWN`; anything else, an error or a timeout → `UNKNOWN`). Coordinator decision 2026-12-07; Developer contract with WW-86. Mapping: Engineering recommendation.

## TechnicalMetricsReport (value object)

`period`, `scope`, `apiLatencyP95`, `errorRate`, `telemetryLagP95`, and `platformHealth` only when the caller is `FLEET_MANAGER` or `ADMIN`. Serialized as in [contracts/technical-metrics-api.md](contracts/technical-metrics-api.md).

## Meters (telemetry, reporting web filter, configuration)

Defined in [contracts/metrics-source-port.md](contracts/metrics-source-port.md#meters-added-by-ww-117-reviewer-decision-rq6). The `organization` tag exists only if XD-18 is approved.

## Fleet API change (Developer contract with the fleet module owner)

`fleet.api.VehicleRef(UUID id, String identifier)` gains a nullable `UUID organizationId` (current allocation). Additive; existing callers keep working. Used only to tag `telemetry.lag`.
