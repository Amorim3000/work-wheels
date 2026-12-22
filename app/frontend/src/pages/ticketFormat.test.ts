import { describe, expect, it } from "vitest";
import {
  assigneeLabel,
  blockingDefault,
  batteryReading,
  categoryLabel,
  formatDeadline,
  formatAge,
  formatTimeLeft,
  groupByHub,
  historyLine,
  nextAction,
  releaseMessage,
  locationLabel,
  openOutcomeMessage,
  reloadsListAfter,
  rowName,
  selectableVehicles,
  technicianLabel,
  ticketErrorMessage,
} from "./ticketFormat";
// REQ_WW-34 REQ_WW-35 REQ_WW-116 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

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
    ["VEHICLE_BUSY", /saved.*repeat|repeat.*saved/i],
    ["TICKET_CONFLICT", /changed|try again|retry/i],
  ])("explains %s in plain language", (code, pattern) => {
    const message = ticketErrorMessage(code);
    expect(message).toMatch(pattern);
    expect(message).not.toContain(code);
  });

  // Review L3: on the technician's screen the ticket reloads in place (there is no list to reload), and a VEHICLE_BUSY
  // during a status change rolls the whole change back, so nothing was saved.
  it("words a technician's conflict without sending them to a list, and a busy vehicle as nothing saved", () => {
    const conflict = ticketErrorMessage("TICKET_VERSION_CONFLICT", "technician");
    expect(conflict).toMatch(/Someone else changed this ticket/);
    expect(conflict).not.toMatch(/list/i);
    const busy = ticketErrorMessage("VEHICLE_BUSY", "technician");
    expect(busy).toMatch(/not saved|nothing was saved/i);
    expect(busy).not.toMatch(/ticket was saved/i);
    expect(busy).toMatch(/try again/i);
  });

  it("keeps the operator wording when no audience is given, and falls back to it for other codes", () => {
    expect(ticketErrorMessage("VEHICLE_BUSY")).toMatch(/saved.*repeat/i);
    expect(ticketErrorMessage("TICKET_NOT_FOUND", "technician")).toBe(ticketErrorMessage("TICKET_NOT_FOUND"));
  });

  it("falls back to a generic message for an unknown code and never leaks the raw code", () => {
    expect(ticketErrorMessage("SOMETHING_NEW")).toBe("The request could not be completed. Try again.");
    expect(ticketErrorMessage(undefined)).toBe("The request could not be completed. Try again.");
  });
});

describe("categoryLabel", () => {
  it("words the catalogue keys the way the form shows them", () => {
    expect(categoryLabel("BRAKES")).toBe("Brakes");
    expect(categoryLabel("COSMETIC_BODY")).toBe("Cosmetic: paint or body");
    expect(categoryLabel("COSMETIC_SADDLE")).toBe("Cosmetic: saddle, grip or accessories");
    expect(categoryLabel("UNKNOWN")).toBe("Unknown");
  });

  it("makes a readable label for a key the screen has never heard of, so a new catalogue entry still shows up", () => {
    expect(categoryLabel("WHEEL_BEARING")).toBe("Wheel bearing");
  });
});

describe("technicianLabel", () => {
  it("shows the name with the department, and the subject only when there is no name", () => {
    expect(technicianLabel({ subject: "s-1", name: "Carlos Mendes", department: "Field Service" })).toBe(
      "Carlos Mendes (Field Service)",
    );
    expect(technicianLabel({ subject: "s-1", name: "Carlos Mendes", department: null })).toBe("Carlos Mendes");
    expect(technicianLabel({ subject: "s-1", name: null, department: "Field Service" })).toBe("Field Service: s-1");
    expect(technicianLabel({ subject: "s-1", name: null, department: null })).toBe("s-1");
  });
});

describe("openOutcomeMessage", () => {
  it("says what the server did, from its outcome and not from the list on screen", () => {
    expect(openOutcomeMessage("CREATED")).toMatch(/opened/i);
    expect(openOutcomeMessage("EXISTING")).toMatch(/already has an open ticket/i);
    expect(openOutcomeMessage("ESCALATED")).toMatch(/raised/i);
  });

  it("treats a missing or new outcome as an opened ticket without claiming a duplicate", () => {
    expect(openOutcomeMessage(undefined)).toBe("Ticket opened.");
    expect(openOutcomeMessage("SOMETHING_NEW")).toBe("Ticket opened.");
  });
});

describe("assigneeLabel", () => {
  const technicians = [{ subject: "uuid-1", name: "Carlos Mendes", department: "Field Service" }];

  it("shows the technician's name for a known subject, so the list does not show a bare identifier", () => {
    expect(assigneeLabel("uuid-1", technicians)).toBe("Carlos Mendes (Field Service)");
  });

  it("falls back to the subject when the technician is not in the loaded list", () => {
    expect(assigneeLabel("uuid-9", technicians)).toBe("uuid-9");
    expect(assigneeLabel("uuid-1", [])).toBe("uuid-1");
  });
});

describe("formatDeadline", () => {
  it("shows the date and the time of the deadline", () => {
    const text = formatDeadline("2026-12-07T09:30:00Z");
    expect(text).toMatch(/2026/);
    expect(text).toMatch(/\d{2}:\d{2}/);
  });

  it("does not show an invalid date as a date", () => {
    expect(formatDeadline("not a date")).toBe("n/a");
  });
});

describe("selectableVehicles", () => {
  it("never offers a retired vehicle, because the API refuses a ticket for it", () => {
    const vehicles = [
      { id: "1", identifier: "A", state: "AVAILABLE" },
      { id: "2", identifier: "B", state: "RETIRED" },
      { id: "3", identifier: "C", state: "MAINTENANCE" },
    ];
    expect(selectableVehicles(vehicles).map((v) => v.identifier)).toEqual(["A", "C"]);
  });
});

describe("rowName", () => {
  it("tells two tickets of the same vehicle apart by their fault category", () => {
    expect(rowName("BIKE-1", "REPAIR", "BRAKES")).toBe("BIKE-1, Brakes");
    expect(rowName("BIKE-1", "REPAIR", "MOTOR")).toBe("BIKE-1, Motor");
  });

  it("uses the kind for a relocation or a recovery, whose category is the kind itself", () => {
    expect(rowName("BIKE-1", "RELOCATION", "RELOCATION")).toBe("BIKE-1, Relocation");
  });
});

describe("blockingDefault", () => {
  const categories = [
    { category: "BRAKES", blocking: true },
    { category: "COSMETIC_BODY", blocking: false },
    { category: "UNKNOWN", blocking: true },
  ];

  it("pre-checks Blocking for a category that blocks the vehicle, so a brakes or unknown fault is not left rentable by default", () => {
    expect(blockingDefault("REPAIR", "BRAKES", categories)).toBe(true);
    expect(blockingDefault("REPAIR", "UNKNOWN", categories)).toBe(true);
  });

  it("leaves Blocking unchecked for a cosmetic category and for a relocation or a recovery", () => {
    expect(blockingDefault("REPAIR", "COSMETIC_BODY", categories)).toBe(false);
    expect(blockingDefault("RELOCATION", "RELOCATION", categories)).toBe(false);
  });

  it("fails safe: a category the screen does not know blocks", () => {
    expect(blockingDefault("REPAIR", "WHEEL_BEARING", categories)).toBe(true);
    expect(blockingDefault("REPAIR", "", [])).toBe(false);
  });
});

describe("reloadsListAfter", () => {
  it("reloads the list after an error that means the row on screen is out of date or the ticket is saved", () => {
    for (const code of ["TICKET_VERSION_CONFLICT", "TICKET_NOT_ASSIGNABLE", "TICKET_NOT_FOUND", "VEHICLE_BUSY"])
      expect(reloadsListAfter(code)).toBe(true);
  });

  it("does not reload for an input error or an unknown code", () => {
    expect(reloadsListAfter("VALIDATION_FAILED")).toBe(false);
    expect(reloadsListAfter(undefined)).toBe(false);
  });
});

// WW-34: the technician's list and detail. The server orders; the screen only groups, labels and words freshness (BR5).
describe("formatAge", () => {
  it("words the age of a reading in seconds, minutes, hours and days", () => {
    expect(formatAge(0)).toBe("just now");
    expect(formatAge(12)).toBe("12 s ago");
    expect(formatAge(59)).toBe("59 s ago");
    expect(formatAge(60)).toBe("1 min ago");
    expect(formatAge(12 * 60 + 30)).toBe("12 min ago");
    expect(formatAge(3600)).toBe("1 h ago");
    expect(formatAge(5 * 3600 + 20 * 60)).toBe("5 h 20 min ago");
    expect(formatAge(2 * 86400 + 3600)).toBe("2 days ago");
  });

  it("never shows a negative age (a clock skew reads as just now)", () => {
    expect(formatAge(-5)).toBe("just now");
  });
});

describe("batteryReading", () => {
  it("says unknown when the vehicle never reported", () => {
    expect(batteryReading(null)).toEqual({ text: "Battery unknown", stale: false });
  });

  it("shows a fresh reading with its age and no warning", () => {
    expect(batteryReading({ percent: 58, observedAt: "2026-12-07T09:00:00Z", ageSeconds: 12, stale: false })).toEqual({
      text: "58% (12 s ago)",
      stale: false,
    });
  });

  it("shows a stale battery as unknown and keeps the last value with its age for diagnosis (BR5)", () => {
    expect(batteryReading({ percent: 31, observedAt: "2026-12-07T08:48:00Z", ageSeconds: 720, stale: true })).toEqual({
      text: "Battery unknown (last reading 31%, 12 min ago)",
      stale: true,
    });
  });
});

describe("locationLabel", () => {
  it("names the hub of a fresh reading", () => {
    expect(locationLabel("HUB-AVEIRO", false, 12)).toBe("HUB-AVEIRO");
  });

  it("says unknown for a vehicle that never reported", () => {
    expect(locationLabel(null, false, null)).toBe("Unknown location");
    expect(locationLabel("", false, null)).toBe("Unknown location");
  });

  it("shows a stale location as unknown, with where and when it was last seen (BR5)", () => {
    expect(locationLabel("HUB-PORTO", true, 3 * 86400)).toBe("Unknown location (last seen at HUB-PORTO, 3 days ago)");
    expect(locationLabel("HUB-PORTO", true, 720)).toBe("Unknown location (last seen at HUB-PORTO, 12 min ago)");
  });
});

describe("groupByHub", () => {
  const t = (id: string, hub: string | null, locationStale = false) => ({ id, hub, locationStale });

  it("groups by hub, keeps the server order inside a group and orders groups by their most urgent ticket", () => {
    const groups = groupByHub([t("1", "B"), t("2", "A"), t("3", "B"), t("4", "A"), t("5", null)]);
    expect(groups.map((g) => g.hub)).toEqual(["B", "A", null]);
    expect(groups[0].tickets.map((x) => x.id)).toEqual(["1", "3"]);
    expect(groups[1].tickets.map((x) => x.id)).toEqual(["2", "4"]);
    expect(groups[2].tickets.map((x) => x.id)).toEqual(["5"]);
  });

  it("puts the tickets of unknown hub together in one group", () => {
    const groups = groupByHub([t("1", null), t("2", ""), t("3", "A")]);
    expect(groups.map((g) => g.hub)).toEqual([null, "A"]);
    expect(groups[0].tickets.map((x) => x.id)).toEqual(["1", "2"]);
  });

  it("lists a ticket whose hub is only a stale reading under the unknown location, not under the old hub", () => {
    const groups = groupByHub([t("1", "A"), t("2", "B", true), t("3", null)]);
    expect(groups.map((g) => g.hub)).toEqual(["A", null]);
    expect(groups[1].tickets.map((x) => x.id)).toEqual(["2", "3"]);
  });

  it("returns nothing for an empty list", () => {
    expect(groupByHub([])).toEqual([]);
  });
});

// WW-35: starting and resolving tickets, and the history.
describe("nextAction", () => {
  it("offers Start work for an assigned ticket and Resolve for one in progress", () => {
    expect(nextAction("ASSIGNED")).toEqual({ status: "IN_PROGRESS", label: "Start work" });
    expect(nextAction("IN_PROGRESS")).toEqual({ status: "RESOLVED", label: "Resolve" });
  });

  it("offers nothing for an open, resolved or unknown status", () => {
    for (const status of ["OPEN", "RESOLVED", "", "SOMETHING"]) expect(nextAction(status)).toBeNull();
  });
});

describe("releaseMessage", () => {
  it("says the vehicle is available again, and when it is inactive that it is not offered", () => {
    expect(releaseMessage("RELEASED", true)).toBe("Ticket resolved. The vehicle is available again.");
    expect(releaseMessage("RELEASED", false)).toContain("inactive, so it is not offered");
  });

  it("says why the vehicle stays in maintenance", () => {
    expect(releaseMessage("KEPT_BY_TICKET", true)).toContain("another blocking ticket");
    expect(releaseMessage("KEPT_BY_FAULT", true)).toContain("blocking fault");
    expect(releaseMessage("KEPT_AWAITING_READING", true)).toContain("fresh reading");
    expect(releaseMessage("NOT_IN_MAINTENANCE", true)).toContain("state is unchanged");
  });

  it("says when the resolution is saved but the vehicle's state could not be confirmed (review M2)", () => {
    const message = releaseMessage("RELEASE_UNCERTAIN", true);
    expect(message).toMatch(/^Ticket resolved\./);
    expect(message).toMatch(/could not be confirmed/);
    expect(message).not.toContain("RELEASE_UNCERTAIN");
  });

  it("never claims a release it was not told about", () => {
    for (const r of ["NOT_BLOCKING", null, undefined, "NEW_VALUE"])
      expect(releaseMessage(r, true)).toBe("Ticket resolved.");
  });
});

describe("historyLine", () => {
  const base = {
    version: 0,
    fromStatus: null,
    toStatus: "OPEN",
    occurredAt: "2026-12-07T09:00:00Z",
    actor: "ines.duarte",
    actorName: null,
    assignee: null,
    assigneeName: null,
    priority: "P2",
    blocking: true,
  };

  it("names the user by display name, else by subject", () => {
    expect(historyLine({ ...base, type: "OPENED" })).toBe("Opened by ines.duarte");
    expect(historyLine({ ...base, type: "IN_PROGRESS", actor: "carlos.mendes", actorName: "Carlos Mendes" })).toBe(
      "Work started by Carlos Mendes",
    );
    expect(historyLine({ ...base, type: "RESOLVED", actor: "carlos.mendes" })).toBe("Resolved by carlos.mendes");
  });

  it("says to whom a ticket was assigned and what an escalation raised", () => {
    expect(historyLine({ ...base, type: "ASSIGNED", assignee: "carlos.mendes", assigneeName: "Carlos Mendes" })).toBe(
      "Assigned to Carlos Mendes by ines.duarte",
    );
    expect(historyLine({ ...base, type: "ESCALATED", priority: "P1", blocking: true })).toBe(
      "Raised to P1, blocking by ines.duarte",
    );
    expect(historyLine({ ...base, type: "ESCALATED", priority: "P1", blocking: false })).toBe(
      "Raised to P1 by ines.duarte",
    );
  });
});

describe("WW-35 error codes", () => {
  it("explains an invalid transition and reloads after it", () => {
    expect(ticketErrorMessage("TICKET_TRANSITION_INVALID")).toContain("current status");
    expect(reloadsListAfter("TICKET_TRANSITION_INVALID")).toBe(true);
  });
});
