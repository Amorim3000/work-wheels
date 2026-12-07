> Status: Draft for review, not approved. Prepared 2026-12-07.

# Contract (owned by WW-13): organization creation and vehicle allocation — REST

Proposed, pending review. The shape depends on RQ-1; both variants are given. Errors follow ADR 0016 (RFC 9457 Problem Details with `code`, `api/Problems.java`). Gate: `FLEET_MANAGER` only (other roles 403 before the handler, as today for `POST /api/v1/organizations`, SecurityConfiguration.java:134-135).

## Variant A (RQ-1 option A — recommended): create, then allocate

### `POST /api/v1/organizations` — unchanged
Request `{ "name": string }` (`@NotBlank`, ≤ 120). Response 201 `{ id, name, kind: "CLIENT", defaultDepartmentId }`. Errors: 400 `INVALID_REQUEST`, 409 `ORGANIZATION_EXISTS`.

### `POST /api/v1/organizations/{id}/allocations` — new
Request `{ "vehicleCount": integer }` (bounds: RQ-2; proposed ≥ 1).

| Outcome | Status | Body |
| --- | --- | --- |
| Allocated | 201 | `{ organizationId, allocatedVehicleIds: [uuid…], allocatedCount, capacityWarning: boolean }` — `capacityWarning` carries the BR23 margin warning from WW-105 |
| Not enough unallocated vehicles | 409 | Problem `code: "INSUFFICIENT_VEHICLES"`, extension `available: integer` |
| BR23 would be broken | 409 | Problem with the refusal code defined by WW-105 (cited, not defined here) |
| Unknown or non-client organization | 404 | Problem `code: "ORGANIZATION_NOT_FOUND"` |
| Invalid body | 400 | `INVALID_REQUEST` |

## Variant B (RQ-1 option B): one request

`POST /api/v1/organizations` request `{ name, vehicleCount, hubs: [ …per WW-105 hub contract… ] }`; same outcomes as above, and on any refusal no organization is created (WW-15).

## Not part of this contract

- First client administrator: existing `POST /api/v1/invitations` with `role: "CLIENT_MANAGER", organizationId` (WW-85). If RQ-4 option B is chosen, `administrator: { email, name }` is added to the creation request and errors 409 `IDENTITY_EXISTS` / `INVITATION_PENDING`, 502 `IDENTITY_PROVIDER_UNAVAILABLE` / `MAIL_UNAVAILABLE` (existing codes) become possible outcomes.
- `GET /api/v1/organizations` is unchanged; allocation counts are not added to the ADMIN view (RQ-6).
