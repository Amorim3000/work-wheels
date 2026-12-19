# Authentication and authorization (WW-25 I2)

Implements [ADR 0004](decisions/0004-authentik.md) as refined by [ADR 0014](decisions/0014-browser-sign-in-and-account-provisioning.md) (backend-for-frontend, Accepted) and supplemented by [ADR 0018](decisions/0018-authentication-topology-and-session.md) (Proposed; its sections 6 to 8 are superseded by 0014). Authentik owns credentials, password policy and token issuance; Work Wheels owns the sign-in experience, memberships and authorization.

## Two ways in, one authorization

| | Browser (people) | Machine clients (Playwright, k6, Xray tooling) |
| --- | --- | --- |
| Credential | `ww_session` cookie: `HttpOnly`, `SameSite=Lax`, `Secure` (off only with `WW_COOKIE_SECURE=false` on plain http away from localhost). The backend holds the tokens in the session; the page never sees one | `Authorization: Bearer <access token>` |
| CSRF | Required on mutations: the token is held in the server session and read by the SPA from `GET /api/v1/csrf` (`{headerName, token}`, `no-store`, browser chain only), then sent in `X-XSRF-TOKEN` (or `_csrf` in the logout form). No cookie readable by scripts exists | Exempt (a cross-site request cannot set the header); stateless, no cookie |
| Chain | `BrowserSecurityConfiguration` (default chain: every request without a Bearer header; also serves `GET /api/v1/csrf`) | `SecurityConfiguration` (request matcher on the `Authorization: Bearer` header) |
| Roles | `ProvisionedSessionFilter` runs the session's ID-token claims through `ProvisionedJwtConverter` on every request | `ProvisionedJwtConverter` on the access token |

Both paths end in the same rule: a role is granted only when the identity has a local membership with that role **and** Authentik claims it. Because the session is re-resolved on each request, a revoked membership applies immediately, not at the next sign-in. `/api/v1/me` returns the same roles for the same person on either path.

## Account status (WW-86)

Before any role is resolved, the gate reads the subject's local account. A `DEACTIVATED` account gets no authority on its next request, on both paths, whatever its token claims; invitation binding and `ADMIN` provisioning refuse it inside their own transaction. Memberships are kept for history. Deactivation then disables the user in Authentik after the local commit (`authentik_core.change_user` on the backend service account), with a persistent retry while Authentik is unreachable; the account stays locally blocked meanwhile (`DEACTIVATED_SYNC_PENDING` in the admin list).

**Pending amendment, not in force.** WW-86 AC3 (an added role applies from the next request) needs business roles to come from local memberships alone (WW86-D01), and WW-86 Q12 proposes that `ADMIN` is provisioned from the Authentik group only for a subject without an account. Both change the rule above and wait for the team's ADR 0014 amendment (text in `specs/WW-86-account-admin/research.md` R2). The code holds both behind `work-wheels.security.business-role-authority=MEMBERSHIPS`; the default, `CLAIMS_AND_MEMBERSHIPS`, is the rule described on this page.

## Several roles per identity

A membership is one row per `(subject, role)` (migration V6): a person may hold several roles, for example `FLEET_MANAGER` and `ADMIN` (Inês). Rules:

- Every role is **explicitly assigned**; none implies another. `ADMIN` comes only from the Authentik `work-wheels-admin` group and is never obtainable through an invitation claim (ADR 0018 section 5 unchanged).
- Authorities = roles claimed by Authentik **and** held as a membership. A token claiming a role without that membership gets nothing for it.
- `GET /api/v1/me` lists every granted role. Its `organization` describes one membership: the first granted of `FLEET_MANAGER`, `CLIENT_MANAGER`, `EMPLOYEE`, `TECHNICIAN`, `ADMIN` (so a person who is also `ADMIN` shows their business organization).
- Vehicle scope (`/api/v1/vehicles`): a `FLEET_MANAGER` sees every organization; otherwise the scope is the organization of the `CLIENT_MANAGER` membership. Other memberships never choose or widen the scope.
- Organizations list: `FLEET_MANAGER` (all) wins over `ADMIN` (client organizations) over `CLIENT_MANAGER` (own). Invitation rights are the union of the inviter's roles; an organization-bound inviter uses the `CLIENT_MANAGER` membership.

## Roles and permissions

| Role | Persona | Responsibilities in this milestone | May invite |
| --- | --- | --- | --- |
| `FLEET_MANAGER` | Inês Duarte | Operator area; creates client organizations (US01) | Client Managers (any client organization), Technicians |
| `CLIENT_MANAGER` | Rui Tavares | Own organization area | Employees of their own organization |
| `EMPLOYEE` | Marta Oliveira | Own mobility area | nobody |
| `TECHNICIAN` | Carlos Mendes | Field-service area | nobody |
| `ADMIN` | Platform administrator | Technical administration: actuator, provisioning of Fleet and Client Managers. **No business permission is inherited** | Fleet Managers, Client Managers |

| Endpoint | Roles |
| --- | --- |
| `GET /api/v1/status`, `/actuator/health`, `/actuator/info` | public |
| `GET /api/v1/me` | any authenticated identity with a membership |
| `GET /api/v1/csrf` | browser chain only; returns the caller's own session CSRF token, safe without authentication |
| `GET /api/v1/demo/{fleet,client,employee,technician}` | the matching role only |
| `POST/PUT /api/v1/vehicles`, `GET/HEAD /api/v1/vehicles` | FLEET_MANAGER; read also CLIENT_MANAGER (own organization) |
| `POST /api/v1/organizations` | FLEET_MANAGER |
| `GET /api/v1/organizations` | FLEET_MANAGER (all), CLIENT_MANAGER (own) |
| `POST /api/v1/invitations` | ADMIN, FLEET_MANAGER, CLIENT_MANAGER, then the policy above. A field other than `email`, `name`, `role`, `organizationId` is 400 |
| `/actuator/**` (other) | FLEET_MANAGER (PR #43 contract), ADMIN |
| anything else | denied |

## Flows

- **Sign in (BFF):** the SPA navigates to `/oauth2/authorization/authentik` (backend; authorization code with PKCE, state, nonce, fixed redirect URI) → redirect to `/application/o/authorize/` → Authentik redirects to `/if/flow/ww-authentication/` (the SPA renders it through the Flow Executor API) → `/login/oauth2/code/authentik` on the backend (code exchange with the client secret, ID token validated) → session cookie → `/app` → `GET /api/v1/me`. A new session id is issued at sign-in (session fixation protection). A failed callback (unknown state, error) lands on `/login?error` with no session, and the page says that the sign-in failed. **A deactivated account is refused at the same point** (WW-85), even while Authentik still accepts its password because the deactivation has not been synchronized: the backend asks `MembershipService.isDeactivated`, ends the new session, expires the cookie and sends the browser through Authentik's end-session endpoint, so the next *Sign in* asks who it is instead of silently bringing the same person back (`/login?error` is a registered logout address in the blueprint). If the status cannot be read the sign-in is refused too. The message does not give the reason; it is in the server log.
- **Invitation:** inviter calls `POST /api/v1/invitations` → backend creates an Authentik invitation and emails `/if/flow/ww-invitation-enrollment/?itoken=…` → invitee sets a password (policy: 12+ chars, upper, lower, digit) → signed in → first `/me` binds the membership.
- **Recovery:** `/if/flow/ww-recovery/` → email to the account → link → one explicit confirmation → new password → signed in. Spent or expired links restart the flow at the identification step. Recovery never enables a deactivated account (`activate_user_on_success: false`): the flow ends without a session and the new password is refused.
- **Sign out:** the SPA posts a form to `/logout` with the CSRF token; the backend invalidates the session and redirects to Authentik's end-session endpoint with the ID-token hint → the `ww-invalidation` flow ends the Authentik session → `/login`. A logout without the CSRF token is refused and leaves the session intact. Other tabs are signed out through a `BroadcastChannel`, and any API call after the session ends returns 401 and sends the user to sign-in.
- **Session lifetime:** the backend session is idle-limited (`WW_SESSION_TIMEOUT`, default 30 min); the Authentik session lasts 8 hours (`ww-user-login`). After the idle limit the next sign-in is silent while the Authentik session lives. A session also ends 8 hours after its sign-in (`work-wheels.security.browser-session-max-age`, default 8 h), however active, configurable with `WW_SESSION_MAX_AGE`: its group and `ww_role` claims are those of the sign-in, so a role removed in Authentik reaches the browser at the latest then. Memberships and account status held by Work Wheels are read on every request.

## Acceptance criteria and traceability

Each criterion is covered by an automated test (Playwright `app/e2e/tests/`, backend unit/integration `app/backend/src/test/`). Evidence of real executions is in [WW-25 acceptance](../qa/ww-25-acceptance.md) and below.

| # | Given / When / Then | Test |
| --- | --- | --- |
| A1 | Given a persona of each role, when they sign in, then they land in the area of their role and `/me` shows exactly that role | `login.spec.ts` (5 roles) |
| A2 | Given wrong password / unknown user / empty fields / deactivated account, when signing in, then access is refused and no session exists | `login.spec.ts` |
| A3 | Given a Fleet Manager / Client Manager / Admin, when they invite an allowed role, then an email reaches Mailpit and the invitee can activate and sign in with that role and organization | `invitations.spec.ts`, `ProvisioningIT` |
| A4 | Given any inviter, when the request names a role or organization outside their policy, then it is refused (403) | `invitations.spec.ts` (policy matrix), `ProvisioningIT` |
| A5 | Given an invitation, when it is expired, invalid or already used, then activation is refused | `invitations.spec.ts`, `ProvisioningIT` |
| A6 | Given activation, when the password is weak or repeats differ, then the account is not created | `invitations.spec.ts` |
| A7 | Given an existing identity or pending invitation, when inviting the same email, then 409 | `invitations.spec.ts`, `ProvisioningIT` |
| A8 | Given a signed-in user, when the page is refreshed or a new tab is opened, then the session resumes without a prompt (cookie session) | `session.spec.ts` |
| A9 | Given a signed-in user, when signing out, then the app and Authentik sessions end, protected routes close, back does not reveal content, other tabs sign out, and another account can sign in | `session.spec.ts` |
| A10 | Given a signed-in user, when the backend session ends (30 min idle, 8 h after sign-in, or cookie removed), then the next call returns 401 and the user is sent to sign-in. (Replaces silent token renewal, superseded by ADR 0014.) | `session-expiry.spec.ts` (real expiry, shortened limits), `SignInAndSessionIT` (configured limits), `session.spec.ts` (cookie removed) |
| A11 | Given a user who forgot their password, when they follow the emailed link, then they can set a new password, the old one stops working and the link cannot be reused or used after expiry | `recovery.spec.ts` |
| A12 | Given each role, when calling UI areas or API endpoints of other roles, then 403 (UI: access denied); without or with a forged token, 401 | `authorization.spec.ts`, `SecurityApiTest` |
| A13 | Given two client organizations, when a manager lists or invites across tenants, then only their own organization is visible/allowed | `authorization.spec.ts`, `ProvisioningIT` |
| A14 | Given an ID token or a token for another audience/issuer or expired, when calling the API, then 401 | `AccessTokenValidatorTest`, `JwtValidationTest` |
| A15 | Given an invalid OIDC callback (unknown state), then sign-in is rejected and no session is created | `authorization.spec.ts` |
| A16 | Given Authentik flows, then their session cookie is HttpOnly and SameSite | `authorization.spec.ts` |
| A17 | Given the ADMIN role, then no business endpoint is accessible and no role is inherited | `authorization.spec.ts`, `SecurityApiTest`, `AuthentikAuthoritiesConverterTest` |
| A18 | Given a token with a business group but no local membership, when any privileged endpoint is called directly, then it is refused (403) and `/api/v1/me` is refused | `invitations.spec.ts`, `ProvisionedJwtConverterTest` |
| A19 | Given an administrator signed in alone, when they open the invitation form, then the client organizations (never the operator) are offered and a Client Manager can be invited and activated | `invitations.spec.ts`, `ProvisioningControllerTest` |
| A20 | Given an expired PENDING invitation, when the same address is invited again, then a fresh invitation is issued, the old one is revoked and its link stays dead; a still-valid one remains a conflict | `invitations.spec.ts`, `ProvisioningIT` |
| A21 | Given the session-cookie client, then it never sends a bearer token, fetches the session's CSRF token lazily, sends it on mutations only and refreshes it once on `CSRF_TOKEN_REQUIRED`, reports 401 to the session and signs out with a CSRF-protected form POST carrying a freshly fetched token. (Replaces the PKCE/renewal tests of the removed in-browser token code.) | `api.test.ts` |
| A22 | Given a signed-in browser, then its only cookie is the `HttpOnly` `SameSite=Lax` session cookie (nothing readable by scripts), and no token is anywhere in scripts, storage or request headers | `bff.spec.ts`, `BrowserSessionTest` |
| A23 | Given a cookie-authenticated mutation, when the CSRF token is missing or wrong, then 403; with it, success; without any credential, 401 (not a CSRF error) | `bff.spec.ts`, `BrowserSessionTest` |
| A24 | Given a bearer token, then mutations work without the cookie or a CSRF token and no session is created; the cookie session and the bearer token of the same person resolve the same roles | `bff.spec.ts`, `BrowserSessionTest`, `VehicleApiIT` |
| A25 | Given a session whose membership was revoked, then the next request has no roles | `BrowserSessionTest` |
| A26 | Given the sign-in start request, then the redirect to Authentik carries PKCE, state, nonce and the fixed redirect URI whatever `Host` the client sent; logout needs the CSRF token and then ends both sessions | `BrowserSessionTest`, `session.spec.ts` |
| A27 | Given an identity with two roles, then it gets both when Authentik claims both; a claimed role without a membership is not granted; `ADMIN` is never implied by another role; vehicle scope is deterministic | `ProvisionedJwtConverterTest`, `ProvisioningIT`, `VehicleScopeMultiRoleTest`, `SecurityApiTest` |
| A28 | Given an account deactivated in Work Wheels that Authentik still accepts, when signing in with the right password, then the browser lands on `/login?error` with no session, whatever the synchronization state or the claims of the token; an unreadable status refuses too | `SignInAndSessionIT`, `AccountStatusIT`, `deactivated-sign-in.spec.ts`, `App.test.ts` |
| A29 | Given the routes the application serves, then each one has a row in the role matrix, and every role, with a session and with a token, gets exactly its rows (403 otherwise, 401 without a credential) | `RouteCoverageIT`, `AccessMatrixIT` |
| A30 | Given a resource of another organization and one that does not exist, then the answers are the same on every route that takes an id; `POST /api/v1/invitations` answers 403 for both | `ExistenceHidingIT` |
| A31 | Given a refused call without a session, then no session is created and no cookie is set | `AccessMatrixIT` |
| A32 | Given a deactivated account and an address that does not exist, when somebody enters a wrong password or asks for recovery, then the public answers are the same, also past the rate limits; and recovery never enables the deactivated account | `deactivated-answers.spec.ts` |
| A33 | Given an invitation request with a field outside the contract, then it is refused (400) and no invitation, identity or email is created | `ProvisioningControllerTest`, `registration-sign-in-and-access.feature`, `invitations.spec.ts` |
| A34 | Given a person with one or several roles, when they open the invitation form, then it offers exactly the roles the policy lets them invite | `Areas.test.ts`, `invitations.spec.ts` |

## Running it

```bash
# Local development: persistent infrastructure in Docker, backend and frontend on the host
make setup && make infra-up  # Authentik, PostgreSQL, Mailpit, Mosquitto, simulator (leave running for days)
make backend                 # Spring Boot + DevTools      (terminal 1)
make frontend                # Vite with hot reload        (terminal 2)

# Everything in Docker (Nginx front door)
make setup && make up && make smoke

make e2e                     # Playwright in its own stack (project work-wheels-e2e, ports 3100/9100/...), removed afterwards
make reset FORCE=1           # destroys the development project's volumes; ENV=e2e for the test stack
```

In both modes the browser talks to one origin, `http://localhost:3000`: Nginx in Docker, the Vite dev server (proxying `/api/v1`, `/oauth2`, `/login/oauth2`, `/logout`, `/api/v3/flows/executor` and `/application/o`) on the host. The `Host` header is never rewritten, so the issuer, redirect URIs, cookies, CSRF and PKCE behave identically. A backend on the host validates tokens against that public issuer and fetches the keys straight from Authentik. The code exchange also goes straight to Authentik, with `X-Forwarded-Host` set to the public host so that the ID token carries the public issuer.

`WW_OIDC_CLIENT_SECRET` (the confidential client's secret) is generated into `app/.env` by `make setup`, read by the Authentik worker (blueprint `!Env`) and the backend (`OIDC_CLIENT_SECRET`), and never committed. An existing `app/.env` gets it by running `make setup` again, followed by recreating the worker and the backend. Machine tooling (`scripts/authentik_token.py`, the E2E suite) signs in the same way and needs the same variable.

## Execution evidence (2026-11-24, real runs)

| Check | Result |
| --- | --- |
| Clean clone, `make setup up` (no volumes, images built) | all services healthy in 3 min 16 s; `make smoke` 6/6 ok |
| Playwright, Chromium, full suite, against the real stack (Authentik 2026.8.5, PostgreSQL 18, Mailpit, backend, frontend) | **45/45 passed, 6 consecutive runs** (first two on a freshly created environment, 1.7–1.9 min each), 0 retries |
| Persistence: `make restart` (volumes kept) | 22 memberships and 28 Authentik users before and after; login suite 10/10 afterwards |
| Backend `mvn verify` | 107 unit tests, 65 integration + Cucumber tests, 0 failures |
| Frontend | `npm test` 10 OIDC callback tests; `npm run build` ok |
| `make check` on a clean clone | exit 0 (integration, frontend tests and build, strict MkDocs) |
| CI and SonarCloud on PR #43 | all checks green; quality gate OK (new coverage 87.7 %, 0 duplication, 0 open hotspots) |

One run of the suite (the first with the recovery specs) failed three recovery tests that passed in every later run, on the same code; its artifacts were not kept and the cause was not established. The flow page now distinguishes a transport failure ("something went wrong, try again") from an invalid link so a recurrence is diagnosable.

## Execution evidence for the backend-for-frontend (2026-11-26, real run)

| Check | Result |
| --- | --- |
| Playwright, Chromium, full suite (52 tests, including the new `bff.spec.ts`; re-run after the CSRF token moved into the session: see below), against a freshly built stack (Authentik 2026.8.5, PostgreSQL 18, Mailpit, containerized backend and Nginx frontend) | **52/52 passed, two consecutive runs**, 0 retries |
| Backend `mvn verify` | 136 unit tests, 69 integration and Cucumber tests, 0 failures |
| Frontend | `npm test` 6 tests; `npm run build` ok |

During this run the JDK HTTP client's h2c upgrade made Authentik answer the code exchange with 400; the token client is pinned to HTTP/1.1 and a failed sign-in is logged by the backend (reason only in the log, never to the browser).

## Known limitations

- Rotating `WW_OIDC_CLIENT_SECRET` needs a coordinated restart of the Authentik worker (blueprint) and the backend; sessions survive (they hold tokens already issued). The backend session store is in memory: a backend restart signs browsers out (silently, while the Authentik session lives). Scaling out would need a shared session store.
- The Authentik session is the long-lived one (8 h); there is no refresh token. The browser session is idle-limited and sign-in is then a silent redirect.
- Registration by organization e-mail domain (ADR 0014) is not implemented; accounts are created by invitation only. The PO left it out of the MVP on 2026-12-14 (PR #127).
- Whoever may invite and already knows an e-mail address can learn that it has an account or a pending invitation somewhere (409, accepted by the PO in W85-Q16). The answer never names the organization.

- The first ADMIN is created in Authentik by the operator (user in the `work-wheels-admin` group); the membership is provisioned on that identity's first token. The operator organization is created by migration V4, independent of the demo seed.
- The `ww-backend` service account is least-privilege (RBAC role: view flows and users, create, read and delete invitations); verified against Authentik 2026.8.5.
- Possession of the invitation email is the email verification (`email_verified` stays false). A user could change their email in Authentik before their first `/me`, which the binding checks against the invitation.
- No dedicated Jira story exists for this work (WW-25 is US05); the PR references WW-25 as the integration branch key.
- Playwright 1.56 does not support the host OS of the developer machine used here (Ubuntu 26.04): local runs used `PLAYWRIGHT_HOST_PLATFORM_OVERRIDE=ubuntu24.04-x64`; CI pins `ubuntu-24.04`.
- The development origin `http://localhost:3000` is shared by Vite and the containerized frontend, so they cannot run at the same time (the Make targets refuse to start the second). Browser cookies are per host, not per port: use separate browser profiles to use the E2E stack (port 3100) next to the development stack by hand.
