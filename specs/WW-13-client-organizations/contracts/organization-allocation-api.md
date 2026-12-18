> Status: Draft, implemented 2026-12-12; not approved. Pending: XD-06 (AC rewording, PO); optional guard needs developer agreement.

# Contract (owned by WW-13): vehicle allocation to a client organization — REST

Staged flow (XD-06, Reviewer decision). Errors follow ADR 0016 (RFC 9457 Problem Details with top-level `code`) and XD-14. Handler in fleet's web adapter; gate `FLEET_MANAGER` only.

## `POST /api/v1/organizations` — unchanged (existing)

Request `{ "name": string }` (`@NotBlank`, ≤ 120). Response 201 `{ id, name, kind: "CLIENT", defaultDepartmentId }`. Errors as today: 400 `INVALID_REQUEST`, 409 `ORGANIZATION_EXISTS`. (The 400 differs from XD-14's 422 `VALIDATION_FAILED`; not changed by WW-13, escalated.)

## `POST /api/v1/organizations/{id}/vehicle-allocations` — new

Request:

```json
{ "vehicleCount": 10, "expectedAllocatedCount": 50 }
```

- `vehicleCount`: required whole number, 1 ≤ n ≤ 1 000 (limit of one atomic operation, see "Large requests"; the business limits are supply and BR23). Engineering recommendation.
- `expectedAllocatedCount`: optional whole number ≥ 0; the F the operator saw (double-submit guard, Engineering recommendation pending developer agreement). The UI always sends it.

| Outcome | Status | Body |
| --- | --- | --- |
| Allocated | 200 | `{ "organizationId", "allocatedVehicleIds": [uuid…], "allocatedCount": 10, "allocatedVehiclesTotal": 60, "warnings": [] }` |
| Allocated below the margin | 200 | as above with `"warnings": [{ "code": "HUB_MARGIN_LOW", "detail": "…", "sumEffectiveCapacity": 80, "allocatedVehicles": 61 }]` (same shape as the hub API; here `allocatedVehicles` is the total **after** the allocation, in the 409 problems it is the count **before**` |
| BR23 would be broken | 409 | Problem `code: "HUB_CAPACITY_BELOW_FLEET"` (WW-105 code), extensions `sumEffectiveCapacity`, `allocatedVehicles`, `requested` |
| Not enough eligible vehicles | 409 | Problem `code: "INSUFFICIENT_VEHICLES"`, extension `available` |
| Allocated count changed since the form was shown | 409 | Problem `code: "ALLOCATION_CHANGED"`, extension `allocatedVehicles` (optional guard) |
| Unknown organization, or the operator organization | 404 | Problem `code: "ORGANIZATION_NOT_FOUND"` |
| Invalid body | 422 | Problem `code: "VALIDATION_FAILED"`, `fields` |
| Not authenticated / role not `FLEET_MANAGER` | 401 / 403 | — |

Order of checks: validation → organization exists → BR23 (`admitAllocation`, locks the organization) → optional guard → vehicle supply. When both BR23 and supply would fail, the answer is `HUB_CAPACITY_BELOW_FLEET`.

Examples (C = sum of effective capacities, F = allocated before):

| C | F | vehicleCount | Eligible | Result |
| --- | --- | --- | --- | --- |
| 80 | 50 | 10 | 20 | 200, F = 60, no warning |
| 80 | 50 | 11 | 20 | 200, F = 61, `HUB_MARGIN_LOW` |
| 80 | 50 | 31 | 40 | 409 `HUB_CAPACITY_BELOW_FLEET` |
| 0 | 0 | 1 | 20 | 409 `HUB_CAPACITY_BELOW_FLEET` (new organization without hubs) |
| 80 | 0 | 3 | 2 | 409 `INSUFFICIENT_VEHICLES`, `available: 2` |

## Not part of this contract

- First client administrator: existing `POST /api/v1/invitations` with `role: "CLIENT_MANAGER", organizationId` (WW-85), as a separate step (Reviewer decision, RQ-4). Its errors (409 `IDENTITY_EXISTS` / `INVITATION_PENDING`, 502 `IDENTITY_PROVIDER_UNAVAILABLE` / `MAIL_UNAVAILABLE`) never affect the organization or its allocation.
- `GET /api/v1/organizations` is unchanged; allocation data is not added to the `ADMIN` view (Reviewer decision, RQ-6).
- Deallocation and reading the allocated count: not provided (the count is WW-105's). The UI counts the vehicles the operator already reads.

## `GET /api/v1/vehicle-pool` — what could be allocated now

Fleet manager only (401/403 otherwise). Response 200 `{ "availableVehicles": n }`: unallocated `AVAILABLE` vehicles without an unresolved maintenance ticket, counted with the same step the allocation uses to choose candidates. Informative only: nothing is locked and the allocation decides again.

`available` in `INSUFFICIENT_VEHICLES` and this count describe the pool as read at one moment. A vehicle that enters the pool afterwards (returned, or its ticket resolved) is not taken and not counted; a new request finds it. There are no automatic retries.

## Large requests

Each allocated vehicle holds one advisory lock until commit, in PostgreSQL's shared lock table (about 6 400 entries with the defaults this project runs: `max_locks_per_transaction` 64 × `max_connections` 100, unchanged). Vehicles that already have a ticket are left out before locking. Local measurements (2026-12-13, PostgreSQL 18 in a container, one laptop; not a capacity or performance result):

| Pool | With tickets | Requested | Time | Advisory locks |
| --- | --- | --- | --- | --- |
| 10 000 | 0 | 1 | 0.2 s | 1 |
| 10 000 | 0 | 1 000 | 2.6 s | 1 000 |
| 10 000 | 9 000 | 1 000 | 2.0 s | 1 000 |
| 20 000 | 19 000 | 1 000 | 1.8 s | 1 000 |

Before this change: 10 000 vehicles took 75 s and 10 000 locks, and 1 000 requested from a pool of 20 000 with 19 000 ticketed failed with `out of shared memory`. The organization row stays locked for the duration of the request.
