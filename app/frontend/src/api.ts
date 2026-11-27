import { csrfToken } from './auth/bff';

let onUnauthorized: () => void = () => {};
export function setUnauthorizedHandler(unauthorized: () => void) { onUnauthorized = unauthorized; }

export class ApiError extends Error {
  constructor(public status: number, public code: string) { super(code); }
}

const SAFE = new Set(['GET', 'HEAD', 'OPTIONS']);

async function read(response: Response) {
  const text = await response.text();
  return text ? JSON.parse(text) : null;
}

/**
 * Same-origin JSON client authenticated by the session cookie. Mutations carry the session's CSRF token; if the backend says it is
 * stale (CSRF_TOKEN_REQUIRED) the token is fetched again and the call retried once. 401 ends the session; 403 is surfaced to the caller.
 */
export async function api<T>(path: string, init: { method?: string; body?: unknown } = {}): Promise<T> {
  const method = init.method ?? 'GET';
  const mutating = !SAFE.has(method);
  const send = async (refresh: boolean) => {
    const csrf = mutating ? await csrfToken(refresh) : null;
    return fetch(path, {
      method,
      credentials: 'same-origin',
      headers: { Accept: 'application/json', ...(init.body ? { 'Content-Type': 'application/json' } : {}), ...(csrf ? { [csrf.headerName]: csrf.token } : {}) },
      body: init.body ? JSON.stringify(init.body) : undefined,
    });
  };
  let response = await send(false);
  let data = await read(response);
  if (mutating && response.status === 403 && data?.code === 'CSRF_TOKEN_REQUIRED') {
    response = await send(true);
    data = await read(response);
  }
  if (response.status === 401) { onUnauthorized(); throw new ApiError(401, 'UNAUTHENTICATED'); }
  if (!response.ok) throw new ApiError(response.status, data?.code ?? 'ERROR');
  return data as T;
}
