import { describe, expect, it } from "vitest";
import {
  healthLabel,
  metricsPath,
  metricText,
  percentText,
  scopeLabel,
  type TechnicalMetric,
} from "./technicalMetricsFormat";
// REQ_WW-117 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

const metric = (change: Partial<TechnicalMetric>): TechnicalMetric => ({
  status: "AVAILABLE",
  value: 250,
  unit: "ms",
  sampleCount: 1000,
  coverage: 1,
  ...change,
});

describe("technical metric text", () => {
  it("shows a value with its evidence, counts marked approximate", () => {
    expect(metricText(metric({ value: 182.4, sampleCount: 2150, coverage: 0.987 }))).toEqual({
      value: "182 ms",
      detail: "about 2150 samples, collected for 98 % of the period",
    });
  });

  it("shows a ratio as a percentage, a real zero as 0 and a tiny rate as not zero", () => {
    expect(metricText(metric({ unit: "ratio", value: 0.0014 })).value).toBe("0.14 %");
    expect(metricText(metric({ unit: "ratio", value: 0 })).value).toBe("0 %");
    expect(percentText(0.000001)).toBe("< 0.01 %");
    expect(percentText(1)).toBe("100 %");
  });

  it.each([
    [{ status: "SOURCE_UNAVAILABLE", sampleCount: null, coverage: null }, "metrics source not reachable"],
    [{ status: "SOURCE_UNAVAILABLE" }, "the metrics source gave no valid value"],
    [{ status: "INSUFFICIENT_COVERAGE", coverage: 0.899 }, "data collected for only 89 % of the period"],
    [{ status: "INSUFFICIENT_SAMPLES", sampleCount: 42 }, "too few samples: 42"],
    [{ status: "SCOPE_NOT_COLLECTED", sampleCount: null, coverage: null }, "not collected per organization yet"],
  ] as const)("says why %o has no value, and never shows a number", (change, reason) => {
    const text = metricText(metric({ ...change, value: null }));
    expect(text).toEqual({ value: "Unavailable", detail: reason });
  });

  it("does not trust a value that comes with an unavailable state, nor an available state without one", () => {
    expect(metricText(metric({ status: "INSUFFICIENT_SAMPLES", value: 0, sampleCount: 1 })).value).toBe("Unavailable");
    expect(metricText(metric({ value: null })).value).toBe("Unavailable");
  });

  it("only calls UP healthy", () => {
    expect(healthLabel("UP")).toEqual({ text: "Up", healthy: true });
    expect(healthLabel("DOWN")).toEqual({ text: "Down", healthy: false });
    expect(healthLabel("UNKNOWN")).toEqual({ text: "Unknown", healthy: false });
    expect(healthLabel("SOMETHING_ELSE")).toEqual({ text: "Unknown", healthy: false });
  });

  it("asks for a preset and names the scope without an organization name", () => {
    expect(metricsPath("PT24H")).toBe("/api/v1/reporting/technical-metrics?period=PT24H");
    expect(scopeLabel({ type: "PLATFORM" })).toBe("Whole platform");
    expect(scopeLabel({ type: "ORGANIZATION", organizationId: "x" })).toBe("Your organization");
  });
});
