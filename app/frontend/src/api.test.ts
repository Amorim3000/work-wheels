import { afterEach, describe, expect, it, vi } from "vitest";
import { api, ApiError, setUnauthorizedHandler } from "./api";
import { forgetCsrfToken, startLogin, startLogout } from "./auth/bff";

type Reply = { status: number; body?: unknown };
/** Answers fetch calls in order; GET /api/v1/csrf is answered with a numbered token so refreshes are visible. */
function server(...replies: Reply[]) {
  let tokens = 0;
  const calls: { url: string; init: RequestInit }[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string, init: RequestInit = {}) => {
      calls.push({ url, init });
      if (url === "/api/v1/csrf")
        return new Response(JSON.stringify({ headerName: "X-XSRF-TOKEN", token: `token-${++tokens}` }), {
          status: 200,
        });
      const reply = replies.shift() ?? { status: 200 };
      return new Response(JSON.stringify(reply.body ?? {}), { status: reply.status });
    }),
  );
  return {
    calls,
    api: () => calls.filter((c) => c.url !== "/api/v1/csrf"),
    csrf: () => calls.filter((c) => c.url === "/api/v1/csrf"),
  };
}
const header = (init: RequestInit, name: string) => (init.headers as Record<string, string>)[name];

afterEach(() => {
  vi.unstubAllGlobals();
  forgetCsrfToken();
  document.body.innerHTML = "";
  setUnauthorizedHandler(() => {});
  vi.restoreAllMocks();
});

describe("api (session cookie client)", () => {
  it("authenticates with the same-origin cookie, never sends a bearer token and needs no CSRF token to read", async () => {
    const s = server({ status: 200, body: { ok: true } });
    await api("/api/v1/me");
    expect(s.csrf()).toHaveLength(0);
    const init = s.api()[0].init;
    expect(init.credentials).toBe("same-origin");
    expect(Object.keys(init.headers as Record<string, string>).map((h) => h.toLowerCase())).not.toContain(
      "authorization",
    );
  });

  it("fetches the CSRF token lazily, caches it, and sends it on mutations only", async () => {
    const s = server({ status: 201 }, { status: 201 });
    await api("/api/v1/organizations", { method: "POST", body: { name: "A" } });
    await api("/api/v1/organizations", { method: "POST", body: { name: "B" } });
    expect(s.csrf()).toHaveLength(1);
    expect(s.api().map((c) => header(c.init, "X-XSRF-TOKEN"))).toEqual(["token-1", "token-1"]);
    expect(header(s.api()[0].init, "Content-Type")).toBe("application/json");
  });

  it("refreshes a stale token once and retries the call", async () => {
    const s = server({ status: 403, body: { code: "CSRF_TOKEN_REQUIRED" } }, { status: 201, body: { id: 1 } });
    await expect(api("/api/v1/organizations", { method: "POST", body: {} })).resolves.toEqual({ id: 1 });
    expect(s.api().map((c) => header(c.init, "X-XSRF-TOKEN"))).toEqual(["token-1", "token-2"]);
  });

  it("does not retry more than once", async () => {
    const s = server(
      { status: 403, body: { code: "CSRF_TOKEN_REQUIRED" } },
      { status: 403, body: { code: "CSRF_TOKEN_REQUIRED" } },
    );
    await expect(api("/api/v1/organizations", { method: "POST", body: {} })).rejects.toMatchObject({
      status: 403,
      code: "CSRF_TOKEN_REQUIRED",
    });
    expect(s.api()).toHaveLength(2);
  });

  it("reports 401 to the session and other 403s to the caller without retrying", async () => {
    const unauthorized = vi.fn();
    setUnauthorizedHandler(unauthorized);
    server({ status: 401 });
    await expect(api("/api/v1/me")).rejects.toMatchObject({ status: 401 });
    expect(unauthorized).toHaveBeenCalledOnce();
    const s = server({ status: 403, body: { code: "ACCESS_DENIED" } });
    await expect(api("/api/v1/vehicles", { method: "POST", body: {} })).rejects.toEqual(
      expect.objectContaining({ status: 403, code: "ACCESS_DENIED" }),
    );
    expect(s.api()).toHaveLength(1);
    expect(unauthorized).toHaveBeenCalledOnce();
    expect(new ApiError(500, "X").code).toBe("X");
  });

  it("retains validated field errors for form feedback", async () => {
    server({
      status: 422,
      body: {
        code: "VALIDATION_FAILED",
        fields: [
          { field: "start", message: "must not be in the past" },
          { field: 4, message: "invalid" },
        ],
      },
    });
    await expect(api("/api/v1/availability")).rejects.toMatchObject({
      code: "VALIDATION_FAILED",
      fields: [{ field: "start", message: "must not be in the past" }],
    });
  });

  it("reports the status of a non-JSON error page instead of failing to parse it", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => new Response("<html><body>502 Bad Gateway</body></html>", { status: 502 })),
    );
    await expect(api("/api/v1/me")).rejects.toEqual(expect.objectContaining({ status: 502, code: "ERROR" }));
  });

  it("preserves validation fields and booking alternatives from refusal responses", async () => {
    const body = {
      code: "OVERLAP",
      fields: [{ field: "start", message: "too soon" }],
      alternatives: {
        nextFreeStart: { start: "2030-01-01T10:00:00Z", end: "2030-01-01T10:30:00Z", vehicleCount: 1 },
        otherHubs: [{ hubId: "hub-2", name: "North", distanceMeters: 500, vehicleCount: 2 }],
      },
    };
    server({ status: 409, body });
    await expect(api("/api/v1/bookings", { method: "POST", body: {} })).rejects.toMatchObject({
      status: 409,
      code: "OVERLAP",
      fields: body.fields,
      alternatives: body.alternatives,
    });
  });

  it("rejects a successful status whose body is not JSON instead of returning it as data", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => new Response("<html>index</html>", { status: 200 })),
    );
    await expect(api("/api/v1/me")).rejects.toEqual(expect.objectContaining({ status: 200, code: "INVALID_RESPONSE" }));
  });

  it("does not remember a failed token request", async () => {
    let first = true;
    vi.stubGlobal(
      "fetch",
      vi.fn(async (url: string) => {
        if (url === "/api/v1/csrf") {
          if (first) {
            first = false;
            return new Response("{}", { status: 500 });
          }
          return new Response(JSON.stringify({ headerName: "X-XSRF-TOKEN", token: "ok" }), { status: 200 });
        }
        return new Response("{}", { status: 201 });
      }),
    );
    await expect(api("/api/v1/organizations", { method: "POST", body: {} })).rejects.toThrow();
    await expect(api("/api/v1/organizations", { method: "POST", body: {} })).resolves.toEqual({});
  });
});

describe("backend-for-frontend navigation", () => {
  it("signs in by navigating to the backend authorization endpoint", () => {
    const navigate = vi.fn();
    startLogin(navigate);
    expect(navigate).toHaveBeenCalledWith("/oauth2/authorization/authentik");
  });

  it("signs out with a form POST that carries a freshly fetched CSRF token", async () => {
    const s = server();
    const submit = vi.spyOn(HTMLFormElement.prototype, "submit").mockImplementation(() => {});
    await startLogout();
    const form = document.querySelector("form")!;
    expect(form.method).toBe("post");
    expect(form.getAttribute("action")).toBe("/logout");
    expect((form.querySelector("input[name=_csrf]") as HTMLInputElement).value).toBe("token-1");
    expect(submit).toHaveBeenCalledOnce();
    expect(document.cookie).toBe("");
  });
});
