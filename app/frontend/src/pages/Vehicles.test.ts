import { act, createElement } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, describe, expect, it, vi } from "vitest";
import { forgetCsrfToken } from "../auth/bff";
import { INPUT_RULES, VehicleInventory, type Vehicle } from "./Vehicles";
// REQ_WW-25 REQ_WW-91 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

const bike = (over: Partial<Vehicle> = {}): Vehicle => ({
  id: "11111111-1111-1111-1111-111111111111",
  identifier: "EB-001",
  type: "ELECTRIC_BIKE",
  state: "AVAILABLE",
  active: false,
  attributes: { model: "Urban 500", colour: "teal" },
  organizationId: null,
  version: 3,
  ...over,
});

type Reply = { status: number; body?: unknown };
/** Answers each non-CSRF call with the reply registered for "METHOD path"; records the requests. */
function server(routes: Record<string, Reply[]>) {
  const calls: { key: string; body: unknown }[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string, init: RequestInit = {}) => {
      if (url === "/api/v1/csrf")
        return new Response(JSON.stringify({ headerName: "X-XSRF-TOKEN", token: "t" }), { status: 200 });
      const key = `${init.method ?? "GET"} ${url}`;
      calls.push({ key, body: init.body ? JSON.parse(String(init.body)) : undefined });
      const queue = routes[key] ?? [];
      const reply = (queue.length > 1 ? queue.shift() : queue[0]) ?? { status: 404 };
      return new Response(JSON.stringify(reply.body ?? {}), { status: reply.status });
    }),
  );
  return calls;
}

let root: Root | null = null;
let host: HTMLElement;
async function render(props: Parameters<typeof VehicleInventory>[0]) {
  host = document.createElement("div");
  document.body.appendChild(host);
  root = createRoot(host);
  await act(async () => root!.render(createElement(VehicleInventory, props)));
  await settle();
}
const settle = () => act(async () => new Promise((r) => setTimeout(r, 0)));
const q = <T extends Element>(sel: string) => host.querySelector<T>(sel)!;
const form = (name: string) => q<HTMLFormElement>(`form[aria-label="${name}"]`);
function type(input: HTMLInputElement | HTMLSelectElement, value: string) {
  const proto = input instanceof HTMLSelectElement ? HTMLSelectElement.prototype : HTMLInputElement.prototype;
  Object.getOwnPropertyDescriptor(proto, "value")!.set!.call(input, value);
  act(() => {
    input.dispatchEvent(new Event(input instanceof HTMLSelectElement ? "change" : "input", { bubbles: true }));
  });
}
const field = (f: HTMLFormElement, labelText: string) =>
  [...f.querySelectorAll("label")].find((l) => l.textContent!.startsWith(labelText))!.querySelector("input, select") as
    HTMLInputElement | HTMLSelectElement;
async function submit(f: HTMLFormElement) {
  await act(async () => f.requestSubmit());
  await settle();
}
const click = async (el: Element) => {
  await act(async () => (el as HTMLElement).click());
  await settle();
};

afterEach(() => {
  act(() => root?.unmount());
  root = null;
  document.body.innerHTML = "";
  vi.unstubAllGlobals();
  forgetCsrfToken();
});

describe("vehicle inventory (US05)", () => {
  it("lists each vehicle once, in the backend order, with type, model, state, activation and allocation", async () => {
    server({
      "GET /api/v1/vehicles": [
        {
          status: 200,
          body: [
            bike(),
            bike({
              id: "2",
              identifier: "CB-001",
              type: "CARGO_BIKE",
              state: "MAINTENANCE",
              active: true,
              organizationId: "o1",
            }),
          ],
        },
      ],
    });
    await render({ canManage: true, orgs: [{ id: "o1", name: "Hospital Norte" }] });
    const rows = [...host.querySelectorAll("tbody tr")].map((r) =>
      [...r.querySelectorAll("td")].map((c) => c.textContent),
    );
    // The column is the activation flag (ADR 0013): an active vehicle in maintenance is active, not offered to clients.
    expect([...host.querySelectorAll("thead th")].map((th) => th.textContent)).toEqual([
      "Identifier",
      "Type",
      "Model",
      "State",
      "Activation status",
      "Organization",
      "Actions",
    ]);
    expect(rows).toEqual([
      ["EB-001", "Electric bike", "Urban 500", "Available", "Inactive", "Unallocated", "EditActivateRetire"],
      ["CB-001", "Cargo bike", "Urban 500", "Maintenance", "Active", "Hospital Norte", "EditDeactivateRetire"],
    ]);
  });

  it("is read-only without canManage: no edit buttons and no registration form", async () => {
    server({ "GET /api/v1/vehicles": [{ status: 200, body: [bike()] }] });
    await render({});
    expect(host.querySelector("tbody button")).toBeNull();
    expect([...host.querySelectorAll("button")].map((b) => b.textContent)).not.toContain("Register vehicle");
    expect(host.querySelector("form")).toBeNull();
  });

  it("registers with identifier, type and attributes (model plus extras) and reloads the list", async () => {
    const calls = server({
      "GET /api/v1/vehicles": [
        { status: 200, body: [] },
        { status: 200, body: [bike()] },
      ],
      "POST /api/v1/vehicles": [{ status: 201, body: bike() }],
    });
    await render({ canManage: true });
    const f = form("Register a vehicle");
    type(field(f, "Identifier"), "EB-001");
    type(field(f, "Model"), "Urban 500");
    await click([...f.querySelectorAll("button")].find((b) => b.textContent === "Add detail")!);
    type(field(f, "Name"), "colour");
    type(field(f, "Value"), "teal");
    await submit(f);
    expect(calls.find((c) => c.key === "POST /api/v1/vehicles")!.body).toEqual({
      identifier: "EB-001",
      type: "ELECTRIC_BIKE",
      attributes: { model: "Urban 500", colour: "teal" },
    });
    expect(q('[role="status"]').textContent).toMatch(/EB-001 registered/);
    expect(host.querySelectorAll("tbody tr")).toHaveLength(1);
    expect(field(form("Register a vehicle"), "Identifier").value).toBe("");
  });

  it("shows the duplicate identifier rejection and keeps the form filled", async () => {
    server({
      "GET /api/v1/vehicles": [{ status: 200, body: [] }],
      "POST /api/v1/vehicles": [{ status: 409, body: { code: "VEHICLE_IDENTIFIER_TAKEN" } }],
    });
    await render({ canManage: true });
    const f = form("Register a vehicle");
    type(field(f, "Identifier"), "eb-001");
    type(field(f, "Model"), "Urban 500");
    await submit(f);
    expect(q('[role="alert"]').textContent).toMatch(/already exists/);
    expect(field(f, "Identifier").value).toBe("eb-001");
  });

  it("lists the backend's field errors of a 422", async () => {
    server({
      "GET /api/v1/vehicles": [{ status: 200, body: [] }],
      "POST /api/v1/vehicles": [
        {
          status: 422,
          body: { code: "VALIDATION_FAILED", fields: [{ field: "attributes.model", message: "is required" }] },
        },
      ],
    });
    await render({ canManage: true });
    const f = form("Register a vehicle");
    type(field(f, "Identifier"), "EB-002");
    type(field(f, "Model"), "x");
    await submit(f);
    expect(q(".errors").textContent).toBe("model: is required");
  });

  it("rejects a duplicate or reserved extra attribute name before calling the backend", async () => {
    const calls = server({ "GET /api/v1/vehicles": [{ status: 200, body: [] }] });
    await render({ canManage: true });
    const f = form("Register a vehicle");
    type(field(f, "Identifier"), "EB-003");
    type(field(f, "Model"), "Urban 500");
    await click([...f.querySelectorAll("button")].find((b) => b.textContent === "Add detail")!);
    type(field(f, "Name"), "model");
    await submit(f);
    expect(q(".errors").textContent).toMatch(/own field/);
    expect(calls.some((c) => c.key.startsWith("POST"))).toBe(false);
  });

  it("edits type and attributes with the current version and never sends the identifier", async () => {
    const calls = server({
      "GET /api/v1/vehicles": [{ status: 200, body: [bike()] }],
      [`PUT /api/v1/vehicles/${bike().id}`]: [{ status: 200, body: bike({ type: "CARGO_BIKE", version: 4 }) }],
    });
    await render({ canManage: true });
    await click(q('button[aria-label="Edit EB-001"]'));
    const f = form("Edit EB-001");
    expect(document.activeElement).toBe(f.querySelector("h2")); // the opened editor takes the focus
    expect((field(f, "Identifier") as HTMLInputElement).disabled).toBe(true);
    expect(field(f, "Model").value).toBe("Urban 500");
    type(field(f, "Type"), "CARGO_BIKE");
    type(field(f, "Model"), "Cargo 2");
    await submit(f);
    expect(calls.find((c) => c.key.startsWith("PUT"))!.body).toEqual({
      type: "CARGO_BIKE",
      attributes: { model: "Cargo 2", colour: "teal" },
      version: 3,
    });
    expect(q('[role="status"]').textContent).toMatch(/EB-001 updated/);
    expect(host.querySelector('form[aria-label="Edit EB-001"]')).toBeNull();
  });

  it("locks the type of a vehicle that is not available and hides edit for retired vehicles", async () => {
    server({
      "GET /api/v1/vehicles": [
        { status: 200, body: [bike({ state: "RESERVED" }), bike({ id: "r", identifier: "EB-009", state: "RETIRED" })] },
      ],
    });
    await render({ canManage: true });
    expect(host.querySelector('button[aria-label="Edit EB-009"]')).toBeNull();
    await click(q('button[aria-label="Edit EB-001"]'));
    expect((field(form("Edit EB-001"), "Type") as HTMLSelectElement).disabled).toBe(true);
  });

  it("on a version conflict closes the editor, explains it and reloads", async () => {
    const calls = server({
      "GET /api/v1/vehicles": [{ status: 200, body: [bike()] }],
      [`PUT /api/v1/vehicles/${bike().id}`]: [{ status: 409, body: { code: "VEHICLE_VERSION_CONFLICT" } }],
    });
    await render({ canManage: true });
    await click(q('button[aria-label="Edit EB-001"]'));
    await submit(form("Edit EB-001"));
    expect(q('[role="alert"]').textContent).toBe(
      "EB-001: Someone else changed this vehicle in the meantime. The list was reloaded; open it again.",
    );
    expect(host.querySelector('form[aria-label="Edit EB-001"]')).toBeNull();
    expect(calls.filter((c) => c.key === "GET /api/v1/vehicles")).toHaveLength(2);
  });

  it.each([
    ["VEHICLE_TYPE_LOCKED", "The type can only change while the vehicle is available."],
    ["VEHICLE_NOT_EDITABLE", "Retired vehicles cannot be edited."],
    ["VEHICLE_NOT_FOUND", "This vehicle no longer exists."],
  ])("treats %s as a stale editor: closes it and reloads", async (code, message) => {
    const calls = server({
      "GET /api/v1/vehicles": [{ status: 200, body: [bike()] }],
      [`PUT /api/v1/vehicles/${bike().id}`]: [{ status: 409, body: { code } }],
    });
    await render({ canManage: true });
    await click(q('button[aria-label="Edit EB-001"]'));
    await submit(form("Edit EB-001"));
    expect(q('[role="alert"]').textContent).toBe(`EB-001: ${message}`);
    expect(host.querySelector('form[aria-label="Edit EB-001"]')).toBeNull();
    expect(calls.filter((c) => c.key === "GET /api/v1/vehicles")).toHaveLength(2);
  });

  it("reports a list that cannot be loaded, also when the network fails", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => {
        throw new TypeError("Failed to fetch");
      }),
    );
    await render({ canManage: true });
    expect(q('[role="alert"]').textContent).toMatch(/unavailable \(NETWORK_ERROR\)/);
  });

  it("removes the chosen attribute row only", async () => {
    const calls = server({
      "GET /api/v1/vehicles": [{ status: 200, body: [bike({ attributes: { model: "M", a: "1", b: "2", c: "3" } })] }],
      [`PUT /api/v1/vehicles/${bike().id}`]: [{ status: 200, body: bike() }],
    });
    await render({ canManage: true });
    await click(q('button[aria-label="Edit EB-001"]'));
    const f = form("Edit EB-001");
    await click(f.querySelector('button[aria-label="Remove detail b"]')!);
    await submit(f);
    expect(calls.find((c) => c.key.startsWith("PUT"))!.body).toMatchObject({
      attributes: { model: "M", a: "1", c: "3" },
    });
  });

  it.each([
    ["saved", { status: 200, body: bike({ version: 4 }) }, '[role="status"]', "Vehicle EB-001 updated."],
    [
      "refused as stale",
      { status: 409, body: { code: "VEHICLE_VERSION_CONFLICT" } },
      '[role="alert"]',
      "EB-001: Someone else changed this vehicle in the meantime. The list was reloaded; open it again.",
    ],
    [
      "rejected by validation",
      { status: 422, body: { code: "VALIDATION_FAILED", fields: [{ field: "type", message: "unknown" }] } },
      'form[aria-label="Edit EB-001"] [role="alert"]',
      "Check the form:type: unknown",
    ],
  ])(
    "holds the other editors while a save is in flight, so its answer is always seen (%s)",
    async (_, reply, where, shown) => {
      let answer!: () => void;
      const answered = new Promise<void>((resolve) => (answer = resolve));
      const other = bike({ id: "22222222-2222-2222-2222-222222222222", identifier: "EB-002" });
      vi.stubGlobal(
        "fetch",
        vi.fn(async (url: string, init: RequestInit = {}) => {
          if (url === "/api/v1/csrf")
            return new Response(JSON.stringify({ headerName: "X-XSRF-TOKEN", token: "t" }), { status: 200 });
          if (init.method === "PUT") {
            await answered; // the save of EB-001 is still in flight
            return new Response(JSON.stringify(reply.body), { status: reply.status });
          }
          return new Response(JSON.stringify([bike(), other]), { status: 200 });
        }),
      );
      await render({ canManage: true });
      await click(q('button[aria-label="Edit EB-001"]'));
      await submit(form("Edit EB-001"));
      const cancel = [...form("Edit EB-001").querySelectorAll("button")].find((b) => b.textContent === "Cancel")!;
      expect(q<HTMLButtonElement>('button[aria-label="Edit EB-002"]').disabled).toBe(true);
      expect((cancel as HTMLButtonElement).disabled).toBe(true);

      await act(async () => answer());
      await settle();

      expect(q(where).textContent).toBe(shown);
      expect(q<HTMLButtonElement>('button[aria-label="Edit EB-002"]').disabled).toBe(false);
    },
  );

  it("keeps the editor of another vehicle open when a registration finishes", async () => {
    server({
      "GET /api/v1/vehicles": [{ status: 200, body: [bike()] }],
      "POST /api/v1/vehicles": [{ status: 201, body: bike({ id: "3", identifier: "EB-777" }) }],
    });
    await render({ canManage: true });
    await click([...host.querySelectorAll("button")].find((b) => b.textContent === "Register vehicle")!);
    const registration = form("Register a vehicle");
    type(field(registration, "Identifier"), "EB-777");
    type(field(registration, "Model"), "Urban 500");
    await click(q('button[aria-label="Edit EB-001"]'));
    type(field(form("Edit EB-001"), "Model"), "Draft model");
    await submit(registration);
    expect(q('[role="status"]').textContent).toBe("Vehicle EB-777 registered (inactive).");
    expect(field(form("Edit EB-001"), "Model").value).toBe("Draft model");
  });

  it("keeps a half-filled registration while a vehicle is being edited", async () => {
    server({ "GET /api/v1/vehicles": [{ status: 200, body: [bike()] }] });
    await render({ canManage: true });
    type(field(form("Register a vehicle"), "Identifier"), "EB-777");
    await click(q('button[aria-label="Edit EB-001"]'));
    await click([...form("Edit EB-001").querySelectorAll("button")].find((b) => b.textContent === "Cancel")!);
    expect(field(form("Register a vehicle"), "Identifier").value).toBe("EB-777");
  });

  it("shows the organization of allocated vehicles as unavailable when the organization list could not be read", async () => {
    server({
      "GET /api/v1/vehicles": [
        { status: 200, body: [bike(), bike({ id: "2", identifier: "EB-002", organizationId: "o1" })] },
      ],
    });
    await render({ canManage: true, orgs: [], orgsError: "NETWORK_ERROR" });
    const organizations = [...host.querySelectorAll("tbody tr")].map((r) => r.querySelectorAll("td")[5].textContent);
    expect(organizations).toEqual(["Unallocated", "Unavailable"]);
  });

  it("does not take a detail name such as constructor from the prototype", async () => {
    server({
      "GET /api/v1/vehicles": [{ status: 200, body: [bike({ attributes: { model: "M", constructor: "x" } })] }],
    });
    await render({ canManage: true });
    await click(q('button[aria-label="Edit EB-001"]'));
    expect(field(form("Edit EB-001"), "Value").getAttribute("placeholder")).toBeNull();
  });

  it("shows the saved vehicle at once, so editing it again before the reload sends the new version", async () => {
    const puts: unknown[] = [];
    let gets = 0;
    vi.stubGlobal(
      "fetch",
      vi.fn(async (url: string, init: RequestInit = {}) => {
        if (url === "/api/v1/csrf")
          return new Response(JSON.stringify({ headerName: "X-XSRF-TOKEN", token: "t" }), { status: 200 });
        if (init.method === "PUT") {
          puts.push(JSON.parse(String(init.body)));
          return new Response(JSON.stringify(bike({ version: 4, attributes: { model: "New", colour: "teal" } })), {
            status: 200,
          });
        }
        if (gets++ === 0) return new Response(JSON.stringify([bike()]), { status: 200 });
        return new Promise<Response>(() => {}); // the reload after the save never lands
      }),
    );
    await render({ canManage: true });
    await click(q('button[aria-label="Edit EB-001"]'));
    type(field(form("Edit EB-001"), "Model"), "New");
    await submit(form("Edit EB-001"));
    expect(q("tbody tr").querySelectorAll("td")[2].textContent).toBe("New");

    await click(q('button[aria-label="Edit EB-001"]'));
    expect(field(form("Edit EB-001"), "Model").value).toBe("New");
    await submit(form("Edit EB-001"));
    expect(puts.map((p) => (p as { version: number }).version)).toEqual([3, 4]);
  });

  it("holds the Edit buttons while a registration is in flight", async () => {
    let answer!: () => void;
    const answered = new Promise<void>((resolve) => (answer = resolve));
    vi.stubGlobal(
      "fetch",
      vi.fn(async (url: string, init: RequestInit = {}) => {
        if (url === "/api/v1/csrf")
          return new Response(JSON.stringify({ headerName: "X-XSRF-TOKEN", token: "t" }), { status: 200 });
        if (init.method === "POST") {
          await answered;
          return new Response(JSON.stringify(bike({ id: "3", identifier: "EB-777" })), { status: 201 });
        }
        return new Response(JSON.stringify([bike()]), { status: 200 });
      }),
    );
    await render({ canManage: true });
    await click([...host.querySelectorAll("button")].find((b) => b.textContent === "Register vehicle")!);
    const registration = form("Register a vehicle");
    type(field(registration, "Identifier"), "EB-777");
    type(field(registration, "Model"), "Urban 500");
    await submit(registration);
    expect(q<HTMLButtonElement>('button[aria-label="Edit EB-001"]').disabled).toBe(true);

    await act(async () => answer());
    await settle();

    expect(q('[role="status"]').textContent).toBe("Vehicle EB-777 registered (inactive).");
    expect(q<HTMLButtonElement>('button[aria-label="Edit EB-001"]').disabled).toBe(false);
  });

  it("hides the organization column from a Client Manager (it is always their own)", async () => {
    server({ "GET /api/v1/vehicles": [{ status: 200, body: [bike()] }] });
    await render({});
    expect([...host.querySelectorAll("th")].map((t) => t.textContent)).not.toContain("Organization");
  });

  it("suggests common detail names plus names used in the fleet, without repeating ones already in the form", async () => {
    server({
      "GET /api/v1/vehicles": [{ status: 200, body: [bike({ attributes: { model: "M", gps_tracker: "yes" } })] }],
    });
    await render({ canManage: true });
    const f = form("Register a vehicle");
    expect(f.querySelector("legend")!.textContent).toBe("Additional details (optional)");
    await click([...f.querySelectorAll("button")].find((b) => b.textContent === "Add detail")!);
    type(field(f, "Name"), "colour");
    const options = [...f.querySelectorAll("datalist option")].map((o) => o.getAttribute("value"));
    expect(options).toEqual([
      "battery_wh",
      "serial_number",
      "frame_size",
      "max_load_kg",
      "purchase_date",
      "gps_tracker",
    ]);
    expect(field(f, "Name").getAttribute("list")).toBe(f.querySelector("datalist")!.id);
    expect(field(f, "Value").getAttribute("placeholder")).toBe("e.g. teal");
  });

  it("opens the registration form from the inventory and closes it after a successful registration", async () => {
    server({
      "GET /api/v1/vehicles": [
        { status: 200, body: [] },
        { status: 200, body: [bike()] },
      ],
      "POST /api/v1/vehicles": [{ status: 201, body: bike() }],
    });
    await render({ canManage: true });
    const wrapper = () => form("Register a vehicle").parentElement!;
    expect(wrapper().hidden).toBe(true);
    await click([...host.querySelectorAll("button")].find((b) => b.textContent === "Register vehicle")!);
    expect(wrapper().hidden).toBe(false);
    type(field(form("Register a vehicle"), "Identifier"), "EB-001");
    type(field(form("Register a vehicle"), "Model"), "Urban 500");
    await submit(form("Register a vehicle"));
    expect(wrapper().hidden).toBe(true);
    expect(q('section[aria-label="Vehicles"] h2').textContent).toBe("Inventory (1)");
  });
});

/**
 * What a browser does with these attributes: `pattern` is compiled as `^(?:pattern)$` with the `v` flag, then the length limits
 * apply. The expected values come from the vehicle contract (H6 identifier, H5 detail names) and the cases of the backend's
 * VehicleTest, not from the frontend patterns, so a pattern stricter or looser than the backend fails here (the one intended
 * difference: surrounding spaces, which the backend trims, are refused by the form).
 */
function browserAccepts(value: string, rule: { pattern: string; minLength?: number; maxLength: number }) {
  return (
    value.length >= (rule.minLength ?? 1) &&
    value.length <= rule.maxLength &&
    new RegExp(`^(?:${rule.pattern})$`, "v").test(value)
  );
}

describe("vehicle inventory, remaining paths", () => {
  it("explains a refused save without closing the form (ACCESS_DENIED)", async () => {
    server({
      "GET /api/v1/vehicles": [{ status: 200, body: [] }],
      "POST /api/v1/vehicles": [{ status: 403, body: { code: "ACCESS_DENIED" } }],
    });
    await render({ canManage: true });
    const f = form("Register a vehicle");
    type(field(f, "Identifier"), "EB-010");
    type(field(f, "Model"), "Urban 500");
    await submit(f);
    expect(q('[role="alert"]').textContent).toBe("You are not allowed to change vehicles.");
    expect(field(form("Register a vehicle"), "Identifier").value).toBe("EB-010");
  });

  it("stops adding details at the backend limit (model plus 19 = 20 attributes)", async () => {
    server({ "GET /api/v1/vehicles": [{ status: 200, body: [] }] });
    await render({ canManage: true });
    const f = form("Register a vehicle");
    const add = () => [...f.querySelectorAll("button")].find((b) => b.textContent === "Add detail")!;
    for (let i = 0; i < 19; i++) await click(add());
    expect(f.querySelectorAll(".attribute")).toHaveLength(19);
    expect(add().disabled).toBe(true);
  });
});

describe("browser format rules match the backend contract", () => {
  it.each([
    ["abc", true], // shortest
    ["a".repeat(64), true], // longest
    ["1a.b_c-D", true], // digit first, every allowed symbol
    ["EB-0001", true],
    ["bike-001", true],
    ["ab", false], // too short
    ["a".repeat(65), false], // too long
    ["-leading", false],
    [".dot", false],
    ["_under", false],
    ["has space", false],
    ["semi;colon", false],
    ["bad/slash", false], // MQTT topic separator
    ["plus+", false],
    ["hash#", false],
    ["ünï", false],
    // Deliberately stricter than the backend, which trims: the form asks for the identifier without surrounding spaces.
    [" EB-0001", false],
    ["EB-0001 ", false],
  ])("identifier %j -> %s", (value, expected) => {
    expect(browserAccepts(value, INPUT_RULES.identifier)).toBe(expected);
  });

  it.each([
    ["colour", true],
    ["battery_wh2", true], // digits and '_' after the first letter
    ["a", true], // shortest
    ["a" + "b".repeat(31), true], // longest (32)
    ["a" + "b".repeat(32), false], // 33
    ["Colour", false], // upper case
    ["1st", false], // digit first
    ["_x", false],
    ["battery-wh", false],
    ["max load", false],
  ])("detail name %j -> %s", (value, expected) => {
    expect(browserAccepts(value, INPUT_RULES.detailName)).toBe(expected);
  });
});

describe("vehicle lifecycle (WW-91)", () => {
  const actionsOf = async (over: Partial<Vehicle>) => {
    server({ "GET /api/v1/vehicles": [{ status: 200, body: [bike(over)] }] });
    await render({ canManage: true });
    const names = [...host.querySelectorAll("tbody button")].map((b) => b.textContent);
    act(() => root!.unmount());
    root = null;
    document.body.innerHTML = "";
    return names;
  };
  const button = (name: string) => q<HTMLButtonElement>(`button[aria-label="${name} EB-001"]`);
  const confirmButton = () =>
    [...q('[role="group"]').querySelectorAll("button")].find((b) => b.textContent !== "Cancel")!;

  it.each([
    [{ state: "AVAILABLE", active: false }, ["Edit", "Activate", "Retire"]],
    [{ state: "AVAILABLE", active: true }, ["Edit", "Deactivate", "Retire"]],
    [{ state: "RESERVED", active: true }, ["Edit", "Deactivate"]],
    [{ state: "IN_USE", active: true }, ["Edit"]],
    [{ state: "IN_USE", active: false }, ["Edit", "Activate"]],
    [{ state: "MAINTENANCE", active: true }, ["Edit", "Deactivate", "Retire"]],
    [{ state: "RETIRED", active: false, organizationId: "o1" }, ["Confirm removal"]],
    [{ state: "RETIRED", active: false, organizationId: null }, []],
  ])("offers only what the backend accepts for %o", async (over, expected) => {
    expect(await actionsOf(over)).toEqual(expected);
  });

  it("asks for confirmation, sends the version and shows the new status", async () => {
    const calls = server({
      "GET /api/v1/vehicles": [
        { status: 200, body: [bike()] },
        { status: 200, body: [bike({ active: true, version: 4 })] },
      ],
      "POST /api/v1/vehicles/11111111-1111-1111-1111-111111111111/activate": [
        { status: 200, body: bike({ active: true, version: 4 }) },
      ],
    });
    await render({ canManage: true });

    await click(button("Activate"));
    expect(calls.some((c) => c.key.startsWith("POST"))).toBe(false);
    await click(confirmButton());

    expect(calls.find((c) => c.key.startsWith("POST"))!.body).toEqual({ version: 3 });
    expect(q('[role="status"]').textContent).toBe("Vehicle EB-001 activated.");
    expect(host.querySelector('[role="group"]')).toBeNull();
    expect(q("tbody").textContent).toContain("Active");
  });

  it("does nothing when the confirmation is cancelled", async () => {
    const calls = server({ "GET /api/v1/vehicles": [{ status: 200, body: [bike()] }] });
    await render({ canManage: true });
    await click(button("Retire"));
    await click([...q('[role="group"]').querySelectorAll("button")].find((b) => b.textContent === "Cancel")!);
    expect(host.querySelector('[role="group"]')).toBeNull();
    expect(calls.some((c) => c.key.startsWith("POST"))).toBe(false);
  });

  it.each([
    [{ code: "VEHICLE_LIFECYCLE_CONFLICT", currentState: "IN_USE", active: true }, /it is in use and active/],
    [{ code: "VEHICLE_VERSION_CONFLICT" }, /Someone else changed this vehicle/],
    [{ code: "VEHICLE_HAS_UNRESOLVED_TICKETS" }, /unresolved maintenance tickets/],
  ])("explains the refusal %o and reloads the list", async (body, message) => {
    const calls = server({
      "GET /api/v1/vehicles": [{ status: 200, body: [bike()] }],
      "POST /api/v1/vehicles/11111111-1111-1111-1111-111111111111/retire": [{ status: 409, body }],
    });
    await render({ canManage: true });
    await click(button("Retire"));
    await click(confirmButton());
    expect(q('[role="alert"]').textContent).toMatch(message);
    expect(calls.filter((c) => c.key === "GET /api/v1/vehicles")).toHaveLength(2);
  });

  it("offers no lifecycle action to a read-only viewer", async () => {
    server({ "GET /api/v1/vehicles": [{ status: 200, body: [bike()] }] });
    await render({});
    expect(host.querySelector("tbody button")).toBeNull();
  });
});
