> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-15 (LAST_CLIENT_MANAGER, role-removal effects), Q14.

# Contract (owned by WW-22): departments and memberships REST API

Owner: WW-22. Shape only; consumers cite this file and do not redefine it. Error conventions per XD-14. The role-change rules are the shared membership policy with WW-86 (XD-15); WW-86's own endpoint `PUT /api/v1/admin/accounts/{subject}/roles` uses the same service and is defined in the WW-86 spec.

Conventions (ADR 0016, as built): base path `/api/v1`; errors are RFC 9457 `application/problem+json` with a top-level `code`; browser mutations need the CSRF header `X-XSRF-TOKEN` (ADR 0014); bearer tokens for machine clients. The organization is always the caller's client-manager membership organization (`MembershipService.findBySubjectAndRole(subject, CLIENT_MANAGER)`), never a request field.

Route gates (to be added to `iam/SecurityConfiguration.java` beside the existing ones, lines 132-137): every route below `hasRole("CLIENT_MANAGER")`. No operator access in this story (DEC-15). A caller who also holds an operator role is still limited to his client organization by the explicit filter.

## Departments

### `POST /api/v1/departments`

Request: `{ "name": string }`, trimmed, 1-120 characters (column limit `V3__identity.sql:15`); uniqueness ignores case (DEC-14). Any `organizationId` in the body is ignored.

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
{ "subject": "string", "name": "string|null", "email": "string|null", "departmentId": "uuid|null", "departmentName": "string|null", "roles": ["EMPLOYEE"] }
```

`name` and `email` come from the account profile shared with WW-86 (DEC-16, Developer contract); `null` until that source exists. The UI shows name and e-mail, not the subject. `roles` lists all roles held in the organization (read-only beyond `EMPLOYEE`). No member of another organization is ever listed.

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
| A role other than `EMPLOYEE` (`CLIENT_MANAGER`, `FLEET_MANAGER`, `TECHNICIAN`, `ADMIN`), or the caller's own subject | `403` | `ACCESS_DENIED` |
| Would leave the person with no role in the organization | `409 LAST_ROLE` | provisional; same code as WW-86 (Q14, Pending PO approval) |
| Removing `EMPLOYEE` while the person has an active trip | `409` | `ACTIVE_TRIP` (DEC-10, Pending PO approval; active once WW-87 exists) |
| Missing `departmentId`, malformed body, unknown role name | `422` | `VALIDATION_FAILED` |

`409 LAST_CLIENT_MANAGER` (DEC-08, Pending PO approval) is part of the shared service; a client manager cannot reach it through this route because he cannot remove `CLIENT_MANAGER`. It is reached through WW-86 role changes and deactivation.

Semantics:
- One transaction; locks `account → membership` (XD-17). `EMPLOYEE` is added or removed to match the request; roles the caller may not manage are left as they are.
- Every resulting membership row of that subject in the organization carries the same `departmentId` (DEC-11).
- Takes effect from the member's next request. For removals this holds today; for additions it depends on DEC-09 (local memberships as the role authority, ADR amendment pending).
- A transfer never touches bookings (BR19, XD-08). Removing `EMPLOYEE` cancels the person's future bookings free of charge and releases quota (DEC-10, Pending PO approval), through the WW-30/WW-31 operation.
- Repeating the same request returns `200` with the current state.

## Not in this contract

Department rename/delete, default-department change, creating identities (invitations stay `POST /api/v1/invitations`, WW-85/WW-86), account deactivation and admin role changes (WW-86, same shared service).
