import { afterEach, describe, expect, it, vi } from 'vitest';
import { api, ApiError, setUnauthorizedHandler } from './api';
import { csrfToken, startLogin, startLogout } from './auth/bff';

function respond(status: number, body: unknown = {}) {
  const fetchMock = vi.fn(async () => new Response(JSON.stringify(body), { status }));
  vi.stubGlobal('fetch', fetchMock);
  return fetchMock;
}
const sentInit = (fetchMock: ReturnType<typeof respond>) => (fetchMock.mock.calls[0] as unknown as [string, RequestInit])[1];

afterEach(() => { vi.unstubAllGlobals(); document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/'; document.body.innerHTML = ''; setUnauthorizedHandler(() => {}); });

describe('api (session cookie client)', () => {
  it('authenticates with the same-origin cookie and never sends a bearer token', async () => {
    const fetchMock = respond(200, { ok: true });
    await api('/api/v1/me');
    const init = sentInit(fetchMock);
    expect(init.credentials).toBe('same-origin');
    expect(Object.keys(init.headers as Record<string, string>).map((h) => h.toLowerCase())).not.toContain('authorization');
  });

  it('echoes the CSRF cookie in X-XSRF-TOKEN on mutations only', async () => {
    document.cookie = 'XSRF-TOKEN=abc%2B123; path=/';
    const get = respond(200);
    await api('/api/v1/vehicles');
    expect((sentInit(get).headers as Record<string, string>)['X-XSRF-TOKEN']).toBeUndefined();
    const post = respond(201, { id: 1 });
    await api('/api/v1/vehicles', { method: 'POST', body: { identifier: 'X' } });
    const headers = sentInit(post).headers as Record<string, string>;
    expect(headers['X-XSRF-TOKEN']).toBe('abc+123');
    expect(headers['Content-Type']).toBe('application/json');
  });

  it('reports 401 to the session and 403 to the caller', async () => {
    const unauthorized = vi.fn();
    setUnauthorizedHandler(unauthorized);
    respond(401);
    await expect(api('/api/v1/me')).rejects.toMatchObject({ status: 401 });
    expect(unauthorized).toHaveBeenCalledOnce();
    respond(403, { code: 'ACCESS_DENIED' });
    await expect(api('/api/v1/vehicles')).rejects.toEqual(expect.objectContaining({ status: 403, code: 'ACCESS_DENIED' }));
    expect(unauthorized).toHaveBeenCalledOnce();
    expect(new ApiError(500, 'X').code).toBe('X');
  });
});

describe('backend-for-frontend navigation', () => {
  it('signs in by navigating to the backend authorization endpoint', () => {
    const navigate = vi.fn();
    startLogin(navigate);
    expect(navigate).toHaveBeenCalledWith('/oauth2/authorization/authentik');
  });

  it('signs out with a form POST that carries the CSRF token', () => {
    document.cookie = 'XSRF-TOKEN=tok-1; path=/';
    const submit = vi.spyOn(HTMLFormElement.prototype, 'submit').mockImplementation(() => {});
    startLogout();
    const form = document.querySelector('form')!;
    expect(form.method).toBe('post');
    expect(form.getAttribute('action')).toBe('/logout');
    expect((form.querySelector('input[name=_csrf]') as HTMLInputElement).value).toBe('tok-1');
    expect(submit).toHaveBeenCalledOnce();
  });

  it('reads an absent CSRF cookie as empty', () => {
    expect(csrfToken('a=1; b=2')).toBe('');
  });
});
