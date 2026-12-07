> Status: Draft for review, not approved. Prepared 2026-12-07.

# C1 — Vehicle lifecycle REST operations (owner: WW-91)

**Proposed, pending review.** Route names and error codes are engineering choices. Behaviour follows [spec.md](../spec.md).

## Conventions reused from WW-25 (on main)

- **Resource:** `/api/v1/vehicles/{id}` (`fleet/adapter/web/VehicleController.java:26`).
- **Body:** `VehicleResponse` (`fleet/adapter/web/VehicleResponse.java`), which already holds `state`, `active` and `version`.
- **Errors:** RFC 9457 Problem Details through `api/Problems` with a `code` member (`VehicleExceptionHandler.java`).
- **Version:** an optimistic `version` is required, as on edit (vehicle contract H13).
- **Allowed methods:** CORS allows only GET, POST, PUT and OPTIONS (`iam/SecurityConfiguration.java:161`), so actions use POST.
- **Access:** route gates in `SecurityConfiguration.routes`, which ends in `denyAll()`. New matchers are required.

## Operations

| Operation | Request | Success | Role |
| --- | --- | --- | --- |
| Activate | `POST /api/v1/vehicles/{id}/activate` `{ "version": 3 }` | `200` `VehicleResponse` (`active: true`, state unchanged) | `FLEET_MANAGER` |
| Deactivate | `POST /api/v1/vehicles/{id}/deactivate` `{ "version": 3 }` | `200` `VehicleResponse` (`active: false`, state unchanged); emits C2 | `FLEET_MANAGER` |
| Retire | `POST /api/v1/vehicles/{id}/retire` `{ "version": 3 }` | `200` `VehicleResponse` (`state: RETIRED`; `active` per Q8) | `FLEET_MANAGER` |

A repeated activate or deactivate (Q10, proposed): `200` with no change and no history entry.

## Errors

| HTTP | `code` | When | Extra members |
| --- | --- | --- | --- |
| 401 | (security) | No session or token | — |
| 403 | (security) | Any role other than `FLEET_MANAGER` (AC6) | — |
| 404 | `VEHICLE_NOT_FOUND` | Unknown or malformed id; for an organization-scoped caller, also another organization's vehicle (ADR 0016) | — |
| 409 | `VEHICLE_LIFECYCLE_CONFLICT` (new) | The current state forbids the operation: retired (any operation), retire while In use, plus the open guards Q6/Q7 | `currentState`, `active` (AC4: "the error shows the current state") |
| 409 | `VEHICLE_VERSION_CONFLICT` | Stale `version` or a concurrent change | — |
| 422 | `VALIDATION_FAILED` | Missing `version` | `fields` |

The existing edit refusal `409 VEHICLE_NOT_EDITABLE` gains the same `currentState` member, so AC4 holds for edit too (FR-008). The code stays unchanged so PR #79's UI mapping (`VEHICLE_NOT_EDITABLE: "Retired vehicles cannot be edited."`) keeps working.

## Ordering of checks (as in `Vehicle.edit`)

1. Validation (422).
2. Retired (409 lifecycle conflict).
3. Stale version (409 version conflict).
4. State guard (409 lifecycle conflict).

## Not provided

There is no history endpoint (Q11 e). History is read through C3.
