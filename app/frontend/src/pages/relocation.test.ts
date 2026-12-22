import { act, createElement } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, describe, expect, it, vi } from "vitest";
import { MyTickets } from "./MyTickets";
import { RelocationForm } from "./relocation";
// REQ_WW-33 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

let root: Root | null = null;
let host: HTMLElement;
const settle = () => act(async () => new Promise((r) => setTimeout(r, 0)));

async function render(component: () => unknown) {
  host = document.createElement("div");
  document.body.appendChild(host);
  root = createRoot(host);
  await act(async () => root!.render(createElement(component as () => null)));
  await settle();
}
afterEach(() => {
  act(() => root?.unmount());
  host.remove();
  vi.unstubAllGlobals();
});

type Route = (body: unknown) => { status: number; body: unknown };

/** Answers by "METHOD url"; records what was sent. */
function server(routes: Record<string, Route>) {
  const sent: { call: string; body: unknown }[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string, init: RequestInit = {}) => {
      if (url === "/api/v1/csrf")
        return new Response(JSON.stringify({ headerName: "X-XSRF-TOKEN", token: "t" }), { status: 200 });
      const call = `${init.method ?? "GET"} ${url}`;
      const body = init.body ? JSON.parse(String(init.body)) : undefined;
      sent.push({ call, body });
      const answer = routes[call]?.(body) ?? { status: 404, body: { code: "NOT_STUBBED" } };
      return new Response(JSON.stringify(answer.body), { status: answer.status });
    }),
  );
  return sent;
}
const ok =
  (body: unknown, status = 200): Route =>
  () => ({ status, body });

const click = async (name: string) => {
  const button = [...host.querySelectorAll("button")].find(
    (b) => (b.getAttribute("aria-label") ?? b.textContent) === name,
  );
  expect(button, `button ${name}`).toBeTruthy();
  await act(async () => button!.click());
  await settle();
};
const options = (index: number) =>
  [...host.querySelectorAll("select")[index].options].slice(1).map((o) => o.textContent);
async function choose(index: number, value: string) {
  const select = host.querySelectorAll("select")[index];
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLSelectElement.prototype, "value")!.set!.call(select, value);
    select.dispatchEvent(new Event("change", { bubbles: true }));
  });
}
async function type(value: string) {
  const area = host.querySelector("textarea")!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, "value")!.set!.call(area, value);
    area.dispatchEvent(new Event("input", { bubbles: true }));
  });
}

const vehicles = [
  { id: "v1", identifier: "WW-1", state: "AVAILABLE", organizationId: "o1", currentHubId: "north" },
  { id: "v2", identifier: "WW-2", state: "MAINTENANCE", organizationId: "o1", currentHubId: "north" },
  { id: "v3", identifier: "WW-3", state: "AVAILABLE", organizationId: "o1", currentHubId: null },
  { id: "v4", identifier: "WW-4", state: "AVAILABLE", organizationId: null, currentHubId: null },
];
const hub = (id: string, organizationId: string, name: string, currentCount: number) => ({
  id,
  organizationId,
  name,
  effectiveCapacity: 5,
  currentCount,
});
const hubs = [hub("north", "o1", "North", 1), hub("south", "o1", "South", 5), hub("b", "o2", "Elsewhere", 0)];
const route = (ticketStatus: string, currentHubName: string | null) => ({
  ticketId: "t1",
  vehicleIdentifier: "WW-1",
  originHubName: "North",
  destinationHubName: "South",
  currentHubName,
  ticketStatus,
});

describe("RelocationForm", () => {
  const Form = () => createElement(RelocationForm, { onChanged: () => {} });

  it("offers only available vehicles at a hub and destinations of their organization, and sends the route", async () => {
    const sent = server({
      "GET /api/v1/vehicles": ok(vehicles),
      "GET /api/v1/hubs": ok(hubs),
      "POST /api/v1/relocations": ok(route("OPEN", "North"), 201),
    });
    await render(Form);
    expect(options(0)).toEqual(["WW-1"]);

    await choose(0, "v1");
    expect(host.querySelector("input")!.value).toBe("North");
    expect(options(1)).toEqual(["South (5 of 5 places used)"]);
    await choose(1, "south");
    expect(host.textContent).toContain("This hub is full now.");
    await type("Too many at North");
    await act(async () => host.querySelector("form")!.requestSubmit());
    await settle();

    expect(sent.find((c) => c.call.startsWith("POST"))!.body).toEqual({
      vehicleId: "v1",
      originHubId: "north",
      destinationHubId: "south",
      priority: "P2",
      description: "Too many at North",
    });
    expect(host.querySelector('[role="status"]')!.textContent).toContain("Assign a technician");
  });

  it("says why the server refused", async () => {
    server({
      "GET /api/v1/vehicles": ok(vehicles),
      "GET /api/v1/hubs": ok(hubs),
      "POST /api/v1/relocations": ok({ code: "RELOCATION_ALREADY_OPEN" }, 409),
    });
    await render(Form);
    await choose(0, "v1");
    await choose(1, "south");
    await type("Move");
    await act(async () => host.querySelector("form")!.requestSubmit());
    await settle();

    expect(host.querySelector('[role="alert"]')!.textContent).toBe(
      "This vehicle already has a relocation open with another route.",
    );
  });
});

describe("relocation in the technician's list", () => {
  const ticket = (status: string) => ({
    id: "t1",
    vehicleIdentifier: "WW-1",
    hub: "a telemetry hub",
    locationStale: false,
    locationAgeSeconds: 1,
    kind: "RELOCATION",
    priority: "P2",
    blocking: false,
    faultCategory: "RELOCATION",
    status,
    deadline: "2026-12-14T10:00:00Z",
    timeLeftSeconds: 3600,
    version: 2,
    description: "Move it",
    faults: [],
    battery: null,
  });
  const mine = (status: string, resolveAnswer: Route) => {
    let resolved = false;
    return server({
      "GET /api/v1/technician/tickets": () => ({ status: 200, body: resolved ? [] : [ticket(status)] }),
      "GET /api/v1/technician/tickets/t1": ok(ticket(status)),
      "GET /api/v1/technician/tickets/t1/history": ok([]),
      "GET /api/v1/relocations/t1": () => ({
        status: 200,
        body: resolved ? route("RESOLVED", "South") : route("IN_PROGRESS", null),
      }),
      "PUT /api/v1/technician/tickets/t1/status": (body) => {
        const answer = resolveAnswer(body);
        resolved = answer.status === 200;
        return answer;
      },
    });
  };

  it("shows the route and fleet's location, and a full destination keeps it in progress", async () => {
    mine("IN_PROGRESS", ok({ code: "HUB_FULL" }, 409));
    await render(MyTickets);
    expect(host.textContent).toContain("North → South");
    expect(host.textContent).toContain("In transit to South");
    expect(host.textContent).not.toContain("a telemetry hub");

    await click("Details for WW-1, P2");
    await click("Complete relocation: WW-1");

    expect(host.querySelector('[role="alert"]')!.textContent).toContain("The destination hub is full.");
    expect(host.textContent).not.toContain("Relocation completed");
    expect(host.textContent).toContain("Complete relocation");
  });

  it("keeps the completed relocation readable after it leaves the list", async () => {
    mine(
      "IN_PROGRESS",
      ok({ ticket: { status: "RESOLVED", version: 3 }, vehicleRelease: "NOT_BLOCKING", vehicleActive: true }),
    );
    await render(MyTickets);
    await click("Details for WW-1, P2");
    await click("Complete relocation: WW-1");

    expect(host.querySelector('[role="status"]')!.textContent).toBe("Relocation completed. WW-1 is at South.");
    const summary = host.querySelector('[aria-label="Completed relocation"]')!;
    expect(summary.textContent).toContain("North → South");
    expect(summary.textContent).toContain("At South");
    expect(host.textContent).toContain("No tickets assigned to you");
  });

  it("keeps the panel while open and updates the card when it closes", async () => {
    let status = "ASSIGNED";
    const sent = server({
      "GET /api/v1/technician/tickets": () => ({ status: 200, body: [ticket(status)] }),
      "GET /api/v1/technician/tickets/t1": () => ({ status: 200, body: ticket(status) }),
      "GET /api/v1/technician/tickets/t1/history": ok([]),
      "GET /api/v1/relocations/t1": () => ({
        status: 200,
        body: status === "ASSIGNED" ? route("ASSIGNED", "North") : route("IN_PROGRESS", null),
      }),
      "PUT /api/v1/technician/tickets/t1/status": () => {
        status = "IN_PROGRESS";
        return { status: 200, body: { ticket: { status, version: 3 } } };
      },
    });
    await render(MyTickets);
    await click("Details for WW-1, P2");
    const panel = host.querySelector("#detail-t1")!;
    const start = [...panel.querySelectorAll("button")].find((b) => b.textContent!.startsWith("Start"))!;
    await act(async () => start.click());
    await settle();

    expect(panel.textContent).toContain("Relocation started.");
    // Reading the list now could move or drop the card under the message.
    const listReads = () => sent.filter((c) => c.call === "GET /api/v1/technician/tickets").length;
    expect(listReads()).toBe(1);

    await click("Details for WW-1, P2"); // closes the panel
    expect(host.querySelector("#detail-t1")).toBeNull();
    expect(listReads()).toBe(2);
    expect(host.textContent).toContain("In transit to South");
  });
});
