import { describe, expect, it } from "vitest";
import { batteryText, bookingStart } from "./Availability";

describe("availability booking handover", () => {
  it("preserves the now token so booking does not receive a past resolved instant", () => {
    expect(bookingStart("now", "2026-12-15T12:00:00Z")).toBe("now");
    expect(bookingStart("2026-12-16T12:00:00Z", "2026-12-16T12:00:00Z")).toBe("2026-12-16T12:00:00Z");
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
