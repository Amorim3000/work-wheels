import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { authorizeUrl, completeCallback, ORIGIN, renewSilently } from './oidc';

const b64 = (o: object) => btoa(JSON.stringify(o)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
const jwt = (claims: object) => `${b64({ alg: 'RS256' })}.${b64(claims)}.sig`;
const ISSUER = `${ORIGIN}/application/o/work-wheels/`;
const future = () => Math.floor(Date.now() / 1000) + 600;

/** Starts a login, returning the state and nonce the app generated (what a real redirect would carry). */
async function begin() {
  const url = new URL(await authorizeUrl('/app/fleet', 'redirect'));
  return { state: url.searchParams.get('state')!, nonce: url.searchParams.get('nonce')!, url };
}

function tokenEndpoint(idClaims: object, status = 200) {
  const fetchMock = vi.fn(async () => new Response(JSON.stringify({ id_token: jwt(idClaims), access_token: jwt({ exp: future() }) }), { status }));
  vi.stubGlobal('fetch', fetchMock);
  return fetchMock;
}
const good = (nonce: string, over: object = {}) => ({ iss: ISSUER, aud: 'work-wheels-api', sub: 'u-1', nonce, exp: future(), ...over });

beforeEach(() => sessionStorage.clear());
afterEach(() => vi.unstubAllGlobals());

describe('authorization request', () => {
  it('uses code + S256 PKCE with state and nonce, and no secret', async () => {
    const { url, state, nonce } = await begin();
    expect(url.searchParams.get('response_type')).toBe('code');
    expect(url.searchParams.get('code_challenge_method')).toBe('S256');
    expect(url.searchParams.get('code_challenge')).toMatch(/^[A-Za-z0-9_-]{43}$/);
    expect(state.length).toBeGreaterThan(20);
    expect(nonce.length).toBeGreaterThan(20);
    expect(url.searchParams.has('client_secret')).toBe(false);
  });
  it('silent mode asks for prompt=none', async () => {
    expect(new URL(await authorizeUrl('/', 'silent')).searchParams.get('prompt')).toBe('none');
  });
});

describe('callback validation', () => {
  it('accepts a valid response and returns the tokens and return path', async () => {
    const { state, nonce } = await begin();
    const fetchMock = tokenEndpoint(good(nonce));
    const result = await completeCallback(`?code=abc&state=${state}`);
    expect(result.error).toBeUndefined();
    expect(result.tokens?.subject).toBe('u-1');
    expect(result.returnTo).toBe('/app/fleet');
    const body = (fetchMock.mock.calls[0] as unknown as [string, { body: URLSearchParams }])[1].body;
    expect(body.get('code_verifier')).toBeTruthy();
  });
  it('rejects an unknown state without calling the token endpoint', async () => {
    const fetchMock = tokenEndpoint({});
    expect((await completeCallback('?code=abc&state=forged')).error).toBe('invalid_state');
    expect(fetchMock).not.toHaveBeenCalled();
  });
  it('consumes the state: a replayed callback is rejected', async () => {
    const { state, nonce } = await begin();
    tokenEndpoint(good(nonce));
    expect((await completeCallback(`?code=abc&state=${state}`)).tokens).toBeDefined();
    expect((await completeCallback(`?code=abc&state=${state}`)).error).toBe('invalid_state');
  });
  it.each([
    ['nonce', (n: string) => good('other-nonce')],
    ['issuer', (n: string) => good(n, { iss: 'https://evil.example/application/o/work-wheels/' })],
    ['audience', (n: string) => good(n, { aud: 'another-client' })],
    ['expiry', (n: string) => good(n, { exp: Math.floor(Date.now() / 1000) - 5 })],
  ])('rejects an ID token with a bad %s', async (_what, claims) => {
    const { state, nonce } = await begin();
    tokenEndpoint(claims(nonce));
    expect((await completeCallback(`?code=abc&state=${state}`)).error).toBe('invalid_id_token');
  });
  it('reports a provider error and a failed token exchange', async () => {
    const first = await begin();
    expect((await completeCallback(`?error=login_required&state=${first.state}`)).error).toBe('login_required');
    const second = await begin();
    tokenEndpoint({}, 400);
    expect((await completeCallback(`?code=abc&state=${second.state}`)).error).toBe('token_exchange_failed');
  });
});

describe('malformed or unavailable provider responses never leave a half signed-in state', () => {
  async function callbackWith(respond: () => Promise<Response> | Response) {
    const { state } = await begin();
    vi.stubGlobal('fetch', vi.fn(async () => respond()));
    return completeCallback(`?code=abc&state=${state}`);
  }
  it('rejects a token response that is not JSON', async () => {
    expect((await callbackWith(() => new Response('<html>oops</html>', { status: 200 }))).error).toBe('token_exchange_failed');
  });
  it('rejects a response without both tokens', async () => {
    expect((await callbackWith(() => new Response(JSON.stringify({ id_token: 'x' }), { status: 200 }))).error).toBe('token_exchange_failed');
  });
  it('rejects tokens that are not JWTs', async () => {
    expect((await callbackWith(() => new Response(JSON.stringify({ id_token: 'garbage', access_token: 'garbage' }), { status: 200 }))).error).toBe('invalid_id_token');
  });
  it('rejects an access token without a usable expiry', async () => {
    const { state, nonce } = await begin();
    vi.stubGlobal('fetch', vi.fn(async () => new Response(JSON.stringify({ id_token: jwt(good(nonce)), access_token: jwt({}) }), { status: 200 })));
    expect((await completeCallback(`?code=abc&state=${state}`)).error).toBe('invalid_id_token');
  });
  it('reports an unavailable Authentik (5xx or network error) so the caller can retry', async () => {
    expect((await callbackWith(() => new Response('', { status: 503 }))).error).toBe('server_unavailable');
    expect((await callbackWith(() => { throw new TypeError('network'); })).error).toBe('server_unavailable');
  });
  it('treats a corrupted pending state as an invalid state', async () => {
    sessionStorage.setItem('ww.oidc.pending.broken', '{not json');
    expect((await completeCallback('?code=abc&state=broken')).error).toBe('invalid_state');
  });
});

describe('silent renewal iframe', () => {
  // The frame appears after an async digest: wait for it instead of guessing a delay.
  const flush = () => vi.waitFor(() => expect(document.querySelector('iframe')).not.toBeNull());
  const message = (data: object, source: MessageEventSource | null, origin = ORIGIN) => window.dispatchEvent(new MessageEvent('message', { data, origin, source }));
  afterEach(() => document.querySelectorAll('iframe').forEach((frame) => frame.remove()));

  it('accepts only the message posted by its own frame, from this origin, and settles once', async () => {
    const { result } = renewSilently('/app');
    await flush();
    const frame = document.querySelector('iframe')!;
    message({ type: 'ww-silent-result', tokens: { subject: 'other-frame' } }, window);
    message({ type: 'ww-silent-result', tokens: { subject: 'other-origin' } }, frame.contentWindow, 'https://evil.example');
    message({ type: 'something-else', tokens: { subject: 'wrong-type' } }, frame.contentWindow);
    message({ type: 'ww-silent-result', tokens: { subject: 'mine' } }, frame.contentWindow);
    message({ type: 'ww-silent-result', tokens: { subject: 'late' } }, frame.contentWindow);
    await expect(result).resolves.toEqual({ tokens: { subject: 'mine' } });
    expect(document.querySelector('iframe')).toBeNull();
  });
  it('carries the failure reason so login_required can be told apart from an outage', async () => {
    const { result } = renewSilently('/app');
    await flush();
    message({ type: 'ww-silent-result', tokens: null, error: 'login_required' }, document.querySelector('iframe')!.contentWindow);
    await expect(result).resolves.toEqual({ error: 'login_required' });
  });
  it('cancel removes the frame and ignores whatever arrives afterwards', async () => {
    const { result, cancel } = renewSilently('/app');
    await flush();
    const frame = document.querySelector('iframe')!;
    cancel();
    message({ type: 'ww-silent-result', tokens: { subject: 'too-late' } }, frame.contentWindow);
    await expect(result).resolves.toEqual({ error: 'cancelled' });
    expect(document.querySelector('iframe')).toBeNull();
  });
  it('times out when Authentik does not answer', async () => {
    const { result } = renewSilently('/app', 20);
    await expect(result).resolves.toEqual({ error: 'timeout' });
    expect(document.querySelector('iframe')).toBeNull();
  });
});
