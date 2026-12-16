> Status: **In implementation** (2026-12-16). PO decisions of 2026-12-14 and 2026-12-16 are applied: [decisions.md](../decisions.md). Go-ahead: the PO's statement recorded there, not a formal review. Independent human review and QA verification: pending.

> **Out of scope (PO, 2026-12-14).** Domain registration is not in the MVP. No route of this file exists or is built: `POST /api/v1/registrations` and `email-domains` are unlisted paths (401 anonymous, 403 signed in). Kept as the record of the design.

# Contract: registration and e-mail-domain REST API (Proposed)

Behind `work-wheels.registration.enabled` (default false). With the switch off the `permitAll` rule is not registered, so the path is an unlisted route: anonymous 401, authenticated 403, never 404.

## POST /api/v1/registrations

Public (when enabled). Browser chain (no `Authorization` header: a request that carries an invalid bearer header is handled by the bearer chain and answered 401). CSRF exempt for this path only (research R8, needs security review).

Request `application/json`, max 2 KB:

```json
{ "email": "ana@a.example", "name": "Ana Silva" }
```

Validation: `email` present, up to 254 characters, `name` 1 to 120 characters, no other fields. A malformed body is a Problem Details 400 `INVALID_REQUEST` (the same for every malformed body, independent of eligibility). `INVALID_REQUEST` follows the provisioning route family (`ProvisioningExceptionHandler`); the fleet/hub family uses `MALFORMED_REQUEST` and the department routes 422 `VALIDATION_FAILED`: one entry per family in the code registry (owner of XD-14). A well-formed body with a malformed or ineligible e-mail is answered like an eligible one.

Response, **always the same for a well-formed request, after the same work on the request thread** (parse, normalize, throttle, enqueue; eligibility, identity-provider lookup, invitation and mail run in a worker, see [plan.md](../plan.md)):

```json
HTTP 202
{ "status": "ACCEPTED", "message": "If this address can register, an e-mail with an activation link is on its way." }
```

| Status | When |
| --- | --- |
| 202 | Every well-formed request: eligible and mailed, unknown or denied domain, malformed e-mail, existing or deactivated account, pending invitation (a live link is never revoked or replaced), cap reached, delivery failure |
| 400 `INVALID_REQUEST` | Body not JSON, wrong types, extra fields, oversize |
| 401 / 403 | Feature switch off (unlisted route); or an invalid `Authorization: Bearer` header sent to this route (401) |
| 429 `TOO_MANY_REQUESTS` | Source throttle exceeded, or the bounded queue is full (both independent of the address and of eligibility, so neither reveals it) |
| 401, 403 | Never when enabled and no bearer header is sent: the route is public. A signed-in caller with a cookie and no CSRF token is answered 202 like anyone |
| 409, 422 | Never (they would reveal state) |

Tenant behaviour: none for the caller; the server reads the domain owner in system scope.

Throttle keys (values Proposed, PO): per address = lower-case domain + local part cut at the first `+`; per domain (mails per hour); per organization (PENDING DOMAIN invitations); per source = client address forwarded by the trusted reverse proxy only (ADR 0015). The invitation and mail go to the address as entered. Items on the queue are lost on a restart (accepted residual).

Side effects only when eligible, produced by the worker after the response: one PENDING invitation (source DOMAIN, EMPLOYEE, default department), one Authentik invitation, one e-mail with `/if/flow/ww-invitation-enrollment/?itoken=...`.

## Domain allocation (Proposed; owner of the organization record is WW-13, see [consumed-from-other-stories.md](consumed-from-other-stories.md))

| Method, route | Role | Behaviour |
| --- | --- | --- |
| `GET /api/v1/organizations/{id}/email-domains` | FLEET_MANAGER; CLIENT_MANAGER of that organization (read) | 200 `{ "domains": ["a.example"] }`; another organization's id: 404 `ORGANIZATION_NOT_FOUND` (XD-14), same body as a missing id |
| `PUT /api/v1/organizations/{id}/email-domains` | FLEET_MANAGER | Replaces the list; CSRF required on the browser chain; `If-Match`/version as WW-13's organization update (to agree) |
| (HEAD) | as GET | own rule in `routes()` |

Errors for PUT: 401 no credential; 403 other roles incl. ADMIN and Client Manager; 404 unknown or non-client organization; 409 `DOMAIN_TAKEN` (shown to operators only, who see every organization); 422 `VALIDATION_FAILED` with field `domains[i]` (malformed, not ASCII-LDH after normalization, denied public-mailbox domain, more than N domains, N Proposed 10). Removing a domain revokes its pending DOMAIN invitations in the same transaction, after locking the domain row so that a concurrent registration cannot create or send a link afterwards.

Matrix rows these routes add (and for the public route: invalid bearer header 401, switch off 401/403, cookie without CSRF 202): anonymous 401; bearer and cookie wrong role 403; cookie without CSRF 403; client of B reading A's list 404; two-organization RLS check on `organization_domain`.

## Existing routes unchanged

`POST /api/v1/invitations` keeps its contract; the 403 versus 404 question (W85-Q11, W85-Q16) does not change it unless the PO decides so.
