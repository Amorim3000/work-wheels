# Authentication and authorization (WW-25 I2)

Implements [ADR 0004](decisions/0004-authentik.md) as refined by [ADR 0018](decisions/0018-authentication-topology-and-session.md). Authentik owns credentials, password policy and token issuance; Work Wheels owns the sign-in experience, memberships and authorization.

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
| `GET /api/v1/demo/{fleet,client,employee,technician}` | the matching role only |
| `POST/PUT /api/v1/vehicles`, `GET/HEAD /api/v1/vehicles` | FLEET_MANAGER; read also CLIENT_MANAGER (own organization) |
| `POST /api/v1/organizations` | FLEET_MANAGER |
| `GET /api/v1/organizations` | FLEET_MANAGER (all), CLIENT_MANAGER (own) |
| `POST /api/v1/invitations` | ADMIN, FLEET_MANAGER, CLIENT_MANAGER, then the policy above |
| `/actuator/**` (other) | FLEET_MANAGER (PR #43 contract), ADMIN |
| anything else | denied |

## Flows

- **Sign in:** SPA → `/application/o/authorize/` (PKCE, state, nonce) → Authentik redirects to `/if/flow/ww-authentication/` (SPA renders it through the Flow Executor API) → callback → token exchange → `GET /api/v1/me`.
- **Invitation:** inviter calls `POST /api/v1/invitations` → backend creates an Authentik invitation and emails `/if/flow/ww-invitation-enrollment/?itoken=…` → invitee sets a password (policy: 12+ chars, upper, lower, digit) → signed in → first `/me` binds the membership.
- **Recovery:** `/if/flow/ww-recovery/` → email to the account → link → one explicit confirmation → new password → signed in. Spent or expired links restart the flow at the identification step.
- **Sign out:** end-session with ID-token hint → `ww-invalidation` flow ends the Authentik session; other tabs are signed out.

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
| A8 | Given a signed-in user, when the page is refreshed or a new tab is opened, then the session resumes without a prompt | `session.spec.ts` |
| A9 | Given a signed-in user, when signing out, then the app and Authentik sessions end, protected routes close, back does not reveal content, other tabs sign out, and another account can sign in | `session.spec.ts` |
| A10 | Given a signed-in user, when the access token nears expiry, then it is renewed silently; when the Authentik session is gone, then the user is returned to sign-in | `session.spec.ts` |
| A11 | Given a user who forgot their password, when they follow the emailed link, then they can set a new password, the old one stops working and the link cannot be reused or used after expiry | `recovery.spec.ts` |
| A12 | Given each role, when calling UI areas or API endpoints of other roles, then 403 (UI: access denied); without or with a forged token, 401 | `authorization.spec.ts`, `SecurityApiTest` |
| A13 | Given two client organizations, when a manager lists or invites across tenants, then only their own organization is visible/allowed | `authorization.spec.ts`, `ProvisioningIT` |
| A14 | Given an ID token or a token for another audience/issuer or expired, when calling the API, then 401 | `AccessTokenValidatorTest`, `JwtValidationTest` |
| A15 | Given an invalid OIDC callback (unknown state), then sign-in is rejected | `authorization.spec.ts` |
| A16 | Given Authentik flows, then their session cookie is HttpOnly and SameSite | `authorization.spec.ts` |
| A17 | Given the ADMIN role, then no business endpoint is accessible and no role is inherited | `authorization.spec.ts`, `SecurityApiTest`, `AuthentikAuthoritiesConverterTest` |
| A18 | Given a token with a business group but no local membership, when any privileged endpoint is called directly, then it is refused (403) and `/api/v1/me` is refused | `invitations.spec.ts`, `ProvisionedJwtConverterTest` |
| A19 | Given an administrator signed in alone, when they open the invitation form, then the client organizations (never the operator) are offered and a Client Manager can be invited and activated | `invitations.spec.ts`, `ProvisioningControllerTest` |
| A20 | Given an expired PENDING invitation, when the same address is invited again, then a fresh invitation is issued, the old one is revoked and its link stays dead; a still-valid one remains a conflict | `invitations.spec.ts`, `ProvisioningIT` |
| A21 | Given a malformed token response, an unavailable Authentik or a logout during a renewal, then the SPA never half signs in, retries until the access token expires, and a cancelled renewal cannot resurrect the session | `oidc.test.ts` |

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

In both modes the browser talks to one origin, `http://localhost:3000`: Nginx in Docker, the Vite dev server (proxying `/api/v1`, `/api/v3/flows/executor` and `/application/o`) on the host. The `Host` header is never rewritten, so the issuer, redirect URIs, cookies, CSRF and PKCE behave identically. A backend on the host validates tokens against that public issuer and fetches the keys straight from Authentik.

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

## Known limitations

- The first ADMIN is created in Authentik by the operator (user in the `work-wheels-admin` group); the membership is provisioned on that identity's first token. The operator organization is created by migration V4, independent of the demo seed.
- The `ww-backend` service account is least-privilege (RBAC role: view flows and users, create, read and delete invitations); verified against Authentik 2026.8.5.
- Possession of the invitation email is the email verification (`email_verified` stays false). A user could change their email in Authentik before their first `/me`, which the binding checks against the invitation.
- No dedicated Jira story exists for this work (WW-25 is US05); the PR references WW-25 as the integration branch key.
- Playwright 1.56 does not support the host OS of the developer machine used here (Ubuntu 26.04): local runs used `PLAYWRIGHT_HOST_PLATFORM_OVERRIDE=ubuntu24.04-x64`; CI pins `ubuntu-24.04`.
- The development origin `http://localhost:3000` is shared by Vite and the containerized frontend, so they cannot run at the same time (the Make targets refuse to start the second). Browser cookies are per host, not per port: use separate browser profiles to use the E2E stack (port 3100) next to the development stack by hand.
