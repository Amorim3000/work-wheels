import { act, createElement } from "react";
import { createRoot } from "react-dom/client";
import { afterEach, describe, expect, it, vi } from "vitest";
import { DepartmentUsagePanel, type DepartmentUsage } from "./DepartmentUsage";
import { periodText, presetRange } from "./departmentUsageFormat";
// REQ_WW-24 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

const row = (name: string, usage: number, quota: number, state: "BELOW" | "FULL" | "OVER" | "NO_CAPACITY") => ({
  departmentId: name,
  name,
  usage,
  effectiveQuota: quota,
  configuredQuota: name === "Laboratory" ? 5 : quota,
  percentage: quota === 0 ? null : Math.round((usage * 1000) / quota) / 10,
  state,
});

const answer: DepartmentUsage = {
  asOf: "2026-12-07T10:00:00Z",
  current: {
    available: true,
    departments: [
      row("General", 0, 0, "NO_CAPACITY"),
      row("Laboratory", 4, 4, "FULL"),
      row("Logistics", 4, 3, "OVER"),
      row("Pharmacy", 1, 5, "BELOW"),
    ],
  },
  historical: {
    available: true,
    departments: [{ departmentId: "p", name: "Pharmacy", vehicleSeconds: 16200, completedTrips: 3 }],
  },
};

function server(status: number, body: unknown) {
  const urls: string[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string) => {
      urls.push(url);
      return new Response(JSON.stringify(body), { status });
    }),
  );
  return urls;
}

async function render() {
  const host = document.createElement("div");
  document.body.appendChild(host);
  await act(async () => createRoot(host).render(createElement(DepartmentUsagePanel)));
  return host;
}

const cells = (host: HTMLElement, table: number) =>
  Array.from(host.querySelectorAll("table")[table].querySelectorAll("tbody tr")).map((tr) =>
    Array.from(tr.children).map((cell) => cell.textContent),
  );

afterEach(() => {
  vi.unstubAllGlobals();
  vi.useRealTimers();
  document.body.innerHTML = "";
});

describe("department usage periods (WW-24)", () => {
  // 23:30 UTC on 30 June is already 1 July in Lisbon.
  const now = new Date("2026-06-30T23:30:00Z");

  it.each([
    ["LAST_7_DAYS", "2026-06-25", "2026-07-02"],
    ["LAST_30_DAYS", "2026-06-02", "2026-07-02"],
    ["THIS_MONTH", "2026-07-01", "2026-07-02"],
    ["LAST_MONTH", "2026-06-01", "2026-07-01"],
  ] as const)("%s is in Lisbon days with an exclusive end", (preset, from, to) => {
    expect(presetRange(preset, now)).toEqual({ from, to });
  });

  it("states both included days", () => {
    expect(periodText({ from: "2025-12-01", to: "2026-01-01" })).toBe("1 Dec 2025 – 31 Dec 2025 (Europe/Lisbon)");
  });
});

describe("department usage panel (WW-24)", () => {
  it("shows usage, quota, percentage and the state in words, and the history apart", async () => {
    server(200, answer);
    const host = await render();

    expect(cells(host, 0)).toEqual([
      ["General", "0 / 0", "—", "– No capacity"],
      ["Laboratory", "4 / 4 (configured 5)", " 100 %", "! Full quota"],
      ["Logistics", "4 / 3", " 133.3 %", "‼ Over quota"],
      ["Pharmacy", "1 / 5", " 20 %", "✓ Below quota"],
    ]);
    expect(cells(host, 1)).toEqual([["Pharmacy", "4.5", "3"]]);
    expect(host.textContent).toContain("Recovered (unreturned) trips are not included.");
    // The bar is full, never longer than the quota.
    expect(host.querySelector('progress[aria-label="Logistics quota in use"]')?.getAttribute("value")).toBe("3");
  });

  it("asks for last month by default", async () => {
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(new Date("2026-12-07T10:00:00Z"));
    const urls = server(200, answer);
    await render();

    expect(urls).toEqual(["/api/v1/department-usage?from=2026-11-01&to=2026-12-01"]);
  });

  it("says an unavailable section is unavailable and shows no number for it", async () => {
    server(200, { asOf: answer.asOf, current: { available: false }, historical: answer.historical });
    const host = await render();

    expect(host.querySelectorAll("table")).toHaveLength(1);
    expect(host.textContent).toContain("Unavailable — try again later.");
    expect(cells(host, 0)).toEqual([["Pharmacy", "4.5", "3"]]);
  });

  it("says the view is unavailable when the request fails", async () => {
    server(503, {});
    const host = await render();

    expect(host.querySelector('[role="alert"]')?.textContent).toBe("Unavailable — try again later.");
    expect(host.querySelector("table")).toBeNull();
  });

  it("sends a custom range with the day after the last one, on submit", async () => {
    const urls = server(200, answer);
    const host = await render();
    const set = async (element: HTMLInputElement | HTMLSelectElement, value: string) => {
      const proto = element instanceof HTMLSelectElement ? HTMLSelectElement.prototype : HTMLInputElement.prototype;
      await act(async () => {
        Object.getOwnPropertyDescriptor(proto, "value")!.set!.call(element, value);
        element.dispatchEvent(new Event(element instanceof HTMLSelectElement ? "change" : "input", { bubbles: true }));
      });
    };

    await set(host.querySelector("select")!, "CUSTOM");
    const [first, last] = Array.from(host.querySelectorAll<HTMLInputElement>('input[type="date"]'));
    await set(first, "2026-10-01");
    await set(last, "2026-10-25");
    expect(urls).toHaveLength(1);
    await act(async () => {
      host.querySelector("form")!.dispatchEvent(new Event("submit", { bubbles: true, cancelable: true }));
    });

    expect(urls.at(-1)).toBe("/api/v1/department-usage?from=2026-10-01&to=2026-10-26");
  });
});

describe("department usage after a period change (WW-24)", () => {
  /** The first call answers at once; the second is answered by the returned function. */
  function twoCalls() {
    let second!: (status: number, body: unknown) => void;
    let calls = 0;
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => {
        if (++calls === 1) return new Response(JSON.stringify(answer), { status: 200 });
        return new Promise<Response>((resolve) => {
          second = (status, body) => resolve(new Response(JSON.stringify(body), { status }));
        });
      }),
    );
    return async (status: number, body: unknown) => {
      await act(async () => second(status, body));
    };
  }

  async function changePeriod(host: HTMLElement) {
    const select = host.querySelector("select")!;
    await act(async () => {
      select.value = "LAST_7_DAYS";
      select.dispatchEvent(new Event("change", { bubbles: true }));
    });
  }

  it("never shows the figures of the previous period under the new one", async () => {
    twoCalls();
    const host = await render();
    await changePeriod(host);

    expect(host.textContent).not.toContain("4.5");
    expect(host.textContent).toContain("Loading");
    // The current usage does not depend on the period.
    expect(cells(host, 0)).toHaveLength(4);
  });

  it("keeps the current usage when the new period is refused", async () => {
    const respond = twoCalls();
    const host = await render();
    await changePeriod(host);
    await respond(422, { code: "VALIDATION_FAILED", fields: [{ field: "to", message: "is in the future" }] });

    expect(host.querySelector('[role="alert"]')!.textContent).toBe("The period is not valid: to is in the future.");
    expect(cells(host, 0)).toHaveLength(4);
    expect(host.querySelectorAll("table")).toHaveLength(1);
    expect(host.textContent).not.toContain("Loading");
  });
});
