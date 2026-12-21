import { createElement } from "react";
import { act } from "react";
import { createRoot } from "react-dom/client";
import { afterEach, describe, expect, it, vi } from "vitest";
import { DepartmentsPanel, placementBody, refusalText, type Department, type Member } from "./Departments";
// REQ_WW-22 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

const general: Department = { id: "d1", name: "General", isDefault: true };
const cardiology: Department = { id: "d2", name: "Cardiology", isDefault: false };
const marta: Member = {
  subject: "s-marta",
  name: "Marta Oliveira",
  email: "marta@example.test",
  departmentId: "d1",
  departmentName: "General",
  roles: ["EMPLOYEE"],
  status: "ACTIVE",
};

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
  await act(async () => createRoot(host).render(createElement(DepartmentsPanel)));
  return host;
}

async function submit(form: HTMLFormElement) {
  await act(async () => {
    form.dispatchEvent(new Event("submit", { bubbles: true, cancelable: true }));
  });
}

afterEach(() => {
  vi.unstubAllGlobals();
  document.body.innerHTML = "";
});

describe("client manager departments and members (WW-22)", () => {
  it("lists the departments with the default marked and each member with roles and status", async () => {
    server({ status: 200, body: [cardiology, general] }, { status: 200, body: [marta] });
    const host = await render();
    const items = Array.from(host.querySelectorAll('[aria-label="Departments"] li')).map((li) => li.textContent);
    expect(items).toEqual(["Cardiology ", "General (default)"]);
    const row = host.querySelector("tbody tr")!;
    expect(row.querySelector("th")!.textContent).toBe("Marta Oliveira");
    expect(
      Array.from(row.querySelectorAll("td"))
        .slice(0, 3)
        .map((c) => c.textContent),
    ).toEqual(["marta@example.test", "EMPLOYEE", "active"]);
  });

  it("explains a duplicate department name in an alert", async () => {
    server(
      { status: 200, body: [general] },
      { status: 200, body: [] },
      { status: 409, body: { code: "DEPARTMENT_EXISTS" } },
    );
    const host = await render();
    await submit(host.querySelector('form[aria-label="Create a department"]') as HTMLFormElement);
    expect(host.querySelector('[role="alert"]')!.textContent).toBe("A department with this name already exists.");
  });

  it("sends the department and only the employee role, never another role", async () => {
    const calls = server(
      { status: 200, body: [general, cardiology] },
      { status: 200, body: [{ ...marta, roles: ["CLIENT_MANAGER", "EMPLOYEE"] }] },
      { status: 200, body: marta },
    );
    const host = await render();
    await submit(host.querySelector('form[aria-label="Placement of Marta Oliveira"]') as HTMLFormElement);
    const put = calls.find((c) => c.init.method === "PUT")!;
    expect(put.url).toBe("/api/v1/memberships/s-marta");
    expect(JSON.parse(String(put.init.body))).toEqual({ departmentId: "d1", roles: ["EMPLOYEE"] });
  });

  it("keeps a deactivated member read-only", async () => {
    server({ status: 200, body: [general] }, { status: 200, body: [{ ...marta, status: "DEACTIVATED" }] });
    const host = await render();
    const form = host.querySelector('form[aria-label="Placement of Marta Oliveira"]')!;
    expect((form.querySelector("button") as HTMLButtonElement).disabled).toBe(true);
    expect((form.querySelector("select") as HTMLSelectElement).disabled).toBe(true);
  });

  it("shows loading instead of an empty list, creates once on a double press and announces the change", async () => {
    const calls = server({ status: 200, body: [general] }, { status: 200, body: [] }, { status: 201, body: general });
    const changed = vi.fn();
    const host = document.createElement("div");
    document.body.appendChild(host);
    act(() => createRoot(host).render(createElement(DepartmentsPanel, { onChanged: changed })));
    expect(host.textContent).toContain("Loading departments…");
    await act(async () => {});
    const form = host.querySelector('form[aria-label="Create a department"]') as HTMLFormElement;
    await act(async () => {
      for (let i = 0; i < 2; i++) form.dispatchEvent(new Event("submit", { bubbles: true, cancelable: true }));
    });
    expect(calls.filter((c) => c.init.method === "POST")).toHaveLength(1);
    expect(changed).toHaveBeenCalledTimes(1);
  });

  it("maps every refusal code of the contract to a message and falls back for unknown codes", () => {
    for (const code of [
      "DEPARTMENT_EXISTS",
      "MEMBER_NOT_FOUND",
      "DEPARTMENT_NOT_FOUND",
      "TARGET_NOT_ALLOWED",
      "ACCOUNT_DEACTIVATED",
      "LAST_ROLE",
      "LAST_CLIENT_MANAGER",
      "ACTIVE_TRIP",
    ])
      expect(refusalText(code)).not.toBe("The change could not be saved.");
    expect(refusalText("SOMETHING_ELSE")).toBe("The change could not be saved.");
    expect(placementBody("d9", false)).toEqual({ departmentId: "d9", roles: [] });
  });

  it("blocks saving placement when the member has no department yet", async () => {
    const calls: { url: string; init: RequestInit }[] = [];
    vi.stubGlobal(
      "fetch",
      vi.fn(async (url: string, init: RequestInit = {}) => {
        calls.push({ url, init });
        const json = (body: unknown) => new Response(JSON.stringify(body), { status: 200 });
        if (url === "/api/v1/departments") return json([{ id: "d1", name: "General", isDefault: true }]);
        if (url === "/api/v1/memberships")
          return json([
            {
              subject: "s1",
              name: "Ana",
              email: "ana@example.com",
              departmentId: null,
              departmentName: null,
              roles: ["EMPLOYEE"],
              status: "ACTIVE",
            },
          ]);
        return json({});
      }),
    );
    const host = document.createElement("div");
    document.body.appendChild(host);
    await act(async () => createRoot(host).render(createElement(DepartmentsPanel)));
    const form = host.querySelector('form[aria-label="Placement of Ana"]') as HTMLFormElement;
    expect((form.querySelector("select") as HTMLSelectElement).value).toBe("");
    await act(async () => {
      form.dispatchEvent(new Event("submit", { bubbles: true, cancelable: true }));
    });
    expect(form.querySelector('[role="alert"]')!.textContent).toBe("Select a department.");
    expect(calls.filter((c) => c.init.method === "PUT")).toHaveLength(0);
  });
});
