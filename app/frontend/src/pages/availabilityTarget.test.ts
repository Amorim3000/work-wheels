import { describe, expect, it } from "vitest";
import { parseTarget, targetText } from "./availabilityTarget";
// REQ_WW-90 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

describe("parseTarget", () => {
  it("accepts 0 to 100 with up to two decimals, and a comma", () => {
    expect(parseTarget("90")).toEqual({ value: 90 });
    expect(parseTarget("92,5")).toEqual({ value: 92.5 });
    expect(parseTarget("0")).toEqual({ value: 0 });
    expect(parseTarget("100.00")).toEqual({ value: 100 });
  });

  it("treats an empty field as no target", () => {
    expect(parseTarget("  ")).toEqual({ value: null });
  });

  it("refuses values outside the range or with more decimals", () => {
    expect(parseTarget("100.01")).toHaveProperty("error");
    expect(parseTarget("-1")).toHaveProperty("error");
    expect(parseTarget("90.125")).toHaveProperty("error");
    expect(parseTarget("abc")).toHaveProperty("error");
  });
});

describe("targetText", () => {
  it("says target unavailable instead of 0 when none is set", () => {
    expect(targetText(null)).toMatch(/target unavailable/);
    expect(targetText(90)).toBe("90 %");
  });
});
