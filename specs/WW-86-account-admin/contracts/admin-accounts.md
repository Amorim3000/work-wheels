> Status: Draft for review, not approved. Prepared 2026-12-07.

# Contract owned by WW-86: admin account API

Proposed, pending review. Conventions per ADR 0016 (`/api/v1`, RFC 9457 Problem Details with a stable `code`, `api/Problems`). Cookie path needs `X-XSRF-TOKEN` on mutations (ADR 0014).

All routes: `hasRole("ADMIN")`. No session/token → 401. Any other role → 403 (AC4). Admin gets no business data beyond what is listed.

## `GET /api/v1/admin/accounts`

Lists accounts and invitations in the admin's scope ([NEEDS CLARIFICATION: scope and fields, Q1/Q2]).

```json
[
  { "kind": "INVITATION", "id": "uuid", "email": "a@example.test", "name": "…",
    "roles": ["CLIENT_MANAGER"], "organizationId": "uuid", "organizationName": "…",
    "status": "PENDING", "expiresAt": "2026-12-10T10:00:00Z" },
  { "kind": "ACCOUNT", "subject": "uuid", "email": "…", "name": "…",
    "roles": ["EMPLOYEE"], "organizationId": "uuid", "organizationName": "…",
    "status": "ACTIVE | DEACTIVATED", "identityProviderPending": false }
]
```

## `POST /api/v1/admin/accounts/{subject}/deactivation`

No body. Idempotent.

| Outcome | Status | Body |
| --- | --- | --- |
| Deactivated (or already) | 200 | `{ "subject", "status": "DEACTIVATED", "cancelledBookings": n, "identityProviderPending": bool }` |
| Active trip | 409 | `code: ACTIVE_TRIP` |
| Not allowed by policy (Q2) | 409 or 403 | `code: [NEEDS CLARIFICATION (Q2)]` |
| Unknown subject | 404 | `code: NOT_FOUND` |
| Authentik down after local commit | 200 | `identityProviderPending: true` (local part done) |

## `PUT /api/v1/admin/accounts/{subject}/roles`

[NEEDS CLARIFICATION: replace vs add/remove, allowed roles, ADMIN (Q3, Q8)]. Proposed body: `{ "roles": ["CLIENT_MANAGER"], "organizationId": "uuid", "departmentId": "uuid?" }`. 200 with the new roles; 400 `INVALID_REQUEST`; 409 `ACCOUNT_DEACTIVATED`.

## `POST /api/v1/invitations` (existing, unchanged shape)

Refusal codes kept: `IDENTITY_EXISTS`, `INVITATION_PENDING` (409). Possible addition `ACCOUNT_DEACTIVATED` only if Q5 approves.

## Consumed contracts (not defined here)

- **Cancel future bookings of a person / active-trip check:** owned by WW-30/WW-31 (booking) and WW-87 (trip). **To agree** with the booking owner. What WW-86 needs, stated as requirements, not as a shape: runs in the caller's transaction; no charge; quota released exactly once; returns the number cancelled; refuses or reports an active trip; trip start and booking creation serialize with deactivation on a shared lock. See plan.md "Deactivation flow".
- **Technical metrics panel:** per WW-117 plan.
