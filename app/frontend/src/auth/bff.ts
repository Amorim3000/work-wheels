// Browser side of the backend-for-frontend sign-in (ADR 0014). The browser holds no token: the backend keeps them and gives the page
// an HttpOnly session cookie. The CSRF token also lives in that server session; scripts read it from GET /api/v1/csrf and send it
// back in the header the endpoint names (or as `_csrf` in the logout form). No cookie is readable by scripts.
export const LOGIN_URL = "/oauth2/authorization/authentik";
export const LOGOUT_URL = "/logout";
const CSRF_URL = "/api/v1/csrf";

interface CsrfToken {
  headerName: string;
  token: string;
}
let cached: Promise<CsrfToken> | null = null;

/** The session's CSRF token, fetched lazily and cached. `refresh` asks again (after sign-in or sign-out, or when the backend rejected it). */
export function csrfToken(refresh = false): Promise<CsrfToken> {
  if (!cached || refresh) {
    const request = fetch(CSRF_URL, {
      credentials: "same-origin",
      cache: "no-store",
      headers: { Accept: "application/json" },
    }).then((response) => {
      if (!response.ok) throw new Error(`csrf ${response.status}`);
      return response.json() as Promise<CsrfToken>;
    });
    cached = request;
    request.catch(() => {
      if (cached === request) cached = null;
    }); // a failure is not remembered
  }
  return cached;
}

export function forgetCsrfToken() {
  cached = null;
}

/** Sign-in is a full navigation: the backend redirects to the Authentik flow, which this app renders at /if/flow/<slug>/. */
export function startLogin(navigate: (url: string) => void = (url) => window.location.assign(url)) {
  navigate(LOGIN_URL);
}

/**
 * Sign-out is a form POST, not a fetch: the response is a redirect through Authentik's end-session endpoint (which ends the
 * Authentik session too) and must be followed by the browser as a navigation. The token is fetched fresh first.
 */
export async function startLogout(doc: Document = document) {
  const { token } = await csrfToken(true);
  const form = doc.createElement("form");
  form.method = "POST";
  form.action = LOGOUT_URL;
  const field = doc.createElement("input");
  field.type = "hidden";
  field.name = "_csrf";
  field.value = token;
  form.appendChild(field);
  doc.body.appendChild(form);
  forgetCsrfToken();
  form.submit();
}
