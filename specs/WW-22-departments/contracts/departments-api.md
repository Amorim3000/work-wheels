> Status: Draft for review, not approved. Prepared 2026-12-07.

# Contract (owned by WW-22): departments and memberships REST API

Proposed, pending review. Owner: WW-22. Shape only; consumers cite this file and do not redefine it.

Conventions (ADR 0016, as built): base path `/api/v1`; errors are RFC 9457 `application/problem+json` with a top-level `code`; browser mutations need the CSRF header `X-XSRF-TOKEN` (ADR 0014); bearer tokens for machine clients. The organization is always the caller's client-manager membership organization (`MembershipService.findBySubjectAndRole(subject, CLIENT_MANAGER)`), never a request field.

Route gates (to be added to `iam/SecurityConfiguration.java` beside the existing ones, lines 132-137): every route below `hasRole("CLIENT_MANAGER")`. Operator read access is open (Q12).

## Departments

### `POST /api/v1/departments`

Request: `{ "name": string }`, trimmed, 1-120 characters (column limit `V3__identity.sql:15`).

| Result | Status | Body / `code` |
| --- | --- | --- |
| Created | `201` | `{ "id": uuid, "name": string, "isDefault": false }` |
| Name already used in the caller's organization | `409` | `DEPARTMENT_EXISTS` |
| Blank or too long | `422` | `VALIDATION_FAILED` with `fields` (ADR 0016 addendum). Note: the existing provisioning handler answers `400 INVALID_REQUEST`; which one applies is review question Q13 |
| Not a client manager | `403` | `ACCESS_DENIED` |

### `GET /api/v1/departments`

`200`, array of `{ "id", "name", "isDefault" }` for the caller's organization only, ordered by name. An organization with only its default department returns one element.

## Memberships (employees)

The resource is identified by the OIDC subject (`sub`), the immutable key of a membership (Spec §3.1).

### `GET /api/v1/memberships`

`200`, array of members of the caller's organization:

```json
{ "subject": "string", "email": "string|null", "departmentId": "uuid", "departmentName": "string", "roles": ["EMPLOYEE"] }
```

`email` source is open (Q8); `null` when unknown. No member of another organization is ever listed.

### `GET /api/v1/memberships/{subject}`

`200` with the member above; `404 MEMBER_NOT_FOUND` when the subject has no membership in the caller's organization (unknown subject and another organization's subject give the same body except `instance`; Q9).

### `PUT /api/v1/memberships/{subject}`

Declarative placement: the request states the complete target department and role set.

Request: `{ "departmentId": uuid, "roles": ["EMPLOYEE", ...] }`, `roles` non-empty, no duplicates.

| Result | Status | `code` |
| --- | --- | --- |
| Applied (or already in that state: idempotent) | `200` | member body |
| Subject not in the caller's organization | `404` | `MEMBER_NOT_FOUND` |
| `departmentId` missing or in another organization | `404` | `DEPARTMENT_NOT_FOUND` (Q9) |
| A role outside the caller's grantable set (Q1), always including `ADMIN`, `FLEET_MANAGER`, `TECHNICIAN` | `403` | `ACCESS_DENIED` |
| Would remove the organization's last client manager | open | Q7 |
| Empty or malformed body | `422` | `VALIDATION_FAILED` (Q13) |

Semantics:
- One transaction. Roles in the request and not held are added; held roles not in the request are removed, only among roles the caller may grant (Q1). Roles the caller may not grant are left as they are.
- Every resulting membership row of that subject in the organization carries the same `departmentId` (see [data-model.md](../data-model.md), Q4).
- Takes effect from the member's next request (per-request refresh, `ProvisionedSessionFilter`).
- Never touches bookings (BR19).

## Not in this contract

Department rename/delete, default-department change, creating identities (invitations stay `POST /api/v1/invitations`, WW-85/WW-86), account deactivation (WW-86).
