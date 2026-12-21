import { describe, expect, it } from "vitest";
import {
  countText,
  dashboardErrorMessage,
  dashboardPath,
  formatReadTime,
  shortageSummary,
  stateLabel,
  typeLabel,
  unallocatedText,
  typesShown,
} from "./dashboardFormat";
// REQ_WW-26 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

// WW-26 helpers behind the operator dashboard (specs/WW-26-operator-dashboard/spec.md). The server counts; the screen only words.
describe("countText", () => {
  it("shows a real zero as 0", () => {
    expect(countText(0)).toBe("0");
    expect(countText(12)).toBe("12");
  });

  it("says Unavailable when the count could not be read, never 0 (N6, UC10)", () => {
    expect(countText(null)).toBe("Unavailable");
    expect(countText(undefined)).toBe("Unavailable");
  });
});

describe("unallocatedText (W26-D6)", () => {
  it("shows the count without a client filter", () => {
    expect(unallocatedText(3)).toBe("3");
    expect(unallocatedText(0)).toBe("0");
  });

  it("says the vehicles are excluded when a client is selected, instead of 0", () => {
    expect(unallocatedText(null)).toBe("Excluded by the client filter");
  });
});

describe("labels", () => {
  it("words every lifecycle state", () => {
    expect(["AVAILABLE", "RESERVED", "IN_USE", "MAINTENANCE", "RETIRED"].map(stateLabel)).toEqual([
      "Available",
      "Reserved",
      "In use",
      "Maintenance",
      "Retired",
    ]);
  });

  it("words the vehicle types and humanises an unknown one", () => {
    expect(typeLabel("ELECTRIC_BIKE")).toBe("Electric bike");
    expect(typeLabel("CARGO_BIKE")).toBe("Cargo bike");
    expect(typeLabel("SCOOTER")).toBe("Scooter");
    expect(stateLabel("PARKED")).toBe("Parked");
  });
});

describe("dashboardPath", () => {
  it("has no query without filters", () => {
    expect(dashboardPath({ clientId: "", type: "" })).toBe("/api/v1/dashboard/fleet");
  });

  it("adds only the filters that are set, encoded", () => {
    expect(dashboardPath({ clientId: "c5a995de-49f9-4541-9e48-57186f68e851", type: "" })).toBe(
      "/api/v1/dashboard/fleet?clientId=c5a995de-49f9-4541-9e48-57186f68e851",
    );
    expect(dashboardPath({ clientId: "", type: "CARGO_BIKE" })).toBe("/api/v1/dashboard/fleet?type=CARGO_BIKE");
    expect(dashboardPath({ clientId: "a b", type: "X&Y" })).toBe("/api/v1/dashboard/fleet?clientId=a+b&type=X%26Y");
  });
});

describe("shortageSummary (W26-D3, worded from the answer)", () => {
  it("says when no client is short, with the default threshold 0", () => {
    expect(shortageSummary(0, 0, false)).toBe("Every client has at least one available vehicle.");
  });

  it("uses singular and plural with the default threshold 0", () => {
    expect(shortageSummary(1, 0, false)).toBe("1 client has no available vehicle.");
    expect(shortageSummary(3, 0, false)).toBe("3 clients have no available vehicle.");
  });

  it("words a configured threshold instead of claiming none are available", () => {
    expect(shortageSummary(2, 1, false)).toBe("2 clients have at most 1 available vehicle.");
    expect(shortageSummary(1, 3, false)).toBe("1 client has at most 3 available vehicles.");
    expect(shortageSummary(0, 1, false)).toBe("Every client has more than 1 available vehicle.");
    expect(shortageSummary(0, 2, false)).toBe("Every client has more than 2 available vehicles.");
  });

  it("says the count is of the filtered type, since a client may still have vehicles of other types", () => {
    expect(shortageSummary(1, 0, true)).toBe("1 client has no available vehicle of this type.");
    expect(shortageSummary(0, 0, true)).toBe("Every client has at least one available vehicle of this type.");
    expect(shortageSummary(2, 1, true)).toBe("2 clients have at most 1 available vehicle of this type.");
  });
});

describe("dashboardErrorMessage", () => {
  it("explains the filter errors in plain language", () => {
    expect(dashboardErrorMessage("CLIENT_NOT_FOUND")).toMatch(/client no longer exists/i);
    expect(dashboardErrorMessage("VALIDATION_FAILED")).toMatch(/filter/i);
  });

  it("never shows the raw code", () => {
    expect(dashboardErrorMessage("INTERNAL")).not.toContain("INTERNAL");
    expect(dashboardErrorMessage(undefined)).toMatch(/unavailable/i);
  });
});

describe("formatReadTime", () => {
  it("shows the time of the read and n/a for an unreadable value", () => {
    expect(formatReadTime("2026-12-07T10:15:00Z")).toMatch(/\d{2}:\d{2}/);
    expect(formatReadTime("not a date")).toBe("n/a");
  });
});

describe("typesShown (WW-248 AC1)", () => {
  const byType = [
    { type: "ELECTRIC_BIKE", count: 28 },
    { type: "CARGO_BIKE", count: 0 },
  ];
  it("lists only the filtered type", () => {
    expect(typesShown(byType, "ELECTRIC_BIKE")).toEqual([{ type: "ELECTRIC_BIKE", count: 28 }]);
  });
  it("lists every type, zeros included, without a filter", () => {
    expect(typesShown(byType, "")).toEqual(byType);
  });
});
