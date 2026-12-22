import { describe, expect, it } from "vitest";
import { batteryText, bookingStart, matchesSearchRequest } from "./Availability";
// REQ_WW-29 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

describe("availability booking handover", () => {
  it("preserves the now token so booking does not receive a past resolved instant", () => {
    expect(bookingStart("now", "2026-12-15T12:00:00Z")).toBe("now");
    expect(bookingStart("2026-12-16T12:00:00Z", "2026-12-16T12:00:00Z")).toBe("2026-12-16T12:00:00Z");
  });

  it("invalidates a booking handover when any searched input has changed", () => {
    const request = {
      hubId: "hub-a",
      type: "ELECTRIC_BIKE",
      start: "2026-12-16T14:00:00Z",
      durationMinutes: 30,
    };
    expect(matchesSearchRequest(request, request)).toBe(true);
    expect(matchesSearchRequest(request, { ...request, durationMinutes: 60 })).toBe(false);
    expect(matchesSearchRequest(request, { ...request, hubId: "hub-b" })).toBe(false);
    expect(matchesSearchRequest(request, { ...request, type: "CARGO_BIKE" })).toBe(false);
    expect(matchesSearchRequest(request, { ...request, start: "2026-12-16T15:00:00Z" })).toBe(false);
    expect(matchesSearchRequest(null, request)).toBe(false);
  });
});

describe("availability battery display", () => {
  it("hides stale and missing percentages", () => {
    expect(batteryText({ identifier: "EB-1", type: "ELECTRIC_BIKE", batteryPercent: 82, batteryUnknown: true })).toBe(
      "Battery unknown",
    );
    expect(batteryText({ identifier: "EB-1", type: "ELECTRIC_BIKE", batteryPercent: null, batteryUnknown: true })).toBe(
      "Battery unknown",
    );
  });
  it("shows a fresh percentage, including zero", () => {
    expect(batteryText({ identifier: "EB-1", type: "ELECTRIC_BIKE", batteryPercent: 0, batteryUnknown: false })).toBe(
      "0% battery",
    );
  });
});
