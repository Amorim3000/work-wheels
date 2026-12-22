import { act, createElement } from "react";
import { createRoot } from "react-dom/client";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { Hub } from "./Hubs";
import { RulesOfUsePanel, refusalText, type Overview } from "./RulesOfUse";
// REQ_WW-23 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

const overview: Overview = {
  organizationId: "o1",
  rules: {
    organizationId: "o1",
    maxDurationMinutes: 120,
    minBatteryPercent: 20,
    turnaroundMinutes: 10,
    noShowMinutes: 15,
    depositAmountCents: 1000,
    depositCurrency: "EUR",
    version: 3,
  },
  departments: [
    {
      id: "d1",
      name: "General",
      isDefault: true,
      quota: { departmentId: "d1", configuredQuota: 12, allocatedVehicles: 10, effectiveQuota: 10 },
      vehicleTypes: { departmentId: "d1", restricted: ["CAR"], allowed: ["BIKE", "SCOOTER"] },
    },
  ],
};
const north: Hub = {
  id: "h1",
  organizationId: "o1",
  name: "North",
  location: "Gate 1",
  latitude: 40.6,
  longitude: -8.6,
  physicalCapacity: 10,
  ruleCapacity: null,
  effectiveCapacity: 10,
  currentCount: 3,
  version: 0,
  warnings: [],
};

type Reply = { status: number; body?: unknown };
/** Answers GETs from the fixtures and each write with the next reply in order. */
function server(...writes: Reply[]) {
  const calls: { url: string; init: RequestInit }[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string, init: RequestInit = {}) => {
      calls.push({ url, init });
      const json = (status: number, body: unknown) => new Response(JSON.stringify(body), { status });
      if (url === "/api/v1/csrf") return json(200, { headerName: "X-XSRF-TOKEN", token: "t" });
      if (url === "/api/v1/rules-of-use") return json(200, overview);
      if (url === "/api/v1/hubs") return json(200, [north]);
      const reply = writes.shift() ?? { status: 500, body: {} };
      return json(reply.status, reply.body ?? {});
    }),
  );
  return calls;
}

async function render() {
  const host = document.createElement("div");
  document.body.appendChild(host);
  await act(async () => createRoot(host).render(createElement(RulesOfUsePanel)));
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

const form = (host: HTMLElement, label: string) => host.querySelector(`form[aria-label="${label}"]`) as HTMLFormElement;

afterEach(() => {
  vi.unstubAllGlobals();
  document.body.innerHTML = "";
});

describe("client manager rules of use page (WW-23)", () => {
  it("shows configured and effective quota apart, with the allocated vehicles that cap it", async () => {
    server();
    const host = await render();
    const row = host.querySelector("tbody tr")!;
    expect(row.querySelector("th")!.textContent).toBe("General (default)");
    expect(Array.from(row.querySelectorAll("td")).map((c) => c.textContent)).toEqual(["12", "10", "bike, scooter"]);
    expect(host.textContent).toContain("10 allocated vehicles");
    expect(host.textContent).toContain("10.00 EUR");
  });

  it("sends the rules with the version read and keeps the saved version for the next change", async () => {
    const calls = server(
      { status: 200, body: { ...overview.rules, maxDurationMinutes: 90, version: 4 } },
      { status: 200, body: { ...overview.rules, maxDurationMinutes: 60, version: 5 } },
    );
    const host = await render();
    const rules = form(host, "Rules of use");
    await act(async () => type(rules.querySelector("input")!, "90"));
    await submit(rules);
    await act(async () => type(rules.querySelector("input")!, "60"));
    await submit(rules);
    const puts = calls.filter((c) => c.init.method === "PUT").map((c) => JSON.parse(String(c.init.body)));
    expect(puts[0]).toEqual({
      maxDurationMinutes: 90,
      minBatteryPercent: 20,
      turnaroundMinutes: 10,
      noShowMinutes: 15,
      version: 3,
    });
    expect(puts[1].version).toBe(4);
    expect(rules.querySelector('[role="status"]')!.textContent).toContain("version 5");
  });

  it("marks every invalid rule field and names it", async () => {
    server({
      status: 422,
      body: {
        code: "VALIDATION_FAILED",
        fields: [
          { field: "minBatteryPercent", message: "must be between 0 and 100" },
          { field: "noShowMinutes", message: "must be at least 1" },
        ],
      },
    });
    const host = await render();
    const rules = form(host, "Rules of use");
    await submit(rules);
    const alert = rules.querySelector('[role="alert"]')!;
    expect(alert.textContent).toContain("Minimum battery: must be between 0 and 100");
    expect(alert.textContent).toContain("No-show tolerance: must be at least 1");
    const inputs = rules.querySelectorAll("input");
    expect(inputs[1].getAttribute("aria-invalid")).toBe("true");
    expect(inputs[0].getAttribute("aria-invalid")).toBeNull();
  });

  it("reports a quota above the allocated vehicles with that number", async () => {
    const calls = server({ status: 409, body: { code: "QUOTA_ABOVE_ALLOCATION" } });
    const host = await render();
    const quota = form(host, "Quota of General");
    await act(async () => type(quota.querySelector("input")!, "11"));
    await submit(quota);
    expect(calls.find((c) => c.init.method === "PUT")!.url).toBe("/api/v1/departments/d1/quota");
    expect(quota.querySelector('[role="alert"]')!.textContent).toContain(
      "cannot exceed the organization's 10 allocated vehicles. (QUOTA_ABOVE_ALLOCATION)",
    );
  });

  it("sends the unticked types as restricted", async () => {
    const calls = server({
      status: 200,
      body: { departmentId: "d1", restricted: ["BIKE", "CAR"], allowed: ["SCOOTER"] },
    });
    const host = await render();
    const types = form(host, "Vehicle types of General");
    const boxes = Array.from(types.querySelectorAll<HTMLInputElement>('input[type="checkbox"]'));
    expect(boxes.map((b) => b.checked)).toEqual([true, false, true]); // BIKE, CAR, SCOOTER
    await act(async () => boxes[0].click());
    await submit(types);
    const put = calls.find((c) => c.init.method === "PUT")!;
    expect(JSON.parse(String(put.init.body))).toEqual({ restricted: ["BIKE", "CAR"] });
    expect(types.querySelector('[role="status"]')!.textContent).toContain("General can book: scooter.");
  });

  it("sets and clears a hub's rule capacity and reports the margin warning as status", async () => {
    const calls = server(
      {
        status: 200,
        body: {
          ...north,
          ruleCapacity: 8,
          effectiveCapacity: 8,
          warnings: [{ code: "HUB_MARGIN_LOW", detail: "", sumEffectiveCapacity: 8, allocatedVehicles: 7 }],
        },
      },
      { status: 200, body: north },
    );
    const host = await render();
    const rule = form(host, "Rule capacity of North");
    await act(async () => type(rule.querySelector("input")!, "8"));
    await submit(rule);
    expect(rule.querySelector('[role="status"]')!.textContent).toContain("HUB_MARGIN_LOW");
    const clear = Array.from(rule.querySelectorAll("button")).find((b) => b.textContent === "Clear rule capacity")!;
    await act(async () => clear.click());
    const puts = calls.filter((c) => c.init.method === "PUT");
    expect(puts.map((c) => c.url)).toEqual(["/api/v1/hubs/h1/rule-capacity", "/api/v1/hubs/h1/rule-capacity"]);
    expect(puts.map((c) => JSON.parse(String(c.init.body)))).toEqual([{ ruleCapacity: 8 }, { ruleCapacity: null }]);
  });

  it("names every refusal code of the contract and keeps the code visible", () => {
    for (const code of [
      "QUOTA_ABOVE_ALLOCATION",
      "USE_RULES_VERSION_CONFLICT",
      "RULE_CAPACITY_ABOVE_PHYSICAL",
      "HUB_CAPACITY_BELOW_OCCUPANCY",
      "HUB_CAPACITY_BELOW_FLEET",
      "DEPARTMENT_NOT_FOUND",
      "ORGANIZATION_NOT_FOUND",
      "HUB_NOT_FOUND",
    ]) {
      const text = refusalText(code);
      expect(text).toContain(`(${code})`);
      expect(text).not.toContain("could not be completed");
    }
  });

  it("sends one request when a save is pressed twice", async () => {
    const calls = server({ status: 200, body: overview.rules });
    const host = await render();
    const form = host.querySelector('form[aria-label="Rules of use"]') as HTMLFormElement;
    await act(async () => {
      for (let i = 0; i < 2; i++) form.dispatchEvent(new Event("submit", { bubbles: true, cancelable: true }));
    });
    expect(calls.filter((c) => c.init.method === "PUT")).toHaveLength(1);
  });

  it("says the page is unavailable when the request never reaches the server", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => Promise.reject(new TypeError("offline"))),
    );
    const host = await render();
    expect(host.querySelector('[role="alert"]')!.textContent).toContain("NETWORK_ERROR");
  });

  it("rejects non-numeric rule capacity, quota, and rules on the client without sending a request", async () => {
    const calls = server();
    const host = await render();

    const capacity = form(host, "Rule capacity of North");
    await act(async () => type(capacity.querySelector("input")!, "abc"));
    await submit(capacity);
    expect(capacity.querySelector('[role="alert"]')!.textContent).toContain("Rule capacity");
    expect(capacity.querySelector("input")!.getAttribute("aria-invalid")).toBe("true");

    const quota = form(host, "Quota of General");
    await act(async () => type(quota.querySelector("input")!, "5,5"));
    await submit(quota);
    expect(quota.querySelector('[role="alert"]')!.textContent).toContain("Quota");
    expect(quota.querySelector("input")!.getAttribute("aria-invalid")).toBe("true");

    const rules = form(host, "Rules of use");
    await act(async () => type(rules.querySelector("input")!, "abc"));
    await submit(rules);
    expect(rules.querySelector('[role="alert"]')!.textContent).toContain("Maximum booking duration");
    expect(rules.querySelector("input")!.getAttribute("aria-invalid")).toBe("true");

    expect(calls.filter((c) => c.init.method === "PUT")).toHaveLength(0);
  });
});
