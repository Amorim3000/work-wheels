import { describe, expect, it } from "vitest";
import { lastMonth } from "./MyMobility";

const now = Date.parse("2026-12-21T12:00:00Z");
const trip = (iso: string) => ({ actualStart: iso });

describe("trips in the last 30 days", () => {
  it("counts only the trips inside the window", () => {
    expect(lastMonth([trip("2026-12-20T09:00:00Z"), trip("2026-11-01T09:00:00Z")], null, now)).toBe("1");
    expect(lastMonth([trip("2026-12-20T09:00:00Z"), trip("2026-11-20T09:00:00Z")], "c", now)).toBe("1");
  });

  it("says it is a lower bound when every loaded trip is recent and more pages exist", () => {
    expect(lastMonth([trip("2026-12-20T09:00:00Z"), trip("2026-12-19T09:00:00Z")], "next", now)).toBe("2+");
    expect(lastMonth([], null, now)).toBe("0");
  });
});
