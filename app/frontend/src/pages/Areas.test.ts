import { act, createElement } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, describe, expect, it, vi } from "vitest";
import { NavContext } from "../nav";
import { FleetArea } from "./Areas";

// Integration: the overview also carries panels that ask the session for the caller's roles.
vi.mock("../auth/session", () => ({ useSession: () => ({ hasRole: () => false, me: null }) }));

(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

/** Answers GET calls by path; an organizations reply of `null` makes that request fail at the network level. */
function server(organizations: { status: number; body?: unknown } | null) {
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string) => {
      if (url === "/api/v1/vehicles")
        return new Response(
          JSON.stringify([
            { id: "v1", state: "AVAILABLE", active: false },
            { id: "v2", state: "AVAILABLE", active: true },
            { id: "v3", state: "MAINTENANCE", active: true },
          ]),
          { status: 200 },
        );
      if (url === "/api/v1/organizations") {
        if (!organizations) throw new TypeError("Failed to fetch");
        return new Response(JSON.stringify(organizations.body ?? {}), { status: organizations.status });
      }
      return new Response("{}", { status: 404 });
    }),
  );
}

let root: Root | null = null;
let host: HTMLElement;
async function render(path: string, go: (to: string) => void = () => {}) {
  host = document.createElement("div");
  document.body.appendChild(host);
  root = createRoot(host);
  await act(async () =>
    root!.render(createElement(NavContext.Provider, { value: { path, go } }, createElement(FleetArea))),
  );
  await act(async () => new Promise((r) => setTimeout(r, 0)));
}
/** The fleet summary as label → value. */
const tiles = () =>
  Object.fromEntries(
    [...host.querySelectorAll('[aria-label="Fleet summary"] dl > div')].map((d) => [
      d.querySelector("dt")!.textContent,
      d.querySelector("dd")!.textContent,
    ]),
  );

afterEach(() => {
  act(() => root?.unmount());
  root = null;
  document.body.innerHTML = "";
  vi.unstubAllGlobals();
});

describe("fleet area: organizations that cannot be read are unavailable, never zero (ADR 0013)", () => {
  it("counts the client organizations only, and counts Inactive by the activation flag, not by the state", async () => {
    server({
      status: 200,
      body: [
        { id: "o1", name: "Hospital Norte", kind: "CLIENT", defaultDepartmentId: "d1" },
        { id: "o2", name: "Work Wheels", kind: "OPERATOR", defaultDepartmentId: "d2" },
      ],
    });
    await render("/app/fleet");
    expect(tiles()).toEqual({
      Vehicles: "3",
      Available: "2",
      Inactive: "1",
      "In maintenance": "1",
      "Client organizations": "1",
    });
  });

  it.each([
    ["a refused request", { status: 500, body: { code: "INTERNAL_ERROR" } }],
    ["a network failure", null],
  ])("shows the client organization count as unavailable after %s", async (_, reply) => {
    server(reply);
    await render("/app/fleet");
    expect(tiles()["Client organizations"]).toBe("Unavailable");
    expect(tiles().Vehicles).toBe("3");
  });

  it("explains an unavailable organization list instead of saying there are none", async () => {
    server(null);
    await render("/app/fleet/organizations");
    const list = host.querySelector('[aria-label="Organizations"]')!;
    expect(list.querySelector('[role="alert"]')!.textContent).toBe("Unavailable (NETWORK_ERROR)");
    expect(list.textContent).not.toContain("No organizations yet.");
  });

  it("holds the side menu while a vehicle save is in flight, so its answer is not lost", async () => {
    let answer!: () => void;
    const answered = new Promise<void>((resolve) => (answer = resolve));
    const vehicle = {
      id: "v1",
      identifier: "EB-001",
      type: "ELECTRIC_BIKE",
      state: "AVAILABLE",
      active: false,
      attributes: { model: "Urban 500" },
      organizationId: null,
      version: 3,
    };
    vi.stubGlobal(
      "fetch",
      vi.fn(async (url: string, init: RequestInit = {}) => {
        if (url === "/api/v1/csrf")
          return new Response(JSON.stringify({ headerName: "X-XSRF-TOKEN", token: "t" }), { status: 200 });
        if (init.method === "PUT") {
          await answered;
          return new Response(JSON.stringify({ code: "VEHICLE_VERSION_CONFLICT" }), { status: 409 });
        }
        if (url === "/api/v1/vehicles") return new Response(JSON.stringify([vehicle]), { status: 200 });
        return new Response("[]", { status: 200 });
      }),
    );
    const go = vi.fn();
    await render("/app/fleet/vehicles", go);
    const settle = () => act(async () => new Promise((r) => setTimeout(r, 0)));
    await act(async () => host.querySelector<HTMLButtonElement>('button[aria-label="Edit EB-001"]')!.click());
    await act(async () => host.querySelector<HTMLFormElement>('form[aria-label="Edit EB-001"]')!.requestSubmit());
    await settle();
    const overview = host.querySelector<HTMLAnchorElement>('nav a[href="/app/fleet"]')!;
    await act(async () => overview.click());
    expect(go).not.toHaveBeenCalled();

    await act(async () => answer());
    await settle();
    expect(host.querySelector('[role="alert"]')!.textContent).toMatch(/^EB-001: Someone else changed/);
    await act(async () => overview.click());
    expect(go).toHaveBeenCalledWith("/app/fleet");
  });
});
