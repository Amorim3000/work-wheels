let tokenOf: () => string | null = () => null;
let onUnauthorized: () => void = () => {};
export function setTokenProvider(token: () => string | null, unauthorized: () => void) { tokenOf = token; onUnauthorized = unauthorized; }

export class ApiError extends Error {
  /** `code` is the stable refusal code (extension member of the RFC 9457 problem+json body); `detail` is its human-readable text. */
  constructor(public status: number, public code: string, public detail?: string) { super(code); }
}

/** Bearer-token JSON client. 401 ends the session; 403 is surfaced to the caller as ACCESS_DENIED. */
export async function api<T>(path: string, init: { method?: string; body?: unknown } = {}): Promise<T> {
  const response = await fetch(path, {
    method: init.method ?? 'GET',
    headers: { ...(tokenOf() ? { Authorization: `Bearer ${tokenOf()}` } : {}), ...(init.body ? { 'Content-Type': 'application/json' } : {}) },
    body: init.body ? JSON.stringify(init.body) : undefined,
  });
  if (response.status === 401) { onUnauthorized(); throw new ApiError(401, 'UNAUTHENTICATED'); }
  const text = await response.text();
  const data = text ? JSON.parse(text) : null;
  if (!response.ok) throw new ApiError(response.status, data?.code ?? 'ERROR', data?.detail);
  return data as T;
}
