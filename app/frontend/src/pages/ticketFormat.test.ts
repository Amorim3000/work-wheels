import { describe, expect, it } from "vitest";
import { formatTimeLeft, ticketErrorMessage } from "./ticketFormat";

// WW-116 helpers behind the operator list (FR-010): the server sends timeLeftSeconds; the screen only formats it.
describe("formatTimeLeft", () => {
  it("shows hours and minutes while time remains", () => {
    expect(formatTimeLeft(4 * 3600)).toBe("4 h 0 min");
    expect(formatTimeLeft(3 * 3600 + 59 * 60)).toBe("3 h 59 min");
    expect(formatTimeLeft(18 * 3600)).toBe("18 h 0 min");
  });

  it("drops the hours below one hour", () => {
    expect(formatTimeLeft(59 * 60)).toBe("59 min");
    expect(formatTimeLeft(60)).toBe("1 min");
  });

  it("says less than a minute instead of showing 0 min", () => {
    expect(formatTimeLeft(59)).toBe("less than 1 min");
    expect(formatTimeLeft(0)).toBe("less than 1 min");
  });

  it("states an overdue ticket as overdue, never as a negative time", () => {
    expect(formatTimeLeft(-5 * 60)).toBe("Overdue by 5 min");
    expect(formatTimeLeft(-(2 * 3600 + 10 * 60))).toBe("Overdue by 2 h 10 min");
    expect(formatTimeLeft(-30)).toBe("Overdue by less than 1 min");
  });

  it("does not show seconds or fractions", () => {
    expect(formatTimeLeft(3600 + 59)).toBe("1 h 0 min");
  });
});

describe("ticketErrorMessage", () => {
  it.each([
    ["VEHICLE_RETIRED", /retired/i],
    ["VEHICLE_NOT_FOUND", /vehicle/i],
    ["NOT_A_TECHNICIAN", /technician/i],
    ["TICKET_VERSION_CONFLICT", /changed|refresh|reload/i],
    ["TICKET_NOT_ASSIGNABLE", /in progress|resolved|cannot/i],
    ["TICKET_NOT_FOUND", /not found|no longer/i],
  ])("explains %s in plain language", (code, pattern) => {
    const message = ticketErrorMessage(code);
    expect(message).toMatch(pattern);
    expect(message).not.toContain(code);
  });

  it("falls back to a generic message for an unknown code and never leaks the raw code", () => {
    expect(ticketErrorMessage("SOMETHING_NEW")).toBe("The request could not be completed. Try again.");
    expect(ticketErrorMessage(undefined)).toBe("The request could not be completed. Try again.");
  });
});
