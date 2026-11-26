import { csrfToken } from './auth/bff';

let onUnauthorized: () => void = () => {};
export function setUnauthorizedHandler(unauthorized: () => void) { onUnauthorized = unauthorized; }

export class ApiError extends Error {
  /** `code` is the stable refusal code (extension member of the RFC 9457 problem+json body); `detail` is its human-readable text. */
  constructor(public status: number, public code: string, public detail?: string) { super(code); }
}

const SAFE = new Set(['GET', 'HEAD', 'OPTIONS']);

/** Same-origin JSON client authenticated by the session cookie. Mutations echo the CSRF cookie in X-XSRF-TOKEN. 401 ends the session; 403 is surfaced to the caller. */
export async function api<T>(path: string, init: { method?: string; body?: unknown } = {}): Promise<T> {
  const method = init.method ?? 'GET';
  const response = await fetch(path, {
    method,
    credentials: 'same-origin',
    headers: { Accept: 'application/json', ...(init.body ? { 'Content-Type': 'application/json' } : {}), ...(SAFE.has(method) ? {} : { 'X-XSRF-TOKEN': csrfToken() }) },
    body: init.body ? JSON.stringify(init.body) : undefined,
  });
  if (response.status === 401) { onUnauthorized(); throw new ApiError(401, 'UNAUTHENTICATED'); }
  const text = await response.text();
  const data = text ? JSON.parse(text) : null;
  if (!response.ok) throw new ApiError(response.status, data?.code ?? 'ERROR', data?.detail);
  return data as T;
}
