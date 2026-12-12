> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-18 (the `organization` label depends on the ADR 0008 amendment).

# Contract: meters, `reporting` metrics-source port and PromQL (producer WW-117)

**Owner:** WW-117. The port is internal to `reporting` (ADR 0008: "the `reporting` module queries [Prometheus'] HTTP API"; Table 4.5 "PromQL HTTP"). The **meters** are a contract with WW-84 (dashboards, alerts, SLO1/2/5 per route) and WW-28 (SLO3). The queries are published so QA can rerun them for AC3, promtool can prove them, and a fake can stand in for Prometheus. Provenance: Engineering recommendation unless noted.

> **As implemented (2026-12-12, pending review).** The port is one method, `Map<MetricKind, SourceReading> read(period, scope)`, so the three metrics share one deadline; `SourceReading` also has `NotCollected`, used while the organization scope is switched off (`work-wheels.reporting.organization-metrics=false`, the default): no query is sent and no `organization` label is recorded. The adapter uses `java.net.http.HttpClient`, not `RestClient`. The organization attribution of **telemetry lag** is not implemented (depends on T003), so an organization scope has no lag figure.

## Meters (added by WW-117, Reviewer decision RQ6)

| Micrometer meter | Prometheus series | Tags (besides common `application`, `environment`, `release`) | Buckets | Recorded when |
| --- | --- | --- | --- | --- |
| `http.server.requests` (Spring Boot, existing) | `http_server_requests_seconds_bucket/_count/_sum` | existing `method`, `uri`, `status`, `outcome`, `exception`, `error`; **no organization** | SLO buckets via `management.metrics.distribution.slo.http.server.requests`: 50, 100, 200, 300, 500, 800 ms, 1, 2, 5, 10 s | every request (unchanged) |
| `workwheels.api.requests` (new timer) | `workwheels_api_requests_seconds_bucket/_count/_sum` | `organization` = organization UUID or `none` *(XD-18)*; `server_error` = `true`/`false` | same SLO buckets | every `/api/v1/**` request except `/api/v1/status`, including 401/403 answered by security; an unhandled exception counts as `server_error=true` |
| `telemetry.lag` (new timer) | `telemetry_lag_seconds_bucket/_count/_sum` | `organization` = vehicle's allocated organization UUID or `none` *(XD-18)* | 250, 500 ms, 1, 2, 3, 5, 10, 30, 60 s | message `APPLIED`, duration ≥ 0, clock read right after `upsertIfNewer` returns |
| `telemetry.lag.invalid` (new counter) | `telemetry_lag_invalid_total` | none | — | message `APPLIED` with negative duration; not shown in the panel |
| `workwheels.technical.metrics.instrumentation` (new gauge, value 1) | `workwheels_technical_metrics_instrumentation` | none | — | always, from the release that adds the meters above (coverage marker) |

Attribution of `organization` on requests: the organization of the caller's organization-role memberships when they resolve to exactly one (`CLIENT_MANAGER`, `EMPLOYEE`); `none` otherwise (unauthenticated, `FLEET_MANAGER`, `TECHNICIAN`, `ADMIN`, ambiguous). Each request or message increments exactly one `organization` value. If XD-18 is rejected, the `organization` tag is dropped from both meters and everything else stays.

Exact Prometheus names are confirmed against the real scrape in the first instrumentation test (Micrometer's naming of timers and gauges); this table is updated if they differ.

## Port (Java, framework-free, in `reporting.domain`)

```java
/** Reads aggregate measurements for one period and scope. Never throws for an unreachable source. */
public interface TechnicalMetricsSource {
    SourceReading apiLatencyP95(MeasurementPeriod period, MetricsScope scope);
    SourceReading errorRate(MeasurementPeriod period, MetricsScope scope);
    SourceReading telemetryLagP95(MeasurementPeriod period, MetricsScope scope);
}

/** Answered: value (absent if empty/invalid), sample count, coverage 0..1. Or the source failed. */
public sealed interface SourceReading {
    record Answered(OptionalDouble value, double sampleCount, double coverage) implements SourceReading {}
    record Unreachable() implements SourceReading {}
}
```

`MetricsScope` is `Platform` or `Organization(UUID)`. The domain policy ([data-model.md](../data-model.md)) turns a reading into a metric state. Adapters never decide "available".

## Adapter: Prometheus over HTTP

- Call: `GET {base-url}/api/v1/query?query=<PromQL>&time=<T>`, all queries of one request in parallel, one overall deadline of 500 ms (Reviewer decision RQ9, subject to measurement).
- `T` = `to` as epoch seconds; `R` = `to − from` in whole seconds; `S` = scrape interval in seconds (15, property `work-wheels.reporting.scrape-interval`, must equal `prometheus.yml`). The same `T` and `R` for every query of one request.
- `{scope}` = empty for platform; `organization="<uuid>"` for an organization. The UUID comes from a `java.util.UUID` read from the membership; no client text is ever placed in a query.
- `Unreachable`: connection error, timeout, HTTP non-2xx, JSON `status:"error"`, unparsable body. If any query of a metric is unreachable, that metric's reading is `Unreachable`.
- Value queries: empty vector, `NaN`, `±Inf`, negative value, or a ratio above 1 → `Answered` with empty value.
- Count and coverage queries end in `or vector(0)`, so a series that never existed (organization without requests, period before the release, MQTT disabled) reads 0, not empty. If one still comes back empty, the adapter treats it as 0. A 0 count leads to `INSUFFICIENT_SAMPLES`; a 0 coverage to `INSUFFICIENT_COVERAGE`.
- Configuration: `work-wheels.reporting.prometheus.base-url` (no default; unset → every reading `Unreachable`), `work-wheels.reporting.prometheus.timeout` (500 ms), `work-wheels.reporting.min-samples` (100), `work-wheels.reporting.min-coverage` (0.90), `work-wheels.reporting.scrape-interval` (15 s).

## Queries

`A` = `job="backend", {scope}` on `workwheels_api_requests_seconds_*` (the meter already excludes `/api/v1/status` and non-API paths). `L` = `job="backend", {scope}` on `telemetry_lag_seconds_*`.

| Reading | Expression |
| --- | --- |
| API p95 (s → ms) | `histogram_quantile(0.95, sum by (le) (increase(workwheels_api_requests_seconds_bucket{A}[Rs])))` |
| API sample count | `sum(increase(workwheels_api_requests_seconds_count{A}[Rs])) or vector(0)` |
| Error rate (ratio) | `(sum(increase(workwheels_api_requests_seconds_count{A, server_error="true"}[Rs])) or vector(0)) / sum(increase(workwheels_api_requests_seconds_count{A}[Rs]))` |
| Error-rate sample count | same as API sample count |
| Telemetry lag p95 (s → ms) | `histogram_quantile(0.95, sum by (le) (increase(telemetry_lag_seconds_bucket{L}[Rs])))` |
| Telemetry lag sample count | `sum(increase(telemetry_lag_seconds_count{L}[Rs])) or vector(0)` |
| API coverage | `clamp_max(sum(count_over_time(workwheels_technical_metrics_instrumentation{job="backend"}[Rs])) * S / R, 1) or vector(0)` |
| Telemetry coverage | min(API coverage, `clamp_max(sum(sum_over_time(telemetry_mqtt_subscribed{job="backend"}[Rs])) * S / R, 1) or vector(0)`) — the minimum is taken in the backend |

Notes:
- `or vector(0)`: the `server_error="true"` series exists only after the first 5xx since start; without it a real 0 % would read as empty. An empty denominator still gives an empty result (count 0 → `INSUFFICIENT_SAMPLES`).
- Counts from `increase()` are extrapolated estimates; the policy uses `floor(count)` and the API flags them as estimates.
- Coverage counts stored samples, so Prometheus' 5-minute lookback cannot hide a gap. It assumes one backend instance (spec Assumptions).
- Coverage is identical for every organization: one scrape carries them all.
- `histogram_quantile` interpolates inside a bucket; values between bucket edges are estimates, edges at SLO thresholds are exact.

## Proof of the queries

- `app/monitoring/technical-metrics.test.yml` (promtool `promql_expr_test`) instantiates every expression above for fixed inputs (`R = 3600`, `S = 15`, two fixed organization UUIDs plus `none`) over deterministic `input_series`, with hand-computed expected values.
- A backend unit test asserts the adapter renders exactly those strings for the same inputs.
- WireMock tests prove HTTP behaviour (down, slow, error, partial failure) and the empty-result mapping (empty count → 0, empty coverage → 0), not PromQL semantics.
