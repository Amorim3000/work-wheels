> Status: Draft for review, not approved. Prepared 2026-12-07.

# Contract: `reporting` metrics-source port and PromQL (producer WW-117)

**Owner:** WW-117. Internal to the `reporting` module (ADR 0008: "the `reporting` module queries [Prometheus'] HTTP API"; Table 4.5 "PromQL HTTP"). No other module calls it. It is published so that QA can rerun the same queries for AC3 and so that a fake adapter can stand in for Prometheus in tests. Proposed, pending review.

## Port (Java, framework-free, in `reporting.domain`)

```java
/** Reads aggregate technical measurements for a period. Never throws for an unreachable source. */
public interface TechnicalMetricsSource {
    SourceReading apiLatencyP95(MeasurementPeriod period);
    SourceReading errorRate(MeasurementPeriod period);
    SourceReading telemetryLagP95(MeasurementPeriod period);
}

/** Either an answer (value may be absent when there were no samples) or "source unavailable". */
public sealed interface SourceReading {
    record Answered(OptionalDouble value, double sampleCount) implements SourceReading {}
    record Unreachable() implements SourceReading {}
}
```

The domain policy (see [data-model.md](../data-model.md)) turns a `SourceReading` plus the minimum sample count into a `TechnicalMetric`. Adapters never decide "available".

## Adapter: Prometheus over HTTP

- Call: `GET {base-url}/api/v1/query?query=<PromQL>&time=<to as epoch seconds>`, one call per expression, with a total timeout (value *RQ9*).
- `R` below is the period length in whole seconds, `to − from`, written as `[<R>s]`.
- All series are filtered to `job="backend"`. No tenant, user or vehicle label is used or needed.
- Any of these → `Unreachable`: connection error, timeout, HTTP non-2xx, JSON `status:"error"`. Empty vector or `NaN`/`±Inf` value → `Answered` with empty value; the policy then decides the reason from the sample count (see data-model.md).
- Configuration: `work-wheels.reporting.prometheus.base-url` (no default: unset means every reading is `Unreachable`) and `work-wheels.reporting.prometheus.timeout`.

## Queries (proposed; route filter pending RQ4, failure filter pending RQ3)

`API` below stands for the route selector `job="backend", uri=~"/api/v1/.+", uri!="/api/v1/status"` *(RQ4)*.

| Reading | Value expression | Sample-count expression |
| --- | --- | --- |
| API p95 latency (seconds; adapter converts to ms) | `histogram_quantile(0.95, sum by (le) (increase(http_server_requests_seconds_bucket{API}[Rs])))` | `sum(increase(http_server_requests_seconds_count{API}[Rs]))` |
| Error rate (ratio) | `(sum(increase(http_server_requests_seconds_count{API, status=~"FAILURES"}[Rs])) or vector(0)) / sum(increase(http_server_requests_seconds_count{API}[Rs]))` | same denominator as the line above |
| Telemetry lag p95 (seconds; adapter converts to ms) | `histogram_quantile(0.95, sum by (le) (increase(telemetry_lag_seconds_bucket{job="backend"}[Rs])))` | `sum(increase(telemetry_lag_seconds_count{job="backend"}[Rs]))` |

`or vector(0)`: Micrometer creates a series for a status only after the first such response since start, so with no failures the numerator would be empty and a real 0 % would read as unavailable. An empty denominator still gives an empty result (count 0, unavailable).

`FAILURES` *(RQ3)*: recommended `5..`. The k6 alternative is every status except `200|201|409|422`.

## Metrics this relies on (exist or proposed)

| Prometheus series | Micrometer meter | State on `main` |
| --- | --- | --- |
| `http_server_requests_seconds_count` | `http.server.requests` (Spring Boot) | exists |
| `http_server_requests_seconds_bucket` | same, with `percentiles-histogram` on | **missing**; proposed config (research R2, RQ6) |
| `telemetry_lag_seconds_bucket`, `_count` | `telemetry.lag` timer in `TelemetryMetrics` | **missing**; proposed (research R3, RQ6) |
| `telemetry_lag_invalid_total` | `telemetry.lag.invalid` counter | **missing**; proposed (research R3); not shown in the panel |

Labels of the new meters: only the common tags from `application.yml:68-72` (`application`, `environment`, `release`). No vehicle, organization or user tag.
