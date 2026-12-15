/** WW-117 panel texts. Missing data is said in words: never a number, never a healthy state. */
export type MetricStatus =
  "AVAILABLE" | "SOURCE_UNAVAILABLE" | "INSUFFICIENT_COVERAGE" | "INSUFFICIENT_SAMPLES" | "SCOPE_NOT_COLLECTED";

export interface TechnicalMetric {
  status: MetricStatus;
  value: number | null;
  unit: "ms" | "ratio";
  sampleCount: number | null;
  coverage: number | null;
}

export interface TechnicalMetrics {
  from: string;
  to: string;
  period: Period;
  scope: { type: "PLATFORM" | "ORGANIZATION"; organizationId?: string };
  platformHealth?: string;
  apiLatencyP95: TechnicalMetric;
  errorRate: TechnicalMetric;
  telemetryLagP95: TechnicalMetric;
}

export const PERIODS = {
  PT15M: "Last 15 minutes",
  PT1H: "Last hour",
  PT24H: "Last 24 hours",
  P7D: "Last 7 days",
} as const;
export type Period = keyof typeof PERIODS;

export const metricsPath = (period: Period) => `/api/v1/reporting/technical-metrics?period=${period}`;

export const scopeLabel = (scope: TechnicalMetrics["scope"]) =>
  scope.type === "PLATFORM" ? "Whole platform" : "Your organization";

/** Rounded down, so that 89.9 % is never read as the 90 % that was required. */
const wholePercent = (fraction: number) => Math.floor(fraction * 100 + 1e-9);

export function percentText(ratio: number) {
  if (ratio > 0 && ratio < 0.0001) return "< 0.01 %";
  return `${Number((ratio * 100).toFixed(2))} %`;
}

export function metricText(metric: TechnicalMetric): { value: string; detail: string } {
  if (metric.status === "AVAILABLE" && metric.value !== null) {
    const value = metric.unit === "ratio" ? percentText(metric.value) : `${Math.round(metric.value)} ms`;
    return {
      value,
      detail: `about ${metric.sampleCount} samples, collected for ${wholePercent(metric.coverage ?? 0)} % of the period`,
    };
  }
  return { value: "Unavailable", detail: reason(metric) };
}

function reason(metric: TechnicalMetric) {
  switch (metric.status) {
    case "INSUFFICIENT_COVERAGE":
      return `data collected for only ${wholePercent(metric.coverage ?? 0)} % of the period`;
    case "INSUFFICIENT_SAMPLES":
      return `too few samples: ${metric.sampleCount}`;
    case "SCOPE_NOT_COLLECTED":
      return "not collected per organization yet";
    case "SOURCE_UNAVAILABLE":
      return metric.sampleCount === null ? "metrics source not reachable" : "the metrics source gave no valid value";
    default:
      return "no value";
  }
}

export function healthLabel(health: string) {
  if (health === "UP") return { text: "Up", healthy: true };
  return { text: health === "DOWN" ? "Down" : "Unknown", healthy: false };
}
