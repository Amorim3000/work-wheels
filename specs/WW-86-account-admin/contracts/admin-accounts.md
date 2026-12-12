> Status: Draft — review consolidated 2026-12-07; not approved. Pending: see `spec.md` status line.

# Contracts: WW-86 — Account administration

Conventions per ADR 0016 and XD-14: `/api/v1`, RFC 9457 Problem Details with a top-level `code`; 401 unauthenticated, 403 role or target outside the actor's authority, 404 unknown or outside the caller's tenant (id in the path or the body, XD-14), 409 state-dependent refusal, 422 `VALIDATION_FAILED` only. Cookie path needs `X-XSRF-TOKEN` on mutations (ADR 0014). Repeating a valid operation returns 200 with the current state.

## Provided by WW-86 (platform administration, ADMIN only)

All routes under `/api/v1/admin/**`: `hasRole("ADMIN")`, except `PUT /api/v1/admin/accounts/{subject}/roles`, which has its own rule declared before it: `hasAnyRole("ADMIN", "FLEET_MANAGER")` (coordinator decision 2026-12-07). No credentials → 401; any other role → 403 (AC4). Responses carry no booking, trip or other business data.

### `GET /api/v1/role-targets?query=&page=&size=` (added 2026-12-12, pending review)

`hasRole("FLEET_MANAGER")` only: the way a Fleet Manager chooses the account for the role change below, without opening the administrator's list. `query` is required (3 to 200 characters, else `422 VALIDATION_FAILED`) and matches part of a name or of the e-mail before the `@`, or the whole e-mail, so a domain does not list everyone. Somebody who guesses name fragments still finds the accounts they may change. Only active accounts of an organization; never an account holding `ADMIN`, the caller or an invitation. Same page shape as the list, with `kind: "ACCOUNT"`. Every list entry also carries `organizationKind` (`OPERATOR`/`CLIENT`), so the page offers only roles that organization can hold; the backend still refuses the others.

### `GET /api/v1/admin/accounts?query=&status=&page=`

```json
{ "items": [
  { "kind": "INVITATION", "id": "uuid", "email": "a@example.test",
    "roles": ["CLIENT_MANAGER"], "organizationId": "uuid", "organizationName": "…",
    "status": "PENDING | EXPIRED", "expiresAt": "2026-12-10T10:00:00Z" },
  { "kind": "ACCOUNT", "subject": "uuid", "email": "…", "name": "…",
    "roles": ["EMPLOYEE"], "organizationId": "uuid", "organizationName": "…",
    "status": "ACTIVE | DEACTIVATED | DEACTIVATED_SYNC_PENDING" }
], "page": 0, "size": 20, "total": 42 }
```

*(2026-12-12, implementation: `size` is the page size actually applied, 1–100, default 20; `query` is at most 200 characters; an unknown `status` or a size outside 1–100 is `422 VALIDATION_FAILED`. Absent fields (`id` on an account, `subject` and `name` on an invitation, `expiresAt` on an account) are left out.)*

One database query per page; no per-row Authentik call. Name and e-mail origin: review question Q16. Runs as a bounded, read-only system-scope read opened after the role check and before any transaction (research R4).

### `POST /api/v1/admin/accounts/{subject}/deactivation`

No body. Idempotent.

| Outcome | Status | Body / code |
| --- | --- | --- |
| Deactivated now or already | 200 | `{ "subject", "status": "DEACTIVATED" \| "DEACTIVATED_SYNC_PENDING", "cancelledBookings": n }` (`n` = 0 on a repeat) |
| Active trip | 409 | `ACTIVE_TRIP` |
| Last active Client Manager (Pending PO approval) | 409 | `LAST_CLIENT_MANAGER` |
| Target is ADMIN or the caller | 403 | `TARGET_NOT_ALLOWED` |
| Unknown subject | 404 | `MEMBER_NOT_FOUND` (same code as the role change for the same target; XD-14) |

Authentik failure after commit is not an error for the caller: 200 with `DEACTIVATED_SYNC_PENDING`.

### `PUT /api/v1/admin/accounts/{subject}/roles`

Built by WW-86; calls the shared role-change service built by WW-22 (see below). Actors: ADMIN and FLEET_MANAGER (route rule above); the shared MembershipPolicy allows each actor only its own rows.

Request:

```json
{ "roles": ["CLIENT_MANAGER"] }
```

`roles`: the target set of the roles the actor manages (ADMIN: `FLEET_MANAGER`, `CLIENT_MANAGER`; FLEET_MANAGER: `CLIENT_MANAGER`, `TECHNICIAN`), no duplicates, may be empty. Roles the actor does not manage are left untouched and must not appear in the body. No `departmentId`, no organization.

Response `200`:

```json
{ "subject": "uuid", "roles": ["CLIENT_MANAGER", "EMPLOYEE"] }
```

`roles` lists every role the account holds after the change, including roles the actor does not manage. A repeat with the same body returns `200` with the current state. No booking is ever cancelled through this endpoint: ADMIN and FLEET_MANAGER never manage `EMPLOYEE` (booking effects of removing `EMPLOYEE` are WW-22's, DEC-10).

| Outcome | Status | Body / code |
| --- | --- | --- |
| Applied, or already in that state | 200 | body above |
| Caller neither ADMIN nor FLEET_MANAGER | 403 | route rule (`ACCESS_DENIED`) |
| Policy refusal: a role outside the actor's rows or `ADMIN` in the body, target is ADMIN, or target is the caller | 403 | `TARGET_NOT_ALLOWED` |
| Unknown subject | 404 | `MEMBER_NOT_FOUND` |
| Target account deactivated | 409 | `ACCOUNT_DEACTIVATED` |
| Would leave the person with no role (provisional, Pending PO approval) | 409 | `LAST_ROLE` |
| Last active Client Manager (Pending PO approval) | 409 | `LAST_CLIENT_MANAGER` |
| Malformed body, unknown role name, duplicate role | 422 | `VALIDATION_FAILED` |

The policy, `404` and `409` codes are the shared role operation's code set, defined once in WW-22 `contracts/departments-api.md` and passed through unchanged here (coordinator decision 2026-12-07).

The target lookup (account status, memberships, client organization) is a bounded, read-only system-scope read before the transaction; the write transaction runs under the target's organization scope (research R4).

### Platform health page

Frontend route only; it uses the WW-117 endpoint and component (XD-18). The health status comes from the `platformHealth` field (`UP` / `DOWN` / `UNKNOWN`) of the WW-117 response, visible to FLEET_MANAGER and ADMIN (Developer contract with WW-117, WW86-D06). The page never calls `/actuator/health`, which the browser cannot reach (`app/frontend/nginx.conf:16,29`; `app/compose.deploy.yml:27-28`). No new backend endpoint.

## Shared with WW-22 (Developer contract with WW-22)

One membership policy and one role-change operation (WW86-D02 = D-WW22-01), built by WW-22 together with the last-Client-Manager guard; WW-86 builds the `account` table, the role gate, deactivation and its own endpoint above (ownership in `spec.md` → Dependencies). Two external endpoints share that one operation (coordinator decision, following the WW-22 review): `PUT /api/v1/memberships/{subject}` (organization management, WW-22) and `PUT /api/v1/admin/accounts/{subject}/roles` (platform administration, WW-86). The admin endpoint takes roles only, never a `departmentId`, and never changes the identity's tenant. Both apply the authorization rows below through the same policy; removing a person's only role is refused with `409 LAST_ROLE` on both.

| Actor | May set | Target scope |
| --- | --- | --- |
| ADMIN | FLEET_MANAGER, CLIENT_MANAGER | any non-ADMIN account; CLIENT_MANAGER only inside the account's existing client organization |
| FLEET_MANAGER | CLIENT_MANAGER, TECHNICIAN | same rule |
| CLIENT_MANAGER | EMPLOYEE | own organization only (other organization → 404) |
| EMPLOYEE, TECHNICIAN | nothing | 403 |

- Body sets the actor-manageable roles; other roles untouched; tenant never changes.
- Refusal codes: one code set for both endpoints, defined in WW-22 `contracts/departments-api.md` (`403 TARGET_NOT_ALLOWED` for every policy refusal including self-target, `404 MEMBER_NOT_FOUND`, `409 LAST_ROLE`, `409 LAST_CLIENT_MANAGER`, `409 ACCOUNT_DEACTIVATED`, `422 VALIDATION_FAILED`). `409 ACTIVE_TRIP` and cancelled bookings arise only on the WW-22 endpoint, when a client manager removes `EMPLOYEE` (WW-22 DEC-10).
- Success: 200 with the new role set.
- Effect from the next request on both paths (WW86-D01).

## Consumed (needs agreement; WW-86 states needs, not signatures)

| From | Need | State |
| --- | --- | --- |
| WW-85 (Afonso) | Provisioning creates the `account` row; profile data minimum (Q16); sign-in refusal for disabled identities stays WW-85's | Developer contract, not agreed |
| WW-30 (Afonso, as WW-30 developer) | Booking creation takes the account row `FOR SHARE` and refuses an inactive account; booking stores `department_id` (BR19) | Developer contract, not agreed |
| WW-31 | Cancel a person's bookings without trip (future and open-window), free of charge, idempotent, inside the caller's transaction and tenant scope; returns the count; never touches charges | Developer contract, not agreed |
| WW-87 | `hasActiveTrip(subject)` consistent with trip start; trip start takes the account row `FOR SHARE` and refuses an inactive account; a trip with deposit `PENDING` is not active; P-4 reconciliation when a booking is cancelled | Developer contract, not agreed |
| WW-88 | "Trip ended" = returned or closed by the operator; from then deactivation is allowed | Developer contract, not agreed |
| WW-24 | Cancelled bookings are not usage; attribution by stored department (XD-08) | Information, no change needed |
| WW-23 / WW-30 | Quota = simultaneous use, no counter (XD-07); cancellation frees it by no longer counting | Agreed in register |
| WW-117 | Health and technical-metrics panel, platform view, existing permissions; `platformHealth` field (`UP` / `DOWN` / `UNKNOWN`) for FLEET_MANAGER and ADMIN | Panel agreed (XD-18, WW-117 RQ7/RQ10); `platformHealth`: Developer contract with WW-117 |
| Authentik | Disable a user by UUID; service-account permission (Q13) | Not empirically validated |
