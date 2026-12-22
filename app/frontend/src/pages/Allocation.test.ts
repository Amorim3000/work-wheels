import { act, createElement } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, describe, expect, it, vi } from "vitest";
import { AllocationPanel } from "./Allocation";
// REQ_WW-13 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

const orgs = [
  { id: "o1", name: "Acme", kind: "CLIENT" },
  { id: "o2", name: "Beta", kind: "CLIENT" },
  { id: "op", name: "Work Wheels", kind: "OPERATOR" },
];
// The server's answer for what is eligible now; the list above cannot show tickets.
const eligible = 1;
const vehicle = (id: string, organizationId: string | null, state = "AVAILABLE") => ({ id, organizationId, state });
const fleet = [vehicle("v1", "o1"), vehicle("v2", null), vehicle("v3", null), vehicle("v4", null, "MAINTENANCE")];
const hubs = { o1: [{ effectiveCapacity: 8 }, { effectiveCapacity: 2 }], o2: [] };

type Reply = { status: number; body?: unknown } | "offline";
interface Call {
  url: string;
  method: string;
  body?: unknown;
}

/** GETs are answered from the fixtures; each POST takes the next reply, after `gate` when one is given. */
function server(
  replies: Reply[],
  options: { gate?: Promise<void>; holdHubsOf?: [string, Promise<void>]; poolFails?: boolean[] } = {},
) {
  const calls: Call[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string, init: RequestInit = {}) => {
      const method = init.method ?? "GET";
      if (url === "/api/v1/csrf")
        return new Response(JSON.stringify({ headerName: "X-XSRF-TOKEN", token: "t" }), { status: 200 });
      calls.push({ url, method, body: init.body ? JSON.parse(String(init.body)) : undefined });
      if (method === "GET") {
        if (url === "/api/v1/vehicles") return new Response(JSON.stringify(fleet), { status: 200 });
        if (url === "/api/v1/vehicle-pool") {
          if (options.poolFails?.shift()) return new Response(JSON.stringify({ code: "INTERNAL" }), { status: 500 });
          return new Response(JSON.stringify({ availableVehicles: eligible }), { status: 200 });
        }
        const organization = url.split("=")[1] as "o1" | "o2";
        if (options.holdHubsOf?.[0] === organization) await options.holdHubsOf[1];
        return new Response(JSON.stringify(hubs[organization]), { status: 200 });
      }
      await options.gate;
      const reply = replies.shift()!;
      if (reply === "offline") throw new TypeError("Failed to fetch");
      return new Response(JSON.stringify(reply.body ?? {}), { status: reply.status });
    }),
  );
  return calls;
}

let root: Root | null = null;
let host: HTMLElement;
const settle = () => act(async () => new Promise((r) => setTimeout(r, 0)));

async function render(selected: string, extra: Record<string, unknown> = {}) {
  host = document.createElement("div");
  document.body.appendChild(host);
  root = createRoot(host);
  const props = { orgs, selected, onSelect: () => {}, onInvite: () => {}, onHubs: () => {}, ...extra };
  await act(async () => root!.render(createElement(AllocationPanel, props)));
  await settle();
  return (next: string) => act(async () => root!.render(createElement(AllocationPanel, { ...props, selected: next })));
}

async function allocate(count: string) {
  const input = host.querySelector<HTMLInputElement>("input")!;
  const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value")!.set!;
  await act(async () => {
    setter.call(input, count);
    input.dispatchEvent(new Event("input", { bubbles: true }));
  });
  await act(async () => host.querySelector("form")!.requestSubmit());
  await settle();
}

const facts = () =>
  Object.fromEntries(
    [...host.querySelectorAll("dl > div")].map((d) => [
      d.querySelector("dt")!.textContent,
      d.querySelector("dd")!.textContent,
    ]),
  );
const alertText = () => host.querySelector('[role="alert"]')?.textContent;
const posts = (calls: Call[]) => calls.filter((c) => c.method === "POST");

afterEach(() => {
  act(() => root?.unmount());
  root = null;
  document.body.innerHTML = "";
  vi.unstubAllGlobals();
});

describe("vehicle allocation (WW-13)", () => {
  it("shows what the decision rests on and offers client organizations only", async () => {
    server([]);
    await render("o1");
    expect(facts()).toEqual({
      "Allocated vehicles": "1",
      "Hub places": "10 in 2 hubs",
      "Available to allocate": "1",
    });
    expect([...host.querySelectorAll("option")].map((o) => o.textContent)).toEqual(["Select…", "Acme", "Beta"]);
  });

  it("sends the count with the number it showed, reports the result and reads the figures again", async () => {
    const calls = server([
      {
        status: 200,
        body: { allocatedCount: 2, allocatedVehiclesTotal: 3, warnings: [] },
      },
    ]);
    await render("o1");
    await allocate("2");
    expect(posts(calls)).toEqual([
      {
        url: "/api/v1/organizations/o1/vehicle-allocations",
        method: "POST",
        body: { vehicleCount: 2, expectedAllocatedCount: 1 },
      },
    ]);
    expect(host.querySelector('[role="status"]')!.textContent).toBe("2 vehicles allocated to Acme, which now has 3.");
    expect(calls.filter((c) => c.url === "/api/v1/vehicles")).toHaveLength(2);
  });

  it("shows the margin warning of a saved allocation", async () => {
    server([
      {
        status: 200,
        body: {
          allocatedCount: 8,
          allocatedVehiclesTotal: 9,
          warnings: [{ code: "HUB_MARGIN_LOW", sumEffectiveCapacity: 10, allocatedVehicles: 9 }],
        },
      },
    ]);
    await render("o1");
    await allocate("8");
    expect(host.querySelector('[role="status"]')!.textContent).toContain(
      "(HUB_MARGIN_LOW): 10 places for 9 allocated vehicles",
    );
  });

  it.each([
    [
      { status: 409, body: { code: "INSUFFICIENT_VEHICLES", available: 2 } },
      "Nothing was allocated: only 2 vehicles can be allocated. (INSUFFICIENT_VEHICLES)",
    ],
    [
      {
        status: 409,
        body: { code: "HUB_CAPACITY_BELOW_FLEET", sumEffectiveCapacity: 10, allocatedVehicles: 1, requested: 30 },
      },
      "Nothing was allocated: Acme's hubs have 10 places and it already has 1 vehicles. (HUB_CAPACITY_BELOW_FLEET)",
    ],
    [
      { status: 409, body: { code: "ALLOCATION_CHANGED", allocatedVehicles: 4 } },
      "Nothing was allocated: Acme now has 4 allocated vehicles. Check the figures and submit again. (ALLOCATION_CHANGED)",
    ],
    [
      { status: 422, body: { code: "VALIDATION_FAILED", fields: [] } },
      "Enter a whole number from 1 to 1000. (VALIDATION_FAILED)",
    ],
    ["offline" as const, "The outcome is unknown. Check the allocated vehicles before trying again. (NETWORK_ERROR)"],
  ])("explains a refusal and reads the figures again %#", async (reply, text) => {
    const calls = server([reply]);
    await render("o1");
    await allocate("30");
    expect(alertText()).toBe(text);
    expect(calls.filter((c) => c.url === "/api/v1/vehicles")).toHaveLength(2);
  });

  it("sends one request while one is in flight and holds the caller's navigation", async () => {
    let answer!: () => void;
    const gate = new Promise<void>((resolve) => (answer = resolve));
    const saving = vi.fn();
    const calls = server([{ status: 200, body: { allocatedCount: 1, allocatedVehiclesTotal: 2, warnings: [] } }], {
      gate,
    });
    await render("o1", { onSavingChange: saving });
    await allocate("1");
    await act(async () => host.querySelector("form")!.requestSubmit());
    expect(host.querySelector<HTMLButtonElement>("form button")!.disabled).toBe(true);
    expect(posts(calls)).toHaveLength(1);
    expect(saving).toHaveBeenLastCalledWith(true);
    await act(async () => answer());
    await settle();
    expect(saving).toHaveBeenLastCalledWith(false);
  });

  it("never shows or sends the figures of the organization that was selected before", async () => {
    let answer!: () => void;
    const held = new Promise<void>((resolve) => (answer = resolve));
    server([], { holdHubsOf: ["o1", held] });
    const select = await render("o1");
    await select("o2");
    await settle();
    await act(async () => answer());
    await settle();
    expect(facts()["Hub places"]).toBe("0 in 0 hubs");
    expect(facts()["Allocated vehicles"]).toBe("0");
  });

  it("shows the new selection's figures when it changed while an allocation was in flight", async () => {
    let answer!: () => void;
    const gate = new Promise<void>((resolve) => (answer = resolve));
    server([{ status: 200, body: { allocatedCount: 1, allocatedVehiclesTotal: 2, warnings: [] } }], { gate });
    const select = await render("o1");
    await allocate("1");
    // The create form of the same section selects the organization it creates.
    await select("o2");
    await settle();
    await act(async () => answer());
    await settle();
    expect(facts()["Hub places"]).toBe("0 in 0 hubs");
    expect(host.querySelector<HTMLButtonElement>("form button")!.disabled).toBe(false);
  });

  it("offers to read the figures again when they could not be read", async () => {
    server([], { poolFails: [true, false] });
    await render("o1");
    expect(alertText()).toContain("The figures are unavailable (INTERNAL).");
    expect(host.querySelector<HTMLButtonElement>("form button[type=submit], form button:not([type])")!.disabled).toBe(
      true,
    );
    const retry = [...host.querySelectorAll("button")].find((b) => b.textContent === "Read again")!;
    await act(async () => retry.click());
    await settle();
    expect(facts()["Available to allocate"]).toBe("1");
    expect(alertText()).toBeUndefined();
  });

  it("offers the next steps for the selected organization", async () => {
    server([]);
    const onInvite = vi.fn();
    const onHubs = vi.fn();
    await render("o2", { onInvite, onHubs });
    const button = (text: string) => [...host.querySelectorAll("button")].find((b) => b.textContent === text)!;
    await act(async () => button("Register its hubs").click());
    await act(async () => button("Invite a Client Manager").click());
    expect(onHubs).toHaveBeenCalledWith("o2");
    expect(onInvite).toHaveBeenCalledWith("o2");
  });
});
