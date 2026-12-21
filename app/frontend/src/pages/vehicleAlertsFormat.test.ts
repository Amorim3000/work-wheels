import { describe, expect, it } from "vitest";
import { alertCountText, alertTime, kindLabel } from "./vehicleAlertsFormat";
// REQ_WW-28 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

describe("vehicle alerts (WW-28 AC6)", () => {
  it("names each kind in plain words and keeps an unknown kind as it came", () => {
    expect(kindLabel("OFFLINE")).toBe("Offline");
    expect(kindLabel("BATTERY_DROP")).toBe("Battery drop");
    expect(kindLabel("MOVEMENT_WITHOUT_TRIP")).toBe("Moved without a trip");
    expect(kindLabel("SOMETHING_NEW")).toBe("SOMETHING_NEW");
  });

  it("counts alerts for the heading badge", () => {
    expect(alertCountText(0)).toBe("No alerts");
    expect(alertCountText(1)).toBe("1 alert");
    expect(alertCountText(4)).toBe("4 alerts");
  });

  it("shows only the Lisbon time today and the date otherwise", () => {
    const now = new Date("2026-12-19T15:00:00Z");
    expect(alertTime("2026-12-19T14:05:00Z", now)).toBe("14:05");
    expect(alertTime("2026-12-18T23:30:00Z", now)).toBe("18 Dec 23:30");
    expect(alertTime("nonsense", now)).toBe("n/a");
  });
});
