import { useState } from "react";
import { InfoTip } from "../InfoTip";
import { useRead } from "./Dashboard";
import {
  healthLabel,
  metricsPath,
  metricText,
  PERIODS,
  scopeLabel,
  type Period,
  type TechnicalMetric,
  type TechnicalMetrics,
} from "./technicalMetricsFormat";

function Metric({ label, metric }: { label: string; metric: TechnicalMetric }) {
  const text = metricText(metric);
  return (
    <div>
      <dt>{label}</dt>
      <dd className={metric.status === "AVAILABLE" ? undefined : "metric-unavailable"}>{text.value}</dd>
      <dd className="metric-detail muted">{text.detail}</dd>
    </div>
  );
}

/**
 * WW-117 technical metrics, the same panel for every area that shows it (WW-86 places it in platform
 * administration). The backend decides what the signed-in person sees; this only presents it.
 */
export function TechnicalMetricsPanel() {
  const [period, setPeriod] = useState<Period>("PT1H");
  const { data, error, loading } = useRead<TechnicalMetrics>(metricsPath(period), 0);
  const health = data?.platformHealth ? healthLabel(data.platformHealth) : null;
  return (
    <section className="panel technical-metrics" aria-label="Technical metrics">
      <div className="panel-head">
        <h2>
          <span className="label-row">
            Technical metrics
            <InfoTip label="About the technical metrics">
              The error rate counts server errors (5xx) seen by the backend, not network failures seen by clients. The
              latency figure is an aggregate and does not show per-endpoint service levels.
            </InfoTip>
          </span>
        </h2>
        <label className="period-field">
          Period
          <select value={period} onChange={(e) => setPeriod(e.target.value as Period)}>
            {Object.entries(PERIODS).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </select>
        </label>
      </div>
      <p role="status">{loading ? "Loading…" : data ? `Scope: ${scopeLabel(data.scope)}` : ""}</p>
      {error && (
        <p role="alert" className="error">
          Unavailable ({error})
        </p>
      )}
      {health && <p className={health.healthy ? "ok" : "error"}>Platform health: {health.text}</p>}
      {data && (
        <dl className="stats">
          <Metric label="API latency (p95)" metric={data.apiLatencyP95} />
          <Metric label="Server error rate" metric={data.errorRate} />
          <Metric label="Telemetry lag (p95)" metric={data.telemetryLagP95} />
        </dl>
      )}
    </section>
  );
}
