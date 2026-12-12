> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-15 (LAST_CLIENT_MANAGER), XD-15c (role-removal effects), Q14; developer contracts with WW-86 and WW-23.

# Contract (owned by WW-22): departments and memberships REST API

Owner: WW-22. Shape only; consumers cite this file and do not redefine it. Error conventions per XD-14. The role-change rules are the shared membership policy with WW-86 (XD-15); WW-86's own endpoint `PUT /api/v1/admin/accounts/{subject}/roles` uses the same service and is defined in the WW-86 spec; it has its own route rule (ADMIN, FLEET_MANAGER), and fleet managers and admins change roles only through it. The refusal codes of the shared operation are defined once in this file (below).

Conventions (ADR 0016, as built): base path `/api/v1`; errors are RFC 9457 `application/problem+json` with a top-level `code`; browser mutations need the CSRF header `X-XSRF-TOKEN` (ADR 0014); bearer tokens for machine clients. The organization is always the caller's client-manager membership organization (`MembershipService.findBySubjectAndRole(subject, CLIENT_MANAGER)`), never a request field.

Route gates (to be added to `iam/SecurityConfiguration.java` beside the existing ones, lines 132-137): every route below `hasRole("CLIENT_MANAGER")`. No operator access in this story (DEC-15). A caller who also holds an operator role is still limited to his client organization by the explicit filter.

## Departments

### `POST /api/v1/departments`

Request: `{ "name": string }`, trimmed, 1-120 characters (column limit `V3__identity.sql:15`); uniqueness ignores case (DEC-14). Any `organizationId` in the body is ignored.

The new department gets quota = F through WW-23's initial-quota rule (DEC-20, Developer contract with WW-23): in one transaction, lock the organization row `FOR SHARE`, read F under it, insert. Needs WW-23's migration (`department.quota NOT NULL`). The quota is read and changed through WW-23's endpoints.

| Result | Status | Body / `code` |
| --- | --- | --- |
| Created | `201` | `{ "id": uuid, "name": string, "isDefault": false }` |
| Name already used in the caller's organization (ignoring case and surrounding spaces) | `409` | `DEPARTMENT_EXISTS` |
| Blank or too long | `422` | `VALIDATION_FAILED` with `fields` (ADR 0016 addendum) |
| Not a client manager | `403` | `ACCESS_DENIED` |

### `GET /api/v1/departments`

`200`, array of `{ "id", "name", "isDefault" }` for the caller's organization only, ordered by name. An organization with only its default department returns one element.

## Memberships (employees)

The resource is identified by the OIDC subject (`sub`), the immutable key of a membership (Spec §3.1).

### `GET /api/v1/memberships`

`200`, array of members of the caller's organization:

```json
{ "subject": "string", "name": "string|null", "email": "string|null", "departmentId": "uuid|null", "departmentName": "string|null", "roles": ["EMPLOYEE"], "status": "ACTIVE|DEACTIVATED" }
```

`name` and `email` come from the account profile shared with WW-86 (DEC-16, Developer contract); `null` until that source exists. The UI shows name and e-mail, not the subject. `roles` lists all roles held in the organization (read-only beyond `EMPLOYEE`). No member of another organization is ever listed. A deactivated member (WW-86) is still listed with `status: "DEACTIVATED"`, shown as "Deactivated" and read-only; memberships are kept (DEC-19).

### `GET /api/v1/memberships/{subject}`

`200` with the member above; `404 MEMBER_NOT_FOUND` when the subject has no membership in the caller's organization (unknown subject and another organization's subject give the same body except `instance`; XD-14).

### `PUT /api/v1/memberships/{subject}`

Declarative placement: the request states the target department and the target set of roles **within the caller's authority**. For a client manager that set is `[]` or `["EMPLOYEE"]` (D-WW22-01).

Request: `{ "departmentId": uuid, "roles": ["EMPLOYEE"] }`, `roles` without duplicates.

| Result | Status | `code` |
| --- | --- | --- |
| Applied (or already in that state: idempotent) | `200` | member body |
| Subject not in the caller's organization | `404` | `MEMBER_NOT_FOUND` |
| `departmentId` unknown or in another organization | `404` | `DEPARTMENT_NOT_FOUND` |
| A role other than `EMPLOYEE` (`CLIENT_MANAGER`, `FLEET_MANAGER`, `TECHNICIAN`, `ADMIN`), or the caller's own subject | `403` | `TARGET_NOT_ALLOWED` |
| Member's account deactivated | `409` | `ACCOUNT_DEACTIVATED` (DEC-19) |
| Would leave the person with no role in the organization | `409 LAST_ROLE` | provisional; same code as WW-86 (Q14, Pending PO approval) |
| Removing `EMPLOYEE` while the person has a trip in progress | `409` | `ACTIVE_TRIP` (DEC-10, Pending PO approval, XD-15c; active once WW-87 exists) |
| Missing `departmentId`, malformed body, unknown role name | `422` | `VALIDATION_FAILED` |

`409 LAST_CLIENT_MANAGER` (DEC-08, Pending PO approval) is part of the shared service; a client manager cannot reach it through this route because he cannot remove `CLIENT_MANAGER`. It is reached through WW-86 role changes and deactivation.

Semantics:
- One transaction; locks `account → membership` (XD-17). `EMPLOYEE` is added or removed to match the request; roles the caller may not manage are left as they are.
- Every resulting membership row of that subject in the organization carries the same `departmentId` (DEC-11).
- Takes effect from the member's next request. For removals this holds today; for additions it depends on DEC-09 (local memberships as the role authority, ADR amendment pending).
- A transfer never touches bookings (BR19, XD-08). Removing `EMPLOYEE` cancels the person's bookings not yet started (future and in the open start window, no trip) free of charge and releases quota (DEC-10, Pending PO approval, XD-15c), through the WW-30/WW-31 operation; this is the only path in the product where a role removal touches bookings.
- Repeating the same request returns `200` with the current state.

## Shared role operation: refusal codes (defined once here; WW-86 cites this)

Coordinator decision 2026-12-07 (XD-14, XD-15). Both endpoints over the shared role-change service, `PUT /api/v1/memberships/{subject}` (here) and `PUT /api/v1/admin/accounts/{subject}/roles` (WW-86), use exactly this code set:

| Refusal | Status | `code` |
| --- | --- | --- |
| Any `MembershipPolicy` refusal: a role outside the actor's rows, `ADMIN`, a target outside the actor's authority, or the caller's own subject (self-target) | `403` | `TARGET_NOT_ALLOWED` |
| Unknown member, or member outside the caller's organization | `404` | `MEMBER_NOT_FOUND` |
| Would leave the person with no role (provisional, Q14, Pending PO approval) | `409` | `LAST_ROLE` |

When both apply, `LAST_CLIENT_MANAGER` is answered (the organization-level guard comes first); a foreign subject gets the same answer as an unknown one, whatever the requested role. *Engineering recommendation (test-design findings).*
| Would leave an operational organization without an active client manager (DEC-08, Pending PO approval) | `409` | `LAST_CLIENT_MANAGER` |
| Target account deactivated (DEC-19) | `409` | `ACCOUNT_DEACTIVATED` |
| Malformed body, unknown role name, duplicate role | `422` | `VALIDATION_FAILED` |

A caller without the route's role gets `403 ACCESS_DENIED` from the route gate, before the policy runs. Only on this story's endpoint, because only a client manager can remove `EMPLOYEE`: `409 ACTIVE_TRIP` (DEC-10) and `404 DEPARTMENT_NOT_FOUND`.

## Not in this contract

Department rename/delete, default-department change, creating identities (invitations stay `POST /api/v1/invitations`, WW-85/WW-86), account deactivation and admin role changes (WW-86, same shared service).
