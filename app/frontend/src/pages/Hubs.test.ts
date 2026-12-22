import { createElement } from "react";
import { act } from "react";
import { createRoot } from "react-dom/client";
import { afterEach, describe, expect, it, vi } from "vitest";
import { HubsPanel, refusalText, warningText, type Hub } from "./Hubs";
// REQ_WW-105 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

const north: Hub = {
  id: "h1",
  organizationId: "o1",
  name: "North",
  location: "Gate 1",
  latitude: 40.6,
  longitude: -8.6,
  physicalCapacity: 10,
  ruleCapacity: 8,
  effectiveCapacity: 8,
  currentCount: 3,
  version: 0,
  warnings: [],
};
const orgs = [{ id: "o1", name: "Client A", kind: "CLIENT" }];

type Reply = { status: number; body?: unknown };
function server(...replies: Reply[]) {
  const calls: { url: string; init: RequestInit }[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string, init: RequestInit = {}) => {
      calls.push({ url, init });
      if (url === "/api/v1/csrf")
        return new Response(JSON.stringify({ headerName: "X-XSRF-TOKEN", token: "t" }), { status: 200 });
      const reply = replies.shift() ?? { status: 200, body: [] };
      return new Response(JSON.stringify(reply.body ?? {}), { status: reply.status });
    }),
  );
  return calls;
}

async function render() {
  const host = document.createElement("div");
  document.body.appendChild(host);
  await act(async () => createRoot(host).render(createElement(HubsPanel, { orgs })));
  return host;
}

async function submit(form: HTMLFormElement) {
  await act(async () => {
    form.dispatchEvent(new Event("submit", { bubbles: true, cancelable: true }));
  });
}

function type(input: HTMLInputElement, value: string) {
  const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value")!.set!;
  setter.call(input, value);
  input.dispatchEvent(new Event("input", { bubbles: true }));
}

afterEach(() => {
  vi.unstubAllGlobals();
  document.body.innerHTML = "";
});

describe("operator hub page (WW-105 FR-020)", () => {
  it("lists each hub with its occupancy against the effective capacity, the physical capacity and the rule", async () => {
    server({ status: 200, body: [north] });
    const host = await render();
    const row = host.querySelector("tbody tr")!;
    expect(row.querySelector("th")!.textContent).toBe("North");
    expect(Array.from(row.querySelectorAll("td")).map((c) => c.textContent)).toEqual([
      "Client A",
      "Gate 1",
      "3 / 8",
      "10",
      "8",
    ]);
  });

  it("shows every invalid field of a refused registration in an alert and marks the inputs", async () => {
    server(
      { status: 200, body: [] },
      {
        status: 422,
        body: {
          code: "VALIDATION_FAILED",
          fields: [
            { field: "name", message: "is required" },
            { field: "physicalCapacity", message: "must be a whole number of at least 1" },
          ],
        },
      },
    );
    const host = await render();
    await submit(host.querySelector('form[aria-label="Register a hub"]') as HTMLFormElement);
    const alert = host.querySelector('[role="alert"]')!;
    expect(alert.textContent).toContain("Name: is required");
    expect(alert.textContent).toContain("Physical capacity: must be a whole number of at least 1");
    const labels = Array.from(host.querySelectorAll("label"));
    const input = (text: string) => labels.find((l) => l.textContent?.startsWith(text))!.querySelector("input")!;
    expect(input("Name").getAttribute("aria-invalid")).toBe("true");
    expect(input("Location").getAttribute("aria-invalid")).toBeNull();
  });

  it("sends the capacity change with the version read and reports a saved change with the margin warning as status", async () => {
    const calls = server(
      { status: 200, body: [north] },
      {
        status: 200,
        body: {
          ...north,
          physicalCapacity: 12,
          version: 1,
          warnings: [{ code: "HUB_MARGIN_LOW", detail: "", sumEffectiveCapacity: 12, allocatedVehicles: 10 }],
        },
      },
      // The list is reloaded after a save and carries the new version.
      { status: 200, body: [{ ...north, physicalCapacity: 12, version: 1 }] },
    );
    const host = await render();
    const form = host.querySelector('form[aria-label="Change the capacity of North"]') as HTMLFormElement;
    await act(async () => type(form.querySelector("input")!, "12"));
    await submit(form);
    const put = calls.find((c) => c.init.method === "PUT")!;
    expect(put.url).toBe("/api/v1/hubs/h1/capacity");
    expect(JSON.parse(String(put.init.body))).toEqual({ physicalCapacity: 12, version: 0 });
    expect(host.querySelector('[role="status"]')!.textContent).toContain("HUB_MARGIN_LOW");
    expect(form.querySelector("input")!.value).toBe("12");
    expect(form.isConnected).toBe(true);
  });

  it("reports a refused capacity change as an alert with the reason", async () => {
    server({ status: 200, body: [north] }, { status: 409, body: { code: "HUB_CAPACITY_BELOW_OCCUPANCY" } });
    const host = await render();
    await submit(host.querySelector('form[aria-label="Change the capacity of North"]') as HTMLFormElement);
    expect(host.querySelector('[role="alert"]')!.textContent).toContain("HUB_CAPACITY_BELOW_OCCUPANCY");
  });

  it("says the list is unavailable when the request never reaches the server", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => Promise.reject(new TypeError("offline"))),
    );
    const host = await render();
    expect(host.querySelector('[role="alert"]')!.textContent).toContain("NETWORK_ERROR");
  });

  it("sends a capacity change once when the button is pressed twice", async () => {
    const calls = server({ status: 200, body: [north] }, { status: 200, body: { ...north, version: 1 } });
    const host = await render();
    const form = host.querySelector('form[aria-label="Change the capacity of North"]') as HTMLFormElement;
    await act(async () => {
      for (let i = 0; i < 2; i++) form.dispatchEvent(new Event("submit", { bubbles: true, cancelable: true }));
    });
    expect(calls.filter((c) => c.init.method === "PUT")).toHaveLength(1);
  });

  it("announces a request in flight without disabling the button, so keyboard focus stays", async () => {
    server({ status: 200, body: [north] });
    const host = await render();
    const form = host.querySelector('form[aria-label="Change the capacity of North"]') as HTMLFormElement;
    vi.stubGlobal("fetch", () => new Promise(() => {}));
    await act(async () => {
      form.dispatchEvent(new Event("submit", { bubbles: true, cancelable: true }));
    });
    const button = form.querySelector("button")!;
    expect(button.getAttribute("aria-disabled")).toBe("true");
    expect(button.disabled).toBe(false);
  });

  it("reloads the list after a version conflict so the next attempt uses the current version", async () => {
    const calls = server(
      { status: 200, body: [north] },
      { status: 409, body: { code: "HUB_VERSION_CONFLICT" } },
      { status: 200, body: [{ ...north, physicalCapacity: 11, version: 4 }] },
      { status: 200, body: { ...north, version: 5 } },
    );
    const host = await render();
    const form = host.querySelector('form[aria-label="Change the capacity of North"]') as HTMLFormElement;
    await submit(form);
    expect(form.querySelector('[role="alert"]')!.textContent).toContain("HUB_VERSION_CONFLICT");
    await submit(form);
    const puts = calls.filter((c) => c.init.method === "PUT");
    expect(JSON.parse(String(puts[1].init.body))).toEqual({ physicalCapacity: 11, version: 4 });
  });

  it("names every refusal code of the contract and keeps the code visible", () => {
    for (const code of [
      "HUB_NAME_TAKEN",
      "HUB_CAPACITY_BELOW_FLEET",
      "HUB_CAPACITY_BELOW_OCCUPANCY",
      "HUB_CAPACITY_BELOW_RULE",
      "HUB_VERSION_CONFLICT",
      "HUB_NOT_FOUND",
    ])
      expect(refusalText(code)).not.toContain("could not be completed");
    expect(refusalText("SOMETHING_NEW")).toContain("(SOMETHING_NEW)");
    expect(warningText(north)).toBeNull();
  });
});
