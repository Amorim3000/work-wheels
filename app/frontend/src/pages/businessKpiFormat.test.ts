import { describe, expect, it } from "vitest";
import {
  inputsText,
  percent,
  reasonText,
  targetText,
  valueText,
  type AvailabilityKpi,
  type Kpi,
} from "./businessKpiFormat";
// REQ_WW-90 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

const kpi = (over: Partial<Kpi>): Kpi => ({
  available: true,
  value: 0.0694,
  unit: "fraction",
  numerator: 5,
  denominator: 72,
  inputUnit: "hours",
  reason: null,
  tripsRecordedSince: null,
  ...over,
});

const availability = (over: Partial<AvailabilityKpi>): AvailabilityKpi => ({
  available: true,
  value: 0.9167,
  unit: "fraction",
  numerator: 66,
  denominator: 72,
  inputUnit: "hours",
  reason: null,
  rule: "SERVICEABLE",
  target: null,
  targetReason: "TARGET_NOT_CONFIGURED",
  targetMet: null,
  ...over,
});

describe("business KPI texts (WW-90)", () => {
  it("shows fractions as percentages with one decimal, as the test design's fixture", () => {
    expect(percent(0.0694)).toBe("6.9 %");
    expect(percent(0.8333)).toBe("83.3 %");
    expect(percent(0.9167)).toBe("91.7 %");
    expect(percent(0)).toBe("0.0 %");
  });

  it("shows a real zero as zero but an unavailable KPI never as a number", () => {
    expect(valueText("utilization", kpi({ value: 0, numerator: 0 }))).toBe("0.0 %");
    const missing = kpi({
      available: false,
      value: null,
      numerator: null,
      denominator: null,
      reason: "NO_ACTIVE_TIME",
    });
    expect(valueText("utilization", missing)).toBe("Unavailable: no vehicle was active in this period.");
    expect(valueText("utilization", missing)).not.toMatch(/\d/);
    expect(inputsText("utilization", missing)).toBeNull();
  });

  it("says why trips are missing, with the recording date when known", () => {
    expect(reasonText({ reason: "TRIPS_NOT_RECORDED", tripsRecordedSince: "2026-12-19T00:00:00Z" })).toBe(
      "Unavailable: trips were not recorded before 19 Dec 2026.",
    );
    expect(reasonText({ reason: "TRIPS_NOT_RECORDED", tripsRecordedSince: null })).toBe(
      "Unavailable: the start of trip recording is not known yet.",
    );
    expect(reasonText({ reason: "SOURCE_UNAVAILABLE" })).toBe("Unavailable — try again later.");
  });

  it("shows uses per day and repair time in their units with the inputs", () => {
    expect(valueText("uses", kpi({ value: 1, numerator: 3, denominator: 3 }))).toBe("1.00 uses per vehicle per day");
    expect(inputsText("uses", kpi({ value: 1, numerator: 3, denominator: 3 }))).toBe(
      "3 trips over 3 active vehicle-days",
    );
    expect(valueText("repair", kpi({ value: 14.3, numerator: 43, denominator: 3 }))).toBe("14.3 h");
    expect(inputsText("repair", kpi({ value: 14.3, numerator: 43, denominator: 3 }))).toBe(
      "average of 3 resolved fault repairs",
    );
  });

  it("never shows a missing target as 0 % or as a miss", () => {
    expect(targetText(availability({}))).toBe("Target unavailable: no contract target is configured.");
    expect(targetText(availability({ target: 0.95, targetMet: false }))).toBe("Contract target 95.0 % — not met");
  });
});
