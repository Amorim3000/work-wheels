> Status: **In implementation** (2026-12-16). PO decisions of 2026-12-14 and 2026-12-16 are applied: [decisions.md](../decisions.md). Go-ahead: the PO's statement recorded there, not a formal review. Independent human review and QA verification: pending.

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
| Unlisted route | authenticated 403 `ACCESS_DENIED`; anonymous 401 `UNAUTHENTICATED` (default deny) | | `routes()` `anyRequest().denyAll()`; `SecurityApiTest.unlistedEndpointsAreDeniedByDefault` (authenticated case only; the anonymous 401 is the oracle of the test design, approved by the PO on 2026-12-16) |
| Vehicle of another organization or missing | 404 `VEHICLE_NOT_FOUND`, same body | | `VehicleApiIT` (XD-14) |
| Invitation outside the inviter's organization | 403 | `ACCESS_DENIED` | `TenantScope.requireSameOrganization`; the documented exception to XD-14, same answer for an unknown id (PO, W85-Q11) |
| Unknown or non-client organization in an invitation, sent by an Admin or Fleet Manager | 400 | `INVALID_REQUEST` | `ProvisioningExceptionHandler`. Not reachable by a Client Manager: the tenant check runs first, so that caller always gets 403 (W85-Q11) |
| Invitation with a field other than `email`, `name`, `role`, `organizationId` | 400, nothing created | `INVALID_REQUEST` | `ProvisioningController.InvitationRequest` (PO, 2026-12-16). Only this route: the others ignore unknown fields |
| Invitation for a role the inviter may not invite | 403, nothing created | `ACCESS_DENIED` | `MembershipPolicy` |
| Existing identity / pending invitation | 409 | `IDENTITY_EXISTS` / `INVITATION_PENDING` | `InvitationService.java:65-89`; global per e-mail, so an inviter of B can learn that the address is taken somewhere (accepted limitation, PO, W85-Q16) |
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

## Route table, added by the integrated base (#111, #120, #110, #112)

The role sets come from the contract of the story that owns each route, not from the code.

| Route | Roles | Contract |
| --- | --- | --- |
| `GET`, `HEAD /api/v1/hubs`, `/api/v1/hubs/{id}` | FLEET_MANAGER, TECHNICIAN, CLIENT_MANAGER, EMPLOYEE | WW-105 `hubs-rest-api.md`, authorization matrix |
| `POST /api/v1/hubs`, `PUT /api/v1/hubs/{id}/capacity`, `PUT /api/v1/vehicles/{id}/current-hub` | FLEET_MANAGER | same |
| `PUT /api/v1/hubs/{id}/rule-capacity` | CLIENT_MANAGER | same, and WW-23 `rules-http-api.md` |
| `GET /api/v1/rules-of-use`; `GET`, `PUT /api/v1/organizations/{id}/rules`, `/api/v1/departments/{id}/quota`, `/api/v1/departments/{id}/vehicle-types` | CLIENT_MANAGER | WW-23 `rules-http-api.md` |
| `GET`, `POST /api/v1/departments`; `GET /api/v1/memberships`; `GET`, `PUT /api/v1/memberships/{subject}` | CLIENT_MANAGER | WW-22 `departments-api.md`, route gates |
| `GET /api/v1/admin/accounts`, `POST /api/v1/admin/accounts/{subject}/deactivation` | ADMIN | WW-86 `admin-accounts.md` |
| `PUT /api/v1/admin/accounts/{subject}/roles` | ADMIN, FLEET_MANAGER | same |
| `GET`, `HEAD /api/v1/role-targets` | FLEET_MANAGER | same |

## Route table, added by `main` up to 2026-12-18

| Route | Roles | Contract |
| --- | --- | --- |
| `POST /api/v1/vehicles/{id}/activate`, `/deactivate`, `/retire`, `/confirm-removal` | FLEET_MANAGER | WW-91 `vehicle-lifecycle-api.md` (C1) |
| `GET`, `HEAD /api/v1/vehicle-pool`; `POST /api/v1/organizations/{id}/vehicle-allocations` | FLEET_MANAGER | WW-13 `organization-allocation-api.md` |
| `GET`, `HEAD /api/v1/availability`, `/api/v1/availability/options` | EMPLOYEE | WW-29 `availability-search-rest-api.md` |
| `POST /api/v1/bookings`; `GET`, `HEAD /api/v1/bookings`, `/api/v1/bookings/{id}` | EMPLOYEE | WW-30 `rest-bookings.md` |
| `GET`, `HEAD /api/v1/department-usage` | CLIENT_MANAGER | WW-24 `department-usage-api.md` |
| `GET`, `HEAD /api/v1/reporting/technical-metrics` | CLIENT_MANAGER, FLEET_MANAGER, ADMIN | WW-117 FR-009 (Jira AC4), `technical-metrics-api.md`; baseline FR-M3 |
| `POST /api/v1/tickets`, `PUT /api/v1/tickets/{id}/assignee`; `GET`, `HEAD /api/v1/tickets`, `/api/v1/tickets/categories`, `/api/v1/technicians`, `/api/v1/tickets/{id}/history` | FLEET_MANAGER | WW-116 FR-005 |
| `GET`, `HEAD /api/v1/dashboard/fleet`, `/api/v1/dashboard/tickets` | FLEET_MANAGER | WW-26 W26-D7 |
| `POST /api/v1/fault-reports`; `GET`, `HEAD /api/v1/fault-reports/categories` | EMPLOYEE | WW-32 |
| `POST /api/v1/relocations` | FLEET_MANAGER | WW-33 `relocation-api.md` |
| `GET`, `HEAD /api/v1/relocations/{ticketId}` | FLEET_MANAGER, TECHNICIAN | same |
| `GET`, `HEAD /api/v1/technician/tickets`, `/{id}`, `/{id}/history`; `PUT /api/v1/technician/tickets/{id}/status` | TECHNICIAN | WW-34, WW-35 |

WW-117's technical metrics are the only route ADMIN holds beyond provisioning and account administration (`AccessMatrixIT.adminHoldsNoBusinessRouteBeyondProvisioning`): baseline FR-M3 has the admin monitor platform health, and WW-117 Jira AC4 lists admins. WW-117's RQ7, still pending with the PO, concerns technicians only.

`HEAD` follows the rule of `GET`, except on `/api/v1/me`, `/api/v1/demo/*` and `/api/v1/organizations`: their rules name `GET` alone, so `HEAD` is refused to everybody (default deny, 403). No contract asks for it. The executable copy of both tables is the test class `RouteRegistry`, with the exact answer an allowed role gets for an unknown id and an empty body (200, 400 or 404 with its code; never a redirect); `RouteCoverageIT` fails when the application serves a route that is not in it. A later story (tickets, bookings, trips, reporting) adds its rows there.

## Who may invite whom

`MembershipPolicy`; approved by the PO on 2026-12-16 (W85-Q18, F-07). A person with several roles may invite the union of their rows. The invitation form offers exactly that.

| Inviter | May invite | Into |
| --- | --- | --- |
| ADMIN | FLEET_MANAGER, CLIENT_MANAGER | operator organization; a chosen client organization |
| FLEET_MANAGER | CLIENT_MANAGER, TECHNICIAN | a chosen client organization; operator organization |
| CLIENT_MANAGER | EMPLOYEE | the own organization only |
| EMPLOYEE, TECHNICIAN | nobody | |

## Interfaces consumed by this story

| Interface | Ref | Use |
| --- | --- | --- |
| `MembershipService.findBySubject`, `bindInvitation(subject, invitationId, role, email)`, `provisionAdmin`, `recordProfile` | `organization/api/MembershipService.java` (stack `:12, :51-54, :62-64, :79`) | role gate, binding, profile (Q16) |
| `AuthentikClient.createInvitation`, `deleteInvitation`, `deleteInvitationNamed`, `userExists` | `organization/AuthentikClient.java:43, 75, 94, 116` (main) | Authentik side of invitations |
| `Organizations.find`, `departmentBelongsTo`, `operatorOrganization` | `organization/Organizations.java` | targets |
| `TenantContext.system(...)` | `organization/api/TenantContext.java` | pre-tenant reads (XD-16) |
