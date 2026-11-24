// OIDC Authorization Code + PKCE against Authentik, same origin (nginx proxies /application/o/ and the flow executor).
// State, nonce and the PKCE verifier live in sessionStorage only for the redirect round trip and are deleted on use.
export const ORIGIN = window.location.origin;
export const CLIENT_ID = 'work-wheels-api';
const OIDC_BASE = `${ORIGIN}/application/o`;
const AUTHORITY = `${OIDC_BASE}/work-wheels`;
const REDIRECT_URI = `${ORIGIN}/auth/callback`;
const PENDING = 'ww.oidc.pending.';

export interface Tokens { accessToken: string; idToken: string; expiresAt: number; subject: string }
interface Pending { verifier: string; nonce: string; returnTo: string; mode: 'redirect' | 'silent' }

const b64url = (bytes: Uint8Array) => btoa(String.fromCharCode(...bytes)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
const random = (n = 32) => b64url(crypto.getRandomValues(new Uint8Array(n)));

export function decodeJwt(token: string): Record<string, unknown> {
  const payload = token.split('.')[1] ?? '';
  const json = decodeURIComponent(atob(payload.replace(/-/g, '+').replace(/_/g, '/')).split('').map((c) => '%' + c.charCodeAt(0).toString(16).padStart(2, '0')).join(''));
  return JSON.parse(json);
}

export async function authorizeUrl(returnTo: string, mode: 'redirect' | 'silent'): Promise<string> {
  const state = random();
  const verifier = random(48);
  const nonce = random();
  const challenge = b64url(new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(verifier))));
  sessionStorage.setItem(PENDING + state, JSON.stringify({ verifier, nonce, returnTo, mode } satisfies Pending));
  const params = new URLSearchParams({
    client_id: CLIENT_ID, redirect_uri: REDIRECT_URI, response_type: 'code', scope: 'openid profile email',
    state, nonce, code_challenge: challenge, code_challenge_method: 'S256',
  });
  if (mode === 'silent') params.set('prompt', 'none');
  return `${OIDC_BASE}/authorize/?${params}`;
}

export interface CallbackResult { tokens?: Tokens; error?: string; returnTo: string; mode: 'redirect' | 'silent' }

/** Validates state (CSRF), exchanges the code with the PKCE verifier, and checks iss/aud/nonce/exp of the ID token. */
export async function completeCallback(search: string): Promise<CallbackResult> {
  const params = new URLSearchParams(search);
  const state = params.get('state') ?? '';
  const raw = sessionStorage.getItem(PENDING + state);
  sessionStorage.removeItem(PENDING + state);
  if (!raw) return { error: 'invalid_state', returnTo: '/', mode: 'redirect' };
  const pending: Pending = JSON.parse(raw);
  const fail = (error: string): CallbackResult => ({ error, returnTo: pending.returnTo, mode: pending.mode });
  if (params.get('error')) return fail(params.get('error')!);
  const code = params.get('code');
  if (!code) return fail('missing_code');
  const response = await fetch(`${OIDC_BASE}/token/`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({ grant_type: 'authorization_code', code, redirect_uri: REDIRECT_URI, client_id: CLIENT_ID, code_verifier: pending.verifier }),
  });
  if (!response.ok) return fail('token_exchange_failed');
  const body = await response.json();
  const id = decodeJwt(body.id_token);
  const audience = ([] as unknown[]).concat(id.aud);
  if (id.iss !== `${AUTHORITY}/` || !audience.includes(CLIENT_ID) || id.nonce !== pending.nonce || Number(id.exp) * 1000 < Date.now()) {
    return fail('invalid_id_token');
  }
  const access = decodeJwt(body.access_token);
  return { returnTo: pending.returnTo, mode: pending.mode,
    tokens: { accessToken: body.access_token, idToken: body.id_token, expiresAt: Number(access.exp) * 1000, subject: String(id.sub) } };
}

export function logoutUrl(idToken?: string): string {
  const params = new URLSearchParams({ post_logout_redirect_uri: `${ORIGIN}/login` });
  if (idToken) params.set('id_token_hint', idToken);
  return `${AUTHORITY}/end-session/?${params}`;
}
