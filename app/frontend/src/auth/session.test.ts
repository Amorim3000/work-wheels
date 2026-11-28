import { createElement } from "react";
import { act } from "react";
import { createRoot } from "react-dom/client";
import { afterEach, describe, expect, it, vi } from "vitest";
import { SessionProvider, useSession } from "./session";

(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

type Seen = { status: string; notice: string | null; signedInWithoutMembership: boolean };

/** Renders the provider against a stubbed /api/v1/me reply and returns what the session exposes once it settles. */
async function sessionFor(reply: () => Promise<Response>): Promise<Seen> {
  vi.stubGlobal("fetch", vi.fn(reply));
  let seen: Seen | null = null;
  function Probe() {
    const s = useSession();
    seen = { status: s.status, notice: s.notice, signedInWithoutMembership: s.signedInWithoutMembership };
    return null;
  }
  const root = createRoot(document.createElement("div"));
  await act(async () => {
    root.render(createElement(SessionProvider, null, createElement(Probe)));
  });
  await act(async () => {
    await new Promise((r) => setTimeout(r, 0));
  });
  act(() => root.unmount());
  return seen!;
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("session start (/api/v1/me)", () => {
  it("reports a missing membership only for 403", async () => {
    const s = await sessionFor(async () => new Response(JSON.stringify({ code: "ACCESS_DENIED" }), { status: 403 }));
    expect(s.status).toBe("anonymous");
    expect(s.notice).toMatch(/not provisioned/);
    expect(s.signedInWithoutMembership).toBe(true);
  });

  it("treats 401 as simply signed out", async () => {
    const s = await sessionFor(async () => new Response("", { status: 401 }));
    expect(s.status).toBe("anonymous");
    expect(s.notice).toBeNull();
  });

  it.each([
    ["a proxy HTML error page", async () => new Response("<html>502 Bad Gateway</html>", { status: 502 })],
    ["a server error", async () => new Response(JSON.stringify({ code: "ERROR" }), { status: 500 })],
    [
      "a network failure",
      async () => {
        throw new TypeError("Failed to fetch");
      },
    ],
    ["a success that is not JSON", async () => new Response("<html>index</html>", { status: 200 })],
  ])("does not blame the account for %s", async (_label, reply) => {
    const s = await sessionFor(reply as () => Promise<Response>);
    expect(s.status).toBe("anonymous");
    expect(s.notice).toMatch(/temporarily unavailable/);
    expect(s.notice).not.toMatch(/not provisioned/);
    expect(s.signedInWithoutMembership).toBe(false);
  });
});
