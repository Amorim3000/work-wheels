# 0010. Authentication topology, identity keys and session policy

**Status:** Proposed · 2026-11-24. It **supplements** [ADR 0004](0004-authentik.md) (Authentik, OIDC with PKCE, groups claim) and reverses none of it. Needs human approval with the PR.

**Context.** ADR 0004 chose Authentik but left open how the browser reaches it, how identities are keyed, how accounts are created and how a session lives and ends. WW-25 needs one Work Wheels sign-in experience, institutional (invitation-only) onboarding and isolation between client organizations.

**Decision.**

1. **Same origin.** The frontend's nginx is the only public entry point. It serves the SPA, proxies `/api/v1/` to the backend, and proxies only `/application/o/` (OIDC) and `/api/v3/flows/executor/` (Flow Executor API) to Authentik. The rest of Authentik's API and its own UI (`/if/*`) are not exposed: `/if/flow/<slug>/` is a route of the SPA, which renders the flow stages itself. Authentik's emailed recovery link lands on that SPA route.
2. **One canonical issuer.** Authentik derives `iss` from the request host, so all token traffic goes through the public origin (`WW_PUBLIC_URL`, default `http://localhost:3000`). The backend validates against that issuer and fetches keys from Authentik directly inside the Compose network.
3. **Identity key = `sub` = the Authentik user UUID** (`sub_mode: user_uuid`). Usernames and emails are mutable and are never used as keys. Organizations, departments, roles and memberships live in the Work Wheels database (`membership.subject`).
4. **Invitation-only accounts.** The backend (service token held only in its environment) creates a single-use, expiring Authentik invitation whose `fixed_data` carries the identity, role (`attributes.ww_role`) and the local invitation id (`attributes.ww_invite`). The invitee only chooses a password in the `ww-invitation-enrollment` flow. A scope mapping puts `ww_role` and `ww_invite` in the token; on first `GET /api/v1/me` the backend consumes the matching PENDING invitation (role and email must match, unexpired, once) and creates the membership from the **stored** invitation. Role and organization are never taken from the invitee or from request parameters of the invitee.
5. **Authorization.** Default deny: every route is listed with explicit roles, anything else is denied. `ADMIN` (Authentik group only, never obtainable through an invitation claim) is technical administration (actuator, shared with the Fleet Manager as in PR #43; provisioning of Fleet and Client Managers) and inherits no business permission. Who may invite whom: ADMIN → Fleet/Client Manager; Fleet Manager → Client Manager (any client organization), Technician; Client Manager → Employee of their own organization.
6. **Tokens.** Only access tokens are accepted by the API: they carry `scope`, ID tokens do not (a validator enforces it). The SPA keeps tokens in memory only. State, nonce and the PKCE verifier live in `sessionStorage` for the redirect round trip and are deleted when used; the callback verifies state, ID-token issuer, audience, nonce and expiry.
7. **Session lifetime.** Access tokens live 15 minutes (`WW_ACCESS_TOKEN_VALIDITY`). There is no refresh token: shortly before expiry the SPA renews silently (`prompt=none` in a hidden same-origin iframe) using the Authentik session (8 h, `ww-user-login`). If that session is gone, renewal fails and the user is returned to sign-in. A reload or new tab resumes the session the same way. Sign-out clears memory, notifies other tabs (`BroadcastChannel`) and calls the end-session endpoint with the ID-token hint; the `ww-invalidation` flow ends the Authentik session.
8. **CSRF.** The API is a stateless bearer-token API (Spring's default CSRF protection stays on; its rejection is reported as 401). The Authentik 2026.8 flow executor has no CSRF token: its protection is the `HttpOnly; SameSite=Lax` session cookie, which an E2E test pins.
9. **Mail.** All mail (invitation from the backend, recovery from Authentik) goes to Mailpit in development; production needs a real SMTP relay and is not configured here.

**Consequences.**
- `authentik_token.py` and the E2E suite use the public origin, not port 9000.
- Development seeding (`WW_SEED_ENABLED`, on only in the dev Compose file) maps the synthetic personas to their UUIDs; it must stay off in production.
- The `ww-backend` service account is a superuser group member in the dev blueprint (documented shortcut): production should use a scoped RBAC role.
- An invited account is active immediately: possession of the invitation email is the email verification. `email_verified` stays false in tokens.
- Recovery and invitation links point at `WW_PUBLIC_URL`; the host must match what users type.

**Rejected.** Cross-origin SPA calls to Authentik (cookies and CSRF across origins, issuer mismatch); mutable usernames as keys; roles chosen by the invitee or stored only in Authentik groups (cannot be tied to an organization); an Authentik-hosted UI for the flows (breaks the single experience).
