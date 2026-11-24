# Authentication and authorization (WW-25 I2)

Implements [ADR 0004](decisions/0004-authentik.md) as refined by [ADR 0010](decisions/0010-authentication-topology-and-session.md). Authentik owns credentials, password policy and token issuance; Work Wheels owns the sign-in experience, memberships and authorization.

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

## Running it

```bash
make setup && make up        # stack: Authentik, Mailpit, PostgreSQL, backend, frontend
make smoke
make e2e                     # Playwright, Chromium; see README for unsupported-OS note
make reset FORCE=1           # destroys this project's volumes (clean-environment runs)
```
