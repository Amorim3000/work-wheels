> Status: Draft / Pending independent approval; approver: none. Describes behaviour that exists; nothing here is new or approved.

# Contract: existing access surface (reference for the matrix)

Refs: `main` = origin/main 20e7711; `stack` = origin/WW-91-integration-base 4518f49.

## Authentication modes

| Mode | Selector | Credential | CSRF | Session | Source |
| --- | --- | --- | --- | --- | --- |
| Bearer chain | request has `Authorization: Bearer ...` | access token (issuer, audience, access-token-only validators) | not applied; a CSRF rejection is reported as 401 | stateless | `SecurityConfiguration.java:37-75, 169-172` |
| Browser chain | everything else | `ww_session` cookie | token in `X-XSRF-TOKEN` on mutations | server-side, idle 30 min | `BrowserSecurityConfiguration`, `CsrfTokenController` |

## Error mapping

| Situation | Status | `code` | Source |
| --- | --- | --- | --- |
| No credential, invalid token, wrong token type | 401 | `UNAUTHENTICATED` | `SecurityConfiguration.java:54-58` |
| Anonymous mutation on the browser chain | 401 | `UNAUTHENTICATED` | `BrowserSessionTest.anUnauthenticatedMutationIsA401NotACsrfError` |
| Role not allowed on the route | 403 | `ACCESS_DENIED` | `SecurityConfiguration.java:59-72` |
| Signed-in cookie mutation without a valid CSRF token | 403 | `CSRF_TOKEN_REQUIRED` | audit §2.1 |
| Unlisted route | authenticated 403 `ACCESS_DENIED`; anonymous 401 `UNAUTHENTICATED` (default deny) | | `routes()` `anyRequest().denyAll()`; `SecurityApiTest.unlistedEndpointsAreDeniedByDefault` (authenticated case only; the anonymous 401 is the oracle of the test design, to confirm) |
| Vehicle of another organization or missing | 404 `VEHICLE_NOT_FOUND`, same body | | `VehicleApiIT` (XD-14) |
| Invitation outside the inviter's organization | 403 | `ACCESS_DENIED` | `TenantScope.requireSameOrganization`; contradiction W85-X7 |
| Unknown or non-client organization in an invitation | 400 | `INVALID_REQUEST` | `ProvisioningExceptionHandler`; reachable by a Client Manager? Not if the tenant check runs first (to prove by test, W85-Q11) |
| Existing identity / pending invitation | 409 | `IDENTITY_EXISTS` / `INVITATION_PENDING` | `InvitationService.java:65-89`; global per e-mail, so an inviter of B learns about another organization's invitation (W85-Q16) |
| Authentik or mail failure | 502 | `IDENTITY_PROVIDER_UNAVAILABLE` / `MAIL_UNAVAILABLE` | `ProvisioningExceptionHandler` |
| Authenticated identity with no active membership | 403 | `ACCESS_DENIED` (on `/me`) | `MeController.java:27-31` (stack) |

`CSRF_TOKEN_REQUIRED` is not in the ADR 0016 code list (W85-X8, documentation).

## Route table, `main` (`SecurityConfiguration.routes()`)

| Route | Rule |
| --- | --- |
| `/actuator/health`, `/actuator/info`, `/api/v1/status`, `GET /v3/api-docs*`, `GET /swagger-ui*`, Prometheus | public |
| `/actuator/**` | FLEET_MANAGER, ADMIN |
| `GET /api/v1/me` | authenticated |
| `GET /api/v1/demo/{fleet,client,employee,technician}` | one role each |
| `POST`, `PUT /api/v1/vehicles[/*]` | FLEET_MANAGER |
| `GET`, `HEAD /api/v1/vehicles[/*]` | FLEET_MANAGER, CLIENT_MANAGER (client further limited by organization in the controller) |
| `POST /api/v1/invitations` | ADMIN, FLEET_MANAGER, CLIENT_MANAGER (policy in `InvitationService`) |
| `POST /api/v1/organizations` | FLEET_MANAGER |
| `GET /api/v1/organizations` | ADMIN, FLEET_MANAGER, CLIENT_MANAGER |
| `GET /api/v1/csrf` | browser chain only (anonymous allowed); not served to bearer clients |
| anything else | denied |

The stack adds technician tickets, tickets, hubs, dashboards, reporting, departments/memberships, rules, `/api/v1/admin/**`, `/api/v1/role-targets` (stack `SecurityConfiguration.java` lines 100-246). The matrix in [test-strategy.md](../test-strategy.md) is generated from this table, not from memory.

## Interfaces consumed by this story

| Interface | Ref | Use |
| --- | --- | --- |
| `MembershipService.findBySubject`, `bindInvitation(subject, invitationId, role, email)`, `provisionAdmin`, `recordProfile` | `organization/api/MembershipService.java` (stack `:12, :51-54, :62-64, :79`) | role gate, binding, profile (Q16) |
| `AuthentikClient.createInvitation`, `deleteInvitation`, `deleteInvitationNamed`, `userExists` | `organization/AuthentikClient.java:43, 75, 94, 116` (main) | Authentik side of invitations |
| `Organizations.find`, `departmentBelongsTo`, `operatorOrganization` | `organization/Organizations.java` | targets |
| `TenantContext.system(...)` | `organization/api/TenantContext.java` | pre-tenant reads (XD-16) |
