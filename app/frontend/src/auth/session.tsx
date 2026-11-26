import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { authorizeUrl, completeCallback, logoutUrl, renewSilently, type Tokens } from './oidc';
import { api, ApiError, setTokenProvider } from '../api';

// Session policy (docs ADR 0018): tokens live in memory only. A reload or a new tab re-authenticates silently
// (prompt=none) from the Authentik session cookie; the access token is renewed in a hidden same-origin iframe shortly before
// it expires. If the Authentik session is gone, renewal fails and the user is returned to /login.
const RENEW_MARGIN_MS = 30_000;
// Authentik briefly unavailable (restart, network): keep the session and retry until the access token itself expires.
const RETRY_MS = 10_000;
const TRANSIENT = new Set(['timeout', 'server_unavailable', 'token_exchange_failed', 'renewal_failed']);
const EXPIRED = 'Your session has expired. Please sign in again.';
const replaceUrl = (to: string) => { window.history.replaceState({}, '', to); window.dispatchEvent(new PopStateEvent('popstate')); };
// React StrictMode (dev) runs effects twice: the callback must be consumed once and its result shared.
let callback: { search: string; result: ReturnType<typeof completeCallback> } | null = null;
const completeOnce = (search: string) => (callback?.search === search ? callback : (callback = { search, result: completeCallback(search) })).result;
const channel = 'BroadcastChannel' in window ? new BroadcastChannel('ww-auth') : null;

export interface Me { subject: string; name: string; email: string; roles: string[]; organization: { id: string | null; name: string | null; departmentId: string | null; departmentName: string | null } }
export type Status = 'loading' | 'anonymous' | 'authenticated';
interface Session { status: Status; me: Me | null; notice: string | null; login: (returnTo?: string) => void; logout: () => void; hasRole: (...roles: string[]) => boolean }

const Ctx = createContext<Session | null>(null);
export const useSession = () => { const s = useContext(Ctx); if (!s) throw new Error('SessionProvider missing'); return s; };

export function SessionProvider({ children }: { children: ReactNode }) {
  const [status, setStatus] = useState<Status>('loading');
  const [me, setMe] = useState<Me | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const tokens = useRef<Tokens | null>(null);
  const timer = useRef<number | undefined>(undefined);
  const renewal = useRef<{ cancel: () => void } | null>(null);

  const clear = useCallback((why: string | null) => {
    renewal.current?.cancel(); renewal.current = null; // a renewal in flight must not resurrect a signed-out session
    tokens.current = null; window.clearTimeout(timer.current);
    setMe(null); setStatus('anonymous'); setNotice(why);
  }, []);

  // Roles and organization can change while a session lives: every renewal reloads the profile.
  const refreshProfile = useCallback(async () => {
    try { setMe(await api<Me>('/api/v1/me')); }
    catch (error) { if (error instanceof ApiError && error.status === 403) clear('Your account is not provisioned for Work Wheels. Contact your administrator.'); }
  }, [clear]);

  const renew = useCallback(async () => {
    renewal.current?.cancel();
    const attempt = renewSilently(window.location.pathname);
    renewal.current = attempt;
    const outcome = await attempt.result;
    if (renewal.current !== attempt) return; // cancelled by logout or superseded
    renewal.current = null;
    if ('tokens' in outcome) {
      if (outcome.tokens.subject !== tokens.current?.subject) { window.location.reload(); return; } // a different account signed in elsewhere
      accept(outcome.tokens);
      void refreshProfile();
    } else if (TRANSIENT.has(outcome.error) && tokens.current && tokens.current.expiresAt - Date.now() > RETRY_MS) {
      window.clearTimeout(timer.current);
      timer.current = window.setTimeout(renew, RETRY_MS);
    } else clear(EXPIRED);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [clear, refreshProfile]);

  const accept = useCallback((next: Tokens) => {
    tokens.current = next;
    window.clearTimeout(timer.current);
    timer.current = window.setTimeout(renew, Math.max(next.expiresAt - Date.now() - RENEW_MARGIN_MS, 1000));
  }, [renew]);

  useEffect(() => { setTokenProvider(() => tokens.current?.accessToken ?? null, () => clear(EXPIRED)); }, [clear]);

  useEffect(() => {
    const onChannel = (event: MessageEvent) => { if (event.data === 'logout') clear(null); };
    channel?.addEventListener('message', onChannel);
    return () => channel?.removeEventListener('message', onChannel);
  }, [clear]);

  useEffect(() => {
    let cancelled = false;
    (async () => {
      if (window.location.pathname === '/auth/callback') {
        const result = await completeOnce(window.location.search);
        if (window.parent !== window && result.mode === 'silent') { // loaded inside the renewal iframe
          window.parent.postMessage({ type: 'ww-silent-result', tokens: result.tokens ?? null, error: result.error }, window.location.origin);
          return;
        }
        if (cancelled) return;
        if (result.tokens) {
          accept(result.tokens);
          sessionStorage.removeItem('ww.silentTried');
          replaceUrl(result.returnTo);
        } else if (result.mode === 'silent') {
          sessionStorage.setItem('ww.silentTried', '1');
          replaceUrl(result.returnTo);
          return clear(null);
        } else {
          replaceUrl('/login');
          return clear('Sign-in could not be completed. Please try again.');
        }
      } else if (window.location.pathname.startsWith('/if/flow/') || window.location.pathname === '/login') {
        return clear(null);
      } else if (!sessionStorage.getItem('ww.silentTried') && !sessionStorage.getItem('ww.loggedOut')) {
        // First load of this tab: try to resume the Authentik session without showing a login page.
        window.location.assign(await authorizeUrl(window.location.pathname + window.location.search, 'silent'));
        return;
      } else {
        return clear(null);
      }
      try {
        const profile = await api<Me>('/api/v1/me');
        if (!cancelled) { setMe(profile); setStatus('authenticated'); channel?.postMessage('login'); }
      } catch { if (!cancelled) clear('Your account is not provisioned for Work Wheels. Contact your administrator.'); }
    })();
    return () => { cancelled = true; };
  }, [accept, clear]);

  const login = useCallback((returnTo = '/app') => {
    sessionStorage.removeItem('ww.loggedOut'); sessionStorage.removeItem('ww.silentTried');
    authorizeUrl(returnTo, 'redirect').then((url) => window.location.assign(url));
  }, []);

  const logout = useCallback(() => {
    const idToken = tokens.current?.idToken;
    sessionStorage.setItem('ww.loggedOut', '1');
    channel?.postMessage('logout');
    clear(null);
    // RP-initiated logout ends the Authentik session too; the invalidation flow is rendered by our own /if/flow page.
    window.location.assign(logoutUrl(idToken));
  }, [clear]);

  const value = useMemo<Session>(() => ({ status, me, notice, login, logout, hasRole: (...roles) => !!me?.roles.some((r) => roles.includes(r)) }), [status, me, notice, login, logout]);
  return <Ctx.Provider value={value}>{children}</Ctx.Provider>;
}
