import { act, createElement } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { NavContext } from "../nav";
import { EmployeeArea } from "./EmployeeArea";
// REQ_WW-88 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

// BR13, PO decision Q88-9: overtime reminders are in-app every 15 minutes, whichever page of the area is open.
const NOW = Date.parse("2026-12-21T12:00:00Z");
const MINUTE = 60_000;
const returnBy = NOW - MINUTE;
const iso = (ms: number) => new Date(ms).toISOString();
let reminderAt: number;
let overdue: boolean;
let root: Root;
let host: HTMLElement;

beforeEach(() => {
  vi.useFakeTimers({ now: NOW });
  sessionStorage.clear();
  reminderAt = returnBy;
  overdue = false;
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string) => {
      const json = (body: unknown) => new Response(JSON.stringify(body), { status: 200 });
      const trip = { id: "t1", status: overdue ? "OVERDUE" : "IN_PROGRESS", vehicleIdentifier: "bike-001" };
      if (url === "/api/v1/trips/active")
        return json({
          ...trip,
          bookingId: "b1",
          plannedEnd: iso(returnBy - 10 * MINUTE),
          returnBy: iso(returnBy),
          warnings: [{ code: "OVERTIME_RUNNING", at: iso(reminderAt), returnBy: iso(returnBy) }],
        });
      if (url === "/api/v1/me/mobility")
        return json({
          activeTrip: { ...trip, startHubName: "Campus", actualStart: iso(NOW - 60 * MINUTE), latestWarning: null },
          upcoming: [],
          history: { items: [], nextCursor: null },
        });
      if (url === "/api/v1/bookings") return json({ items: [] });
      return json([]);
    }),
  );
  host = document.createElement("div");
  document.body.appendChild(host);
  root = createRoot(host);
});

afterEach(async () => {
  await act(async () => root.unmount());
  host.remove();
  vi.unstubAllGlobals();
  vi.useRealTimers();
});

const show = (path: string) =>
  act(async () => {
    root.render(createElement(NavContext.Provider, { value: { path, go: () => {} } }, createElement(EmployeeArea)));
    await vi.advanceTimersByTimeAsync(0);
  });
const pass = (ms: number) => act(async () => void (await vi.advanceTimersByTimeAsync(ms)));
const reminders = () => [...host.querySelectorAll(".overtime-reminder")];
const dismissIt = () => act(async () => reminders()[0].querySelector("button")!.click());

describe("overtime reminders across the employee's pages", () => {
  it.each(["", "/book", "/trips", "/history", "/report"])("shows one reminder on /app/employee%s", async (page) => {
    await show(`/app/employee${page}`);
    expect(reminders()).toHaveLength(1);
    expect(reminders()[0].getAttribute("role")).toBe("alert");
    expect(reminders()[0].textContent).toContain("Overtime has started");
  });

  it("keeps a dismissed reminder dismissed on another page, and shows the next one there", async () => {
    await show("/app/employee/trips");
    await dismissIt();
    await show("/app/employee/book");
    expect(reminders()).toHaveLength(0);

    reminderAt = returnBy + 15 * MINUTE;
    await pass(15 * MINUTE);
    expect(reminders()).toHaveLength(1);
    expect(reminders()[0].textContent).toContain("15 minutes ago");
  });

  it("turns the open Overview overdue without a reload", async () => {
    await show("/app/employee");
    expect(host.textContent).not.toContain("Your return is overdue");
    overdue = true;
    await pass(31_000);
    expect(host.textContent).toContain("Your return is overdue");
  });
});
