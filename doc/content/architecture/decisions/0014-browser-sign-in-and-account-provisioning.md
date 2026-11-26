# 0014. Browser sign-in through a backend-for-frontend and account provisioning

**Status:** Accepted · 2026-11-25 (product-owner review of the [product specification](../../requirements/product-specification.md)). It **refines** [ADR 0004](0004-authentik.md): Authentik and OIDC stay; how the web client signs in changes.

**Context.** ADR 0004 has the React application run the OIDC authorization code flow with PKCE and hold the tokens in the browser. RFC 10017 (BCP 212, *OAuth 2.0 for Browser-Based Applications*, August 2026) explains that any JavaScript running in the page, for example from a compromised npm dependency or an XSS flaw, can read those tokens or obtain new ones and use them elsewhere; keeping them in memory instead of `localStorage` does not prevent this. For applications with business data it recommends a **backend-for-frontend (BFF)** that keeps tokens on the server. The frontend has no sign-in yet, so this is the cheapest moment to choose. Registration was also open: the guidelines require registration, but a client's internal tool should not accept anyone.

**Decision.**
- **BFF.** The Spring Boot backend runs the OIDC sign-in as a confidential client (OAuth2 login) and keeps the tokens server-side. The browser receives only a session cookie marked `HttpOnly`, `Secure` and `SameSite`, which JavaScript cannot read. CSRF protection is enabled for cookie-authenticated requests (Spring Security CSRF token plus `SameSite`).
- The web client and the API are served from the **same origin** through the nginx reverse proxy (ADR 0015).
- **Bearer tokens stay** for non-browser clients: tests, k6, the Xray and E2E tooling keep using the resource-server configuration that PR #43 adds.
- **Registration** is open only to e-mail addresses of the organization's domain (for example `@hospitaldaria.pt`) or by invitation from the client manager. Open self-registration is not offered.
- **Roles are separate** in the system: end user, client manager, operator, technician and admin. One person may hold several roles (Inês is operator and admin), but admin rights are never implied by another role.

**Consequences.**
- A stolen page script can act only while the user has the page open; it cannot take the tokens away or reuse them later.
- Server-side sessions and CSRF handling add configuration; the API must accept both the session cookie (browser) and bearer tokens (machine clients).
- Authentik needs a confidential client with a client secret, supplied through the environment, never committed.
- Tests: no token or cookie returns 401, wrong role returns 403, a cookie request without the CSRF token is refused, registration with another domain is refused.

**Rejected.**
- Tokens in the browser (SPA with PKCE): acceptable only for low-risk applications under RFC 10017.
- Token-mediating backend (backend obtains the tokens and hands the access token to the browser): the token is still exposed to page scripts.
- Open self-registration: anyone could create an account in a client's tool.

**Implementation note (2026-11-26, WW-25).** The CSRF token is kept in the server-side session (Spring's session token repository), not in a script-readable cookie: a cookie created without `HttpOnly` is a static-analysis finding (Sonar S3330) and the only cookie the browser then holds is the `HttpOnly`, `SameSite=Lax` session cookie. The SPA reads its token from `GET /api/v1/csrf` (same origin, not cached) and sends it in `X-XSRF-TOKEN`; after sign-in or sign-out it asks again. The decision and the other consequences above are unchanged.
