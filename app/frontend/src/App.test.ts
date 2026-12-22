import { act, createElement } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, describe, expect, it, vi } from "vitest";
import App from "./App";
// REQ_WW-85 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

let root: Root | null = null;

/** The sign-in page at this address, for a browser that holds no session. */
async function loginPageAt(address: string) {
  window.history.replaceState({}, "", address);
  vi.stubGlobal(
    "fetch",
    vi.fn(async () => new Response("", { status: 401 })),
  );
  const host = document.createElement("div");
  root = createRoot(host);
  await act(async () => {
    root!.render(createElement(App));
  });
  await act(async () => {
    await new Promise((r) => setTimeout(r, 0));
  });
  return host;
}

afterEach(() => {
  act(() => root?.unmount());
  root = null;
  vi.unstubAllGlobals();
  window.history.replaceState({}, "", "/");
});

// WW-85 AC5: a refused sign-in (deactivated account, failed callback) ends at /login?error.
describe("sign-in page after a refused sign-in", () => {
  it("says that the sign-in failed, without the reason, and offers to sign in again", async () => {
    const page = await loginPageAt("/login?error");

    const alert = page.querySelector('[role="alert"]');
    expect(alert?.textContent).toMatch(/could not sign you in/i);
    expect(alert?.textContent).toMatch(/administrator/i);
    expect(alert?.textContent).not.toMatch(/deactivat/i);
    expect(page.querySelector("button")?.textContent).toBe("Sign in");
  });

  it("shows no error on an ordinary visit", async () => {
    const page = await loginPageAt("/login");

    expect(page.querySelector('[role="alert"]')).toBeNull();
  });
});
