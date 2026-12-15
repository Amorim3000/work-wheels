import { describe, expect, it } from "vitest";
import { batteryText } from "./Availability";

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
