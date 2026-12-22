import { act, createElement, type ComponentType } from "react";
import { createRoot } from "react-dom/client";
import { afterEach, describe, expect, it, vi } from "vitest";
import { SessionProvider } from "../auth/session";
import {
  AccountsPanel,
  RoleTargetsPanel,
  deactivationText,
  manageableRoles,
  refusalText,
  rolesBody,
  rolesFor,
  statusText,
} from "./Accounts";
// REQ_WW-86 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

const me = {
  subject: "s-admin",
  name: "Ana Admin",
  email: "ana@example.test",
  roles: ["ROLE_ADMIN"],
  organization: { id: null, name: null, departmentId: null, departmentName: null },
};
const marta = {
  kind: "ACCOUNT",
  subject: "s-marta",
  email: "marta@example.test",
  name: "Marta Oliveira",
  roles: ["EMPLOYEE"],
  organizationId: "o1",
  organizationName: "Hospital",
  organizationKind: "CLIENT",
  status: "ACTIVE",
  expiresAt: null,
};
const invite = {
  ...marta,
  kind: "INVITATION",
  subject: undefined,
  id: "i1",
  name: null,
  email: "new@example.test",
  status: "EXPIRED",
};

type Handler = (url: string, init: RequestInit) => { status: number; body?: unknown } | undefined;
function server(handler: Handler) {
  const calls: { url: string; init: RequestInit }[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string, init: RequestInit = {}) => {
      calls.push({ url, init });
      if (url === "/api/v1/csrf")
        return new Response(JSON.stringify({ headerName: "X-XSRF-TOKEN", token: "t" }), { status: 200 });
      if (url === "/api/v1/me") return new Response(JSON.stringify(me), { status: 200 });
      const reply = handler(url, init) ?? {
        status: 200,
        body: { items: [marta, invite], page: 0, size: 20, total: 2 },
      };
      return new Response(JSON.stringify(reply.body ?? {}), { status: reply.status });
    }),
  );
  return calls;
}

async function render(panel: ComponentType = AccountsPanel) {
  const host = document.createElement("div");
  document.body.appendChild(host);
  await act(async () => createRoot(host).render(createElement(SessionProvider, null, createElement(panel))));
  return host;
}
const click = async (el: Element | null | undefined) => {
  await act(async () => (el as HTMLElement).click());
};
const button = (host: HTMLElement, text: string) =>
  [...host.querySelectorAll("button")].find((b) => b.textContent === text);

afterEach(() => {
  vi.unstubAllGlobals();
  document.body.innerHTML = "";
});

describe("account administration helpers", () => {
  it("shows every status as text, including the pending sign-in block", () => {
    expect(statusText("DEACTIVATED_SYNC_PENDING")).toContain("pending");
    expect(statusText("EXPIRED")).toBe("Invitation expired");
  });
  it("offers only the caller's own rows of the policy", () => {
    expect(manageableRoles(true, false)).toEqual(["FLEET_MANAGER", "CLIENT_MANAGER"]);
    expect(manageableRoles(false, true)).toEqual(["CLIENT_MANAGER", "TECHNICIAN"]);
    expect(manageableRoles(true, true)).toEqual(["FLEET_MANAGER", "CLIENT_MANAGER", "TECHNICIAN"]);
    expect(manageableRoles(false, false)).toEqual([]);
  });
  it("sends only the manageable roles that stay checked", () => {
    expect(rolesBody({ CLIENT_MANAGER: false, EMPLOYEE: true }, ["CLIENT_MANAGER"])).toEqual({ roles: [] });
  });
  it("explains each refusal and a pending identity-provider block", () => {
    expect(refusalText("LAST_CLIENT_MANAGER")).toMatch(/client manager/);
    expect(refusalText("ACTIVE_TRIP")).toMatch(/trip/);
    expect(refusalText("SOMETHING_NEW")).toBe("The change could not be saved.");
    expect(deactivationText("DEACTIVATED_SYNC_PENDING", 1)).toMatch(/1 booking was cancelled.*retried/);
  });
});

describe("AccountsPanel", () => {
  it("lists accounts and invitations and sends the search and status filter", async () => {
    const calls = server(() => undefined);
    const host = await render();
    expect(host.textContent).toContain("Marta Oliveira");
    expect(host.textContent).toContain("Invitation expired");
    const select = host.querySelector("select") as HTMLSelectElement;
    const input = host.querySelector("input") as HTMLInputElement;
    await act(async () => {
      const setValue = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value")!.set!;
      setValue.call(input, "marta");
      input.dispatchEvent(new Event("input", { bubbles: true }));
      select.value = "ACTIVE";
      select.dispatchEvent(new Event("change", { bubbles: true }));
    });
    await click(button(host, "Search"));
    expect(calls.map((c) => c.url)).toContain("/api/v1/admin/accounts?page=0&size=20&query=marta&status=ACTIVE");
  });

  it("drops the answer of a search that was overtaken by a newer one", async () => {
    const waiting: ((value: Response) => void)[] = [];
    vi.stubGlobal(
      "fetch",
      vi.fn(async (url: string) => {
        if (url === "/api/v1/me") return new Response(JSON.stringify(me), { status: 200 });
        return new Promise<Response>((resolve) => waiting.push(resolve));
      }),
    );
    const host = await render();
    await click(button(host, "Search")); // second request, same filters
    const page = (name: string) =>
      new Response(JSON.stringify({ items: [{ ...marta, name }], page: 0, size: 20, total: 1 }), { status: 200 });
    await act(async () => waiting[1](page("Newer Result")));
    await act(async () => waiting[0](page("Older Result")));
    expect(host.textContent).toContain("Newer Result");
    expect(host.textContent).not.toContain("Older Result");
  });

  it("asks for confirmation before deactivating and shows the specific refusal", async () => {
    const calls = server((url, init) =>
      init.method === "POST" ? { status: 409, body: { code: "LAST_CLIENT_MANAGER" } } : undefined,
    );
    const host = await render();
    await click(button(host, "Deactivate"));
    expect(calls.some((c) => c.init.method === "POST")).toBe(false);
    expect(host.querySelector("[role=alertdialog]")?.textContent).toContain("Deactivate Marta Oliveira?");
    await click(button(host, "Confirm deactivation"));
    expect(calls.filter((c) => c.init.method === "POST").map((c) => c.url)).toEqual([
      "/api/v1/admin/accounts/s-marta/deactivation",
    ]);
    expect(host.querySelector("[role=alert]")?.textContent).toBe(
      "The organization must keep at least one active client manager.",
    );
  });

  it("saves roles and refreshes the list and the caller's own permissions", async () => {
    const calls = server((url, init) =>
      init.method === "PUT" ? { status: 200, body: { subject: "s-marta", roles: ["CLIENT_MANAGER"] } } : undefined,
    );
    const host = await render();
    const meBefore = calls.filter((c) => c.url === "/api/v1/me").length;
    const boxes = host.querySelectorAll("form[aria-label='Roles of Marta Oliveira'] input");
    // A client organization cannot hold the fleet manager role, so it is not offered even to an administrator.
    expect(boxes).toHaveLength(1);
    await click(boxes[0]);
    await click(button(host, "Save roles"));
    const put = calls.find((c) => c.init.method === "PUT")!;
    expect(put.url).toBe("/api/v1/admin/accounts/s-marta/roles");
    expect(JSON.parse(String(put.init.body))).toEqual({ roles: ["CLIENT_MANAGER"] });
    expect(calls.filter((c) => c.url === "/api/v1/me").length).toBe(meBefore + 1);
    expect(host.querySelector("[role=status]")?.textContent).toBe("Roles saved.");
  });
});

describe("the fleet manager's role search", () => {
  it("asks the search endpoint and offers no deactivation", async () => {
    const calls = server((url) =>
      url.startsWith("/api/v1/role-targets")
        ? { status: 200, body: { items: [marta], page: 0, size: 20, total: 1 } }
        : undefined,
    );
    const host = await render(RoleTargetsPanel);
    expect(calls.some((c) => c.url.startsWith("/api/v1/role-targets"))).toBe(false);
    const input = host.querySelector("input")!;
    await act(async () => {
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value")!.set!.call(input, "marta");
      input.dispatchEvent(new Event("input", { bubbles: true }));
    });
    await click(button(host, "Find"));
    expect(calls.map((c) => c.url)).toContain("/api/v1/role-targets?query=marta&page=0&size=20");
    expect(host.querySelector("form[aria-label='Roles of Marta Oliveira']")).not.toBeNull();
    // The search field's Info icon has no text; the text buttons are the ones an account offers.
    expect([...host.querySelectorAll("button")].map((b) => b.textContent).filter(Boolean)).toEqual([
      "Find",
      "Save roles",
    ]);
  });
});

describe("roles offered for an account", () => {
  const all = ["FLEET_MANAGER", "CLIENT_MANAGER", "TECHNICIAN"];
  it("are only those the account's organization can hold", () => {
    expect(rolesFor(all, "OPERATOR")).toEqual(["FLEET_MANAGER", "TECHNICIAN"]);
    expect(rolesFor(all, "CLIENT")).toEqual(["CLIENT_MANAGER"]);
    expect(rolesFor(all, null)).toEqual([]);
  });
});
