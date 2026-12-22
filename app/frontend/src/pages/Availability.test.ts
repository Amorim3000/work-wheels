import { act, createElement } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, describe, expect, it, vi } from "vitest";
import { AvailabilityCheck, batteryText, bookingStart, matchesSearchRequest, type SearchRequest } from "./Availability";
// REQ_WW-29 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

describe("availability booking handover", () => {
  it("preserves the now token so booking does not receive a past resolved instant", () => {
    expect(bookingStart("now", "2026-12-15T12:00:00Z")).toBe("now");
    expect(bookingStart("2026-12-16T12:00:00Z", "2026-12-16T12:00:00Z")).toBe("2026-12-16T12:00:00Z");
  });

  it("invalidates a booking handover when any searched input has changed", () => {
    const request = {
      hubId: "hub-a",
      type: "ELECTRIC_BIKE",
      start: "2026-12-16T14:00:00Z",
      durationMinutes: 30,
    };
    expect(matchesSearchRequest(request, request)).toBe(true);
    expect(matchesSearchRequest(request, { ...request, durationMinutes: 60 })).toBe(false);
    expect(matchesSearchRequest(request, { ...request, hubId: "hub-b" })).toBe(false);
    expect(matchesSearchRequest(request, { ...request, type: "CARGO_BIKE" })).toBe(false);
    expect(matchesSearchRequest(request, { ...request, start: "2026-12-16T15:00:00Z" })).toBe(false);
    expect(matchesSearchRequest(null, request)).toBe(false);
  });
});

describe("availability battery display", () => {
  it("hides stale and missing percentages", () => {
    expect(batteryText({ identifier: "EB-1", type: "ELECTRIC_BIKE", batteryPercent: 82, batteryUnknown: true })).toBe(
      "Battery unknown",
    );
    expect(batteryText({ identifier: "EB-1", type: "ELECTRIC_BIKE", batteryPercent: null, batteryUnknown: true })).toBe(
      "Battery unknown",
    );
  });
  it("shows a fresh percentage, including zero", () => {
    expect(batteryText({ identifier: "EB-1", type: "ELECTRIC_BIKE", batteryPercent: 0, batteryUnknown: false })).toBe(
      "0% battery",
    );
  });
});

describe("a refused availability check", () => {
  afterEach(() => vi.unstubAllGlobals());
  const ask = (durationMinutes: number): SearchRequest => ({
    hubId: "h1",
    type: "BIKE",
    start: "now",
    durationMinutes,
  });
  const refusal = () =>
    new Response(
      JSON.stringify({
        status: 422,
        code: "VALIDATION_FAILED",
        fields: [{ field: "durationMinutes", message: "Too long." }],
      }),
      { status: 422, headers: { "Content-Type": "application/problem+json" } },
    );

  async function mount(request: SearchRequest, onFieldErrors: (e: Record<string, string>) => void) {
    const host = document.createElement("div");
    document.body.appendChild(host);
    let root!: Root;
    const draw = (next: SearchRequest) =>
      root.render(
        createElement(AvailabilityCheck, { request: next, onUseHub: () => {}, onUseStart: () => {}, onFieldErrors }),
      );
    await act(async () => {
      root = createRoot(host);
      draw(request);
    });
    return { host, redraw: (next: SearchRequest) => act(async () => draw(next)) };
  }

  it("is dropped when the form changed before the answer came", async () => {
    let answer!: (r: Response) => void;
    vi.stubGlobal(
      "fetch",
      vi.fn(() => new Promise<Response>((resolve) => (answer = resolve))),
    );
    const errors: Record<string, string>[] = [];
    const { host, redraw } = await mount(ask(5000), (e) => errors.push(e));
    await act(async () => host.querySelector("button")!.click());
    await redraw(ask(30)); // corrected before the refusal arrives
    await act(async () => answer(refusal()));
    expect(errors.filter((e) => Object.keys(e).length)).toEqual([]);
    expect(host.querySelector('[role="alert"]')).toBeNull();
  });

  it("goes when the values it was about change", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => refusal()),
    );
    const errors: Record<string, string>[] = [];
    const { host, redraw } = await mount(ask(5000), (e) => errors.push(e));
    await act(async () => host.querySelector("button")!.click());
    expect(errors.at(-1)).toEqual({ durationMinutes: "Too long." });
    expect(host.querySelector('[role="alert"]')!.textContent).toBe("Check the highlighted fields.");
    await redraw(ask(30));
    expect(host.querySelector('[role="alert"]')).toBeNull();
  });
});
