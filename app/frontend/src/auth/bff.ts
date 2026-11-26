// Browser side of the backend-for-frontend sign-in (ADR 0014). The browser holds no token: the backend keeps them and gives the
// page an HttpOnly session cookie plus a readable XSRF-TOKEN cookie that must be echoed in the X-XSRF-TOKEN header (or `_csrf` form field).
export const LOGIN_URL = '/oauth2/authorization/authentik';
export const LOGOUT_URL = '/logout';

export function csrfToken(cookies: string = document.cookie): string {
  const entry = cookies.split('; ').find((c) => c.startsWith('XSRF-TOKEN='));
  return entry ? decodeURIComponent(entry.slice('XSRF-TOKEN='.length)) : '';
}

/** Sign-in is a full navigation: the backend redirects to the Authentik flow, which this app renders at /if/flow/<slug>/. */
export function startLogin(navigate: (url: string) => void = (url) => window.location.assign(url)) {
  navigate(LOGIN_URL);
}

/**
 * Sign-out is a form POST, not a fetch: the response is a redirect through Authentik's end-session endpoint (which ends the
 * Authentik session too) and must be followed by the browser as a navigation.
 */
export function startLogout(doc: Document = document) {
  const form = doc.createElement('form');
  form.method = 'POST';
  form.action = LOGOUT_URL;
  const field = doc.createElement('input');
  field.type = 'hidden';
  field.name = '_csrf';
  field.value = csrfToken(doc.cookie);
  form.appendChild(field);
  doc.body.appendChild(form);
  form.submit();
}
