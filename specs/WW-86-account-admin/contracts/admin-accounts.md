> Status: Draft — review consolidated 2026-12-07; not approved. Pending: see `spec.md` status line.

# Contracts: WW-86 — Account administration

Conventions per ADR 0016 and XD-14: `/api/v1`, RFC 9457 Problem Details with a top-level `code`; 401 unauthenticated, 403 role or target outside the actor's authority, 404 unknown or outside the caller's tenant, 409 state-dependent refusal, 422 `VALIDATION_FAILED` only. Cookie path needs `X-XSRF-TOKEN` on mutations (ADR 0014). Repeating a valid operation returns 200 with the current state.

## Provided by WW-86 (platform administration, ADMIN only)

All routes under `/api/v1/admin/**`: `hasRole("ADMIN")`. No credentials → 401; any other role → 403 (AC4). Responses carry no booking, trip or other business data.

### `GET /api/v1/admin/accounts?query=&status=&page=`

```json
{ "items": [
  { "kind": "INVITATION", "id": "uuid", "email": "a@example.test",
    "roles": ["CLIENT_MANAGER"], "organizationId": "uuid", "organizationName": "…",
    "status": "PENDING | EXPIRED", "expiresAt": "2026-12-10T10:00:00Z" },
  { "kind": "ACCOUNT", "subject": "uuid", "email": "…", "name": "…",
    "roles": ["EMPLOYEE"], "organizationId": "uuid", "organizationName": "…",
    "status": "ACTIVE | DEACTIVATED | DEACTIVATED_SYNC_PENDING" }
], "page": 0, "total": 42 }
```

One database query per page; no per-row Authentik call. Name and e-mail origin: review question Q16.

### `POST /api/v1/admin/accounts/{subject}/deactivation`

No body. Idempotent.

| Outcome | Status | Body / code |
| --- | --- | --- |
| Deactivated now or already | 200 | `{ "subject", "status": "DEACTIVATED" \| "DEACTIVATED_SYNC_PENDING", "cancelledBookings": n }` (`n` = 0 on a repeat) |
| Active trip | 409 | `ACTIVE_TRIP` |
| Last active Client Manager (Pending PO approval) | 409 | `LAST_CLIENT_MANAGER` |
| Target is ADMIN or the caller | 403 | `TARGET_NOT_ALLOWED` |
| Unknown subject | 404 | `ACCOUNT_NOT_FOUND` |

Authentik failure after commit is not an error for the caller: 200 with `DEACTIVATED_SYNC_PENDING`.

### Platform health page

Frontend route only; it uses the WW-117 endpoint and component (XD-18) and the existing `/actuator/health`. No new backend endpoint.

## Shared with WW-22 (Developer contract with WW-22)

One membership policy and one role-change operation (WW86-D02 = D-WW22-01). Two external endpoints share that one operation (coordinator decision, following the WW-22 review): `PUT /api/v1/memberships/{subject}` (organization management, WW-22) and `PUT /api/v1/admin/accounts/{subject}/roles` (platform administration, WW-86). The admin endpoint takes roles only, never a `departmentId`, and never changes the identity's tenant. Both apply the authorization rows below through the same policy; removing a person's only role is refused with `409 LAST_ROLE` on both.

| Actor | May set | Target scope |
| --- | --- | --- |
| ADMIN | FLEET_MANAGER, CLIENT_MANAGER | any non-ADMIN account; CLIENT_MANAGER only inside the account's existing client organization |
| FLEET_MANAGER | CLIENT_MANAGER, TECHNICIAN | same rule |
| CLIENT_MANAGER | EMPLOYEE | own organization only (other organization → 404) |
| EMPLOYEE, TECHNICIAN | nothing | 403 |

- Body sets the actor-manageable roles; other roles untouched. ADMIN in the body → 403; self → 403; tenant never changes.
- Refusals: `409 ACCOUNT_DEACTIVATED`, `409 LAST_ROLE` when the request would leave the person with no role (provisional, Pending PO approval, WW-22 Q14; leaving goes through deactivation), `409 LAST_CLIENT_MANAGER` (Pending PO approval), `409 ACTIVE_TRIP` when EMPLOYEE is removed during an active trip (WW86-D04, Pending PO approval), `422 VALIDATION_FAILED`.
- Success: 200 with the new role set and `cancelledBookings` (non-zero only when EMPLOYEE was removed).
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
| WW-117 | Health and technical-metrics panel, platform view, existing permissions | Agreed (XD-18, WW-117 RQ7/RQ10) |
| Authentik | Disable a user by UUID; service-account permission (Q13) | Not empirically validated |
