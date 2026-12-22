import { act, createElement, type ComponentType } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, describe, expect, it, vi } from "vitest";
import { SessionProvider } from "../auth/session";
import { NavContext } from "../nav";
import { FleetArea } from "./Areas";
import { ClientArea } from "./ClientArea";
import { AdminArea } from "./AdminArea";
// REQ_WW-85 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

// WW-85 AC1: the form offers what "Who may invite whom" allows (existing-access-surface.md), for every role the person holds.
// ADMIN: fleet and client managers. Fleet manager: client managers and technicians. Client manager: employees. Others: nobody.
const areas = { admin: AdminArea, fleet: FleetArea, client: ClientArea };
const cases: [string[], keyof typeof areas, string[]][] = [
  [["ADMIN"], "admin", ["FLEET_MANAGER", "CLIENT_MANAGER"]],
  [["FLEET_MANAGER"], "fleet", ["CLIENT_MANAGER", "TECHNICIAN"]],
  [["FLEET_MANAGER", "TECHNICIAN"], "fleet", ["CLIENT_MANAGER", "TECHNICIAN"]],
  [["FLEET_MANAGER", "ADMIN"], "fleet", ["FLEET_MANAGER", "CLIENT_MANAGER", "TECHNICIAN"]],
  [["FLEET_MANAGER", "ADMIN"], "admin", ["FLEET_MANAGER", "CLIENT_MANAGER", "TECHNICIAN"]],
  [["TECHNICIAN", "ADMIN"], "admin", ["FLEET_MANAGER", "CLIENT_MANAGER"]],
  [["CLIENT_MANAGER"], "client", ["EMPLOYEE"]],
  [["CLIENT_MANAGER", "EMPLOYEE"], "client", ["EMPLOYEE"]],
];

/** Where each area shows its invitation form. */
const formPath: Record<keyof typeof areas, string> = {
  admin: "/app/admin",
  fleet: "/app/fleet/people",
  client: "/app/client/members",
};

const clinic = { id: "o1", name: "Clinic", kind: "CLIENT", defaultDepartmentId: "d1" };

/** Answers the session and the organization list; every other panel of the area gets a refusal, which it shows as text. */
function server(roles: string[]) {
  const invited: Record<string, unknown>[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string, init: RequestInit = {}) => {
      const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status });
      if (url === "/api/v1/csrf") return json({ headerName: "X-XSRF-TOKEN", token: "t" });
      if (url === "/api/v1/me")
        return json({ subject: "s", name: "Ana", email: "a@example.test", roles, organization: {} });
      if (url === "/api/v1/organizations") return json([clinic]);
      if (url === "/api/v1/invitations") {
        invited.push(JSON.parse(String(init.body)));
        return json({}, 201);
      }
      return json({ code: "NOT_STUBBED" }, 404);
    }),
  );
  return invited;
}

const roots: Root[] = [];
async function render(area: ComponentType, path = "/app/fleet/people") {
  const host = document.createElement("div");
  document.body.appendChild(host);
  const root = createRoot(host);
  roots.push(root);
  await act(async () =>
    root.render(
      createElement(
        NavContext.Provider,
        { value: { path, go: () => {} } },
        createElement(SessionProvider, null, createElement(area)),
      ),
    ),
  );
  return host;
}

const form = (host: HTMLElement) => host.querySelector<HTMLFormElement>('form[aria-label="Invite a user"]');
const field = (host: HTMLElement, label: string) =>
  [...form(host)!.querySelectorAll("label")]
    .find((l) => l.textContent!.trim().startsWith(label))
    ?.querySelector<HTMLInputElement | HTMLSelectElement>("input, select");

async function set(element: HTMLInputElement | HTMLSelectElement, value: string) {
  const type = element instanceof HTMLSelectElement ? HTMLSelectElement : HTMLInputElement;
  await act(async () => {
    Object.getOwnPropertyDescriptor(type.prototype, "value")!.set!.call(element, value);
    element.dispatchEvent(new Event(element instanceof HTMLSelectElement ? "change" : "input", { bubbles: true }));
  });
}

/** Invites once with every role the form lets the person pick and returns what was sent. */
async function inviteWithEveryOfferedRole(host: HTMLElement, invited: Record<string, unknown>[]) {
  const choice = field(host, "Role") as HTMLSelectElement | undefined;
  const offered = choice ? [...choice.options].map((o) => o.value) : [null];
  for (const role of offered) {
    if (role) await set(field(host, "Role")!, role);
    await set(field(host, "Full name")!, "Synthetic Person");
    await set(field(host, "Email")!, "new@example.test");
    const organization = field(host, "Organization");
    if (organization) await set(organization, clinic.id);
    await act(async () => form(host)!.requestSubmit());
  }
  return invited.map((body) => body.role);
}

afterEach(() => {
  act(() => roots.splice(0).forEach((root) => root.unmount()));
  vi.unstubAllGlobals();
  document.body.innerHTML = "";
});

describe("the roles a person can invite", () => {
  it.each(cases)("%j in the %s area: %j", async (roles, area, expected) => {
    const invited = server(roles.map((r) => `ROLE_${r}`));
    const host = await render(areas[area], formPath[area]);
    expect(await inviteWithEveryOfferedRole(host, invited)).toEqual(expected);
    // Only the fields of the contract: the backend refuses anything else (400).
    for (const body of invited)
      for (const name of Object.keys(body)) expect(["email", "name", "role", "organizationId"]).toContain(name);
  });

  it.each([[["EMPLOYEE"]], [["TECHNICIAN"]], [["EMPLOYEE", "TECHNICIAN"]], [[]]])(
    "%j gets no form at all, whatever the area",
    async (roles) => {
      server(roles.map((r) => `ROLE_${r}`));
      for (const [name, area] of Object.entries(areas))
        expect(form(await render(area, formPath[name as keyof typeof areas]))).toBeNull();
    },
  );
});
