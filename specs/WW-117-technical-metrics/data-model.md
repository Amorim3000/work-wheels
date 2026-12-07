> Status: Draft for review, not approved. Prepared 2026-12-07.

# Data model: WW-117 — Technical metrics

Nothing is persisted. No table, no Flyway migration, no tenant-owned record, so row-level security (ADR 0016, V7) and booking locks (ADR 0003) do not apply. All types are plain Java in `reporting.domain`, free of Spring (constitution principle 2).

## MeasurementPeriod (value object)

| Field | Type | Rule |
| --- | --- | --- |
| `from` | `Instant` | required |
| `to` | `Instant` | required, `from < to` |

Further bounds (maximum length, not in the future, not older than retention) are [NEEDS CLARIFICATION: RQ5]. Technical ceiling: Prometheus retention of 7 days / 1 GB (`app/compose.monitoring.yml:11-12`). The current time comes from an injected `Clock` (CONTRIBUTING).

## MetricKind (enum)

`API_LATENCY_P95` (unit ms), `ERROR_RATE` (unit ratio), `TELEMETRY_LAG_P95` (unit ms).

## TechnicalMetric (value object)

Two states only:

- **Available**: `kind`, `value` (double, finite, ≥ 0), `sampleCount` (long ≥ minimum).
- **Unavailable**: `kind`, `reason` (`SOURCE_UNAVAILABLE` | `INSUFFICIENT_SAMPLES`), `sampleCount` (long or absent).

There is no way to build an "available" metric without a value and enough samples. No zero default exists.

## Availability policy (pure function)

```
evaluate(kind, reading, minSamples):
  Unreachable                                  -> Unavailable(SOURCE_UNAVAILABLE, no count)
  Answered(value empty or not finite, count)   -> count < minSamples ? Unavailable(INSUFFICIENT_SAMPLES, floor(count))
                                                                     : Unavailable(SOURCE_UNAVAILABLE, floor(count))
  Answered(value, count) and floor(count) < minSamples -> Unavailable(INSUFFICIENT_SAMPLES, floor(count))
  Answered(value, count)                       -> Available(value, floor(count))
```

`minSamples` is [NEEDS CLARIFICATION: RQ2]; it is a configuration value, never hard-coded. Whether one minimum applies to all three metrics is part of RQ2. A requested period with zero requests gives count 0, so the error rate is unavailable rather than 0 % (spec edge cases).

## TechnicalMetricsReport (value object)

`period`, `scope` (`PLATFORM`, pending RQ1), `apiLatencyP95`, `errorRate`, `telemetryLagP95`. Serialized as in [contracts/technical-metrics-api.md](contracts/technical-metrics-api.md).

## New meters (telemetry module, proposed, pending RQ6)

| Meter | Type | Recorded when | Tags |
| --- | --- | --- | --- |
| `telemetry.lag` | Timer, histogram on | message `APPLIED`, duration ≥ 0, measured after the upsert returned | common tags only |
| `telemetry.lag.invalid` | Counter | message `APPLIED` with negative duration (device clock ahead) | common tags only |
