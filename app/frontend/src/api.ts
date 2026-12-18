import { csrfToken } from "./auth/bff";

let onUnauthorized: () => void = () => {};
export function setUnauthorizedHandler(unauthorized: () => void) {
  onUnauthorized = unauthorized;
}

/** One invalid field of a 422 VALIDATION_FAILED problem (the `fields` extension member). */
export interface FieldError {
  field: string;
  message: string;
}

export class ApiError extends Error {
  constructor(
    public status: number,
    public code: string,
    /** 422 VALIDATION_FAILED: every invalid field (ADR 0016). */
    public fields: FieldError[] = [],
    /** WW-30: what else could be booked, sent with a refused booking. */
    public alternatives?: unknown,
    /** The whole problem document, for its extension members (for example `currentState`). */
    public problem: Record<string, unknown> = {},
  ) {
    super(code);
  }
}

const SAFE = new Set(["GET", "HEAD", "OPTIONS"]);

const UNPARSEABLE = Symbol("unparseable");

/** The body as JSON, null when empty, UNPARSEABLE when not JSON (e.g. a proxy's HTML error page), so the status decides the outcome. */
async function read(response: Response) {
  const text = await response.text();
  if (!text) return null;
  try {
    return JSON.parse(text);
  } catch {
    return UNPARSEABLE;
  }
}
const codeOf = (data: unknown) =>
  data && typeof data === "object" && "code" in data ? String((data as { code: unknown }).code) : null;
const fieldsOf = (data: unknown): FieldError[] =>
  data && typeof data === "object" && Array.isArray((data as { fields?: unknown }).fields)
    ? (data as { fields: unknown[] }).fields.filter(
        (f): f is FieldError =>
          !!f && typeof (f as FieldError).field === "string" && typeof (f as FieldError).message === "string",
      )
    : [];

/**
 * Same-origin JSON client authenticated by the session cookie. Mutations carry the session's CSRF token; if the backend says it is
 * stale (CSRF_TOKEN_REQUIRED) the token is fetched again and the call retried once. 401 ends the session; 403 is surfaced to the caller.
 */
export async function api<T>(
  path: string,
  init: { method?: string; body?: unknown; headers?: Record<string, string> } = {},
): Promise<T> {
  const method = init.method ?? "GET";
  const mutating = !SAFE.has(method);
  const send = async (refresh: boolean) => {
    const csrf = mutating ? await csrfToken(refresh) : null;
    return fetch(path, {
      method,
      credentials: "same-origin",
      headers: {
        Accept: "application/json",
        ...(init.body ? { "Content-Type": "application/json" } : {}),
        ...(csrf ? { [csrf.headerName]: csrf.token } : {}),
        ...(init.headers ?? {}),
      },
      body: init.body ? JSON.stringify(init.body) : undefined,
    });
  };
  let response = await send(false);
  let data = await read(response);
  if (mutating && response.status === 403 && codeOf(data) === "CSRF_TOKEN_REQUIRED") {
    response = await send(true);
    data = await read(response);
  }
  if (response.status === 401) {
    onUnauthorized();
    throw new ApiError(401, "UNAUTHENTICATED");
  }
  if (!response.ok) {
    const problem = data && typeof data === "object" ? (data as Record<string, unknown>) : {};
    throw new ApiError(response.status, codeOf(data) ?? "ERROR", fieldsOf(data), problem.alternatives, problem);
  }
  // A success that is not JSON (a misrouted or misbehaving proxy) must not reach callers as if it were data.
  if (data === UNPARSEABLE) throw new ApiError(response.status, "INVALID_RESPONSE");
  return data as T;
}
