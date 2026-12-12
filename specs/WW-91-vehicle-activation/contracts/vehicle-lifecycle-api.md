> Status: Draft — review consolidated 2026-12-07, updated 2026-12-11; not approved.

# C1 — Vehicle lifecycle REST operations (owner: WW-91)

**Proposed.** Route names and error codes are Engineering recommendations following XD-14. Behaviour follows [spec.md](../spec.md) and the matrix in [data-model.md](../data-model.md).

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
| Retire | `POST /api/v1/vehicles/{id}/retire` `{ "version": 3 }` | `200` `VehicleResponse` (`state: RETIRED`, `active: false`); emits C2 | `FLEET_MANAGER` |
| Confirm physical removal (FR-006a) | `POST /api/v1/vehicles/{id}/confirm-removal` `{ "version": 4 }` | `200` `VehicleResponse` (`organizationId: null`, no current hub); a repeat on a deallocated vehicle is `200` with nothing written | `FLEET_MANAGER` |

A repeated activate or deactivate with a valid version (Q10, Reviewer decision; XD-14): `200` with the current vehicle, no change, no history entry, no signal. Not for a retired vehicle, which is always refused.

Retirement does not deallocate the vehicle nor clear its hub; the removal confirmation does both, in one transaction (XD-12, PO decision 2026-12-09).

## Errors

| HTTP | `code` | When | Extra members |
| --- | --- | --- | --- |
| 401 | (security) | No session or token | — |
| 403 | (security) | Any role other than `FLEET_MANAGER`, including ADMIN and TECHNICIAN (AC6, XD-15) | — |
| 404 | `VEHICLE_NOT_FOUND` | Unknown or malformed id; for an organization-scoped caller, also another organization's vehicle (ADR 0016) | — |
| 409 | `VEHICLE_LIFECYCLE_CONFLICT` (new) | The current state forbids the operation: retired (any operation); retire while Reserved or In use; deactivate an active vehicle In use (P1/B; an already inactive one gets the no-op 200) | `currentState`, `active` (AC4: "the error shows the current state") |
| 409 | `VEHICLE_HAS_UNRESOLVED_TICKETS` (new) | Removal confirmation while the vehicle has an unresolved maintenance ticket (Q16) | — |
| 409 | `VEHICLE_VERSION_CONFLICT` | Stale `version` or a concurrent change | — |
| 422 | `VALIDATION_FAILED` | Missing `version` | `fields` |

The existing edit refusal `409 VEHICLE_NOT_EDITABLE` gains the same `currentState` member, so AC4 holds for edit too (FR-008). The code stays unchanged so PR #79's UI mapping (`VEHICLE_NOT_EDITABLE: "Retired vehicles cannot be edited."`) keeps working.

## Ordering of checks (as in `Vehicle.edit`)

1. Validation (422).
2. Retired (409 lifecycle conflict).
3. Stale version (409 version conflict).
4. No-op repeat (200, nothing written).
5. State guard (409 lifecycle conflict).

Removal confirmation (FR-006a) has its own order, because it requires Retired instead of refusing it (test-design finding F-01): 1. validation (422); 2. no-op repeat: already without organization and hub → 200, nothing written, whatever the version; 3. not Retired → 409 `VEHICLE_LIFECYCLE_CONFLICT` with `currentState`; 4. stale version → 409 `VEHICLE_VERSION_CONFLICT`; 5. unresolved ticket of any kind, relocation included → 409 `VEHICLE_HAS_UNRESOLVED_TICKETS` (Q16). A Retired vehicle that has no current hub but still has an organization is confirmed the same way (it only loses the organization). *Engineering recommendation.*

## Not provided

There is no history endpoint (Q11 e). History is read through C3.

## As implemented (2026-12-12)

The removal confirmation treats as "already removed" only a **Retired** vehicle without organization and hub (FR-006a). A vehicle that was never allocated and is not Retired gets `409 VEHICLE_LIFECYCLE_CONFLICT`.
