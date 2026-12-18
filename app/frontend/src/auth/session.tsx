import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { forgetCsrfToken, startLogin, startLogout } from "./bff";
import { api, ApiError, setUnauthorizedHandler } from "../api";

// Session policy (ADR 0014, backend-for-frontend): the backend owns the tokens and the session; this page only knows whether the
// session cookie is accepted. /api/v1/me answers 401 (signed out or session ended) or 403 (signed in, no Work Wheels membership).
// The backend session is idle-limited and renews against the longer Authentik session, so "sign in" again is a silent redirect.
const EXPIRED = "Your session has expired. Please sign in again.";
const UNPROVISIONED = "Your account is not provisioned for Work Wheels. Contact your administrator.";
const UNAVAILABLE = "Work Wheels is temporarily unavailable. Please try again in a moment.";
const channel = "BroadcastChannel" in window ? new BroadcastChannel("ww-auth") : null;

export interface Me {
  subject: string;
  name: string;
  email: string;
  roles: string[];
  organization: { id: string | null; name: string | null; departmentId: string | null; departmentName: string | null };
}
export type Status = "loading" | "anonymous" | "authenticated";
interface Session {
  status: Status;
  me: Me | null;
  notice: string | null;
  signedInWithoutMembership: boolean;
  login: (returnTo?: string) => void;
  logout: () => void;
  hasRole: (...roles: string[]) => boolean;
  /** Reads /api/v1/me again, so permissions changed by an administrator show without signing in again. */
  refresh: () => Promise<void>;
}

const Ctx = createContext<Session | null>(null);
export const useSession = () => {
  const s = useContext(Ctx);
  if (!s) throw new Error("SessionProvider missing");
  return s;
};

export function SessionProvider({ children }: { children: ReactNode }) {
  const [status, setStatus] = useState<Status>("loading");
  const [me, setMe] = useState<Me | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [orphan, setOrphan] = useState(false);
  const current = useRef<Status>("loading");

  const clear = useCallback((why: string | null, withoutMembership = false) => {
    current.current = "anonymous";
    forgetCsrfToken();
    setMe(null);
    setStatus("anonymous");
    setNotice(why);
    setOrphan(withoutMembership);
  }, []);

  // A 401 on any call while signed in means the backend session ended; for a first visit it is just "not signed in".
  useEffect(() => {
    setUnauthorizedHandler(() => {
      if (current.current === "authenticated") clear(EXPIRED);
    });
  }, [clear]);

  useEffect(() => {
    const onChannel = (event: MessageEvent) => {
      if (event.data === "logout") clear(null);
    };
    channel?.addEventListener("message", onChannel);
    return () => channel?.removeEventListener("message", onChannel);
  }, [clear]);

  useEffect(() => {
    // Authentik flow pages (/if/flow/<slug>/) are rendered without a session.
    if (window.location.pathname.startsWith("/if/flow/")) {
      clear(null);
      return;
    }
    let cancelled = false;
    api<Me>("/api/v1/me")
      .then((profile) => {
        if (cancelled) return;
        current.current = "authenticated";
        setMe(profile);
        setStatus("authenticated");
      })
      .catch((error) => {
        if (cancelled) return;
        // Only 403 means "signed in without a membership"; network errors, 5xx and proxy pages must not blame the account.
        if (error instanceof ApiError && error.status === 401) clear(null);
        else if (error instanceof ApiError && error.status === 403) clear(UNPROVISIONED, true);
        else clear(UNAVAILABLE);
      });
    return () => {
      cancelled = true;
    };
  }, [clear]);

  const refresh = useCallback(async () => {
    try {
      const profile = await api<Me>("/api/v1/me");
      current.current = "authenticated";
      setMe(profile);
      setStatus("authenticated");
    } catch (error) {
      if (error instanceof ApiError && error.status === 403) clear(UNPROVISIONED, true);
      else if (!(error instanceof ApiError && error.status === 401)) clear(UNAVAILABLE);
    }
  }, [clear]);

  const login = useCallback(() => startLogin(), []);

  const logout = useCallback(() => {
    // The backend ends its session and RP-initiates logout at Authentik; the invalidation flow is rendered by our own /if/flow page.
    // The form is submitted (navigation under way) before the local state is cleared, so nothing can interrupt the sign-out.
    startLogout()
      .catch(() => {})
      .finally(() => {
        channel?.postMessage("logout");
        clear(null);
      });
  }, [clear]);

  const value = useMemo<Session>(
    () => ({
      status,
      me,
      notice,
      signedInWithoutMembership: orphan,
      login,
      logout,
      hasRole: (...roles) => !!me?.roles.some((r) => roles.includes(r)),
      refresh,
    }),
    [status, me, notice, orphan, login, logout, refresh],
  );
  return <Ctx.Provider value={value}>{children}</Ctx.Provider>;
}
