> Status: Draft — review consolidated 2026-12-07; not approved.

# Contract: hub REST API (WW-105)

**Owner:** WW-105. Conventions: ADR 0016 and XD-14 (RFC 9457 Problem Details with top-level `code`; 401 unauthenticated; 403 role lacks permission; 404 unknown **or** outside the caller's tenant; 409 state-dependent refusal; 422 only `VALIDATION_FAILED` with `fields`; lists return only authorized rows; warnings on success in `warnings`).

## Authorization matrix (Reviewer decision, report D-WW105-17; read matrix is an Engineering recommendation)

| Operation | FLEET_MANAGER | TECHNICIAN | CLIENT_MANAGER | EMPLOYEE | ADMIN only |
| --- | --- | --- | --- | --- | --- |
| Read / list hubs | all | all | own organization | own organization | 403 |
| Register hub | yes | 403 | 403 | 403 | 403 |
| Change physical capacity | yes | 403 | 403 | 403 | 403 |
| Change rule capacity | 403 | 403 | own hubs, WW-23 endpoint | 403 | 403 |
| Initial placement | yes | 403 | 403 | 403 | 403 |

`ADMIN` grants no business permission (XD-15). Operator cross-organization reach never allows mixing organizations' vehicles (FR-016).

## Endpoints

| Method and path | Success | Refusals |
| --- | --- | --- |
| `POST /api/v1/hubs` | 201, hub body, `warnings` | 422 `VALIDATION_FAILED` (incl. unknown or non-client `organizationId`, see note); 409 `HUB_NAME_TAKEN`; 409 `HUB_CAPACITY_BELOW_FLEET` (literal BR23 while XD-04 is pending) |
| `GET /api/v1/hubs?organizationId=` | 200, list | — (client roles: parameter ignored unless it matches their organization, then empty list) |
| `GET /api/v1/hubs/{id}` | 200 | 404 `HUB_NOT_FOUND` |
| `PUT /api/v1/hubs/{id}/capacity` body `{physicalCapacity, version}` | 200, hub body, `warnings` | 422; 404 `HUB_NOT_FOUND`; 409 `HUB_CAPACITY_BELOW_OCCUPANCY`, `HUB_CAPACITY_BELOW_RULE`, `HUB_CAPACITY_BELOW_FLEET`, `VERSION_CONFLICT` |
| `PUT /api/v1/vehicles/{id}/current-hub` body `{hubId}` (initial placement) | 200, `{vehicleId, currentHubId}`; repeat with same hub → 200 unchanged | 404 vehicle or `HUB_NOT_FOUND`; 409 `HUB_FULL`, `VEHICLE_NOT_PLACEABLE` |

Note on unknown `organizationId` in the registration body: Jira AC4 lists "an unknown organization" as invalid input reported with field errors, so it stays a 422 field error (`fields.organizationId`), an exception to the XD-14 rule (unknown id → 404 in path and body). Only `FLEET_MANAGER` registers, and that role sees all organizations, so the 422 reveals nothing. Aligning AC4 with XD-14 (404) is a PO choice listed in WW-153 (story-level items).

## Bodies

```json
// POST /api/v1/hubs
{ "organizationId": "uuid", "name": "Campus — North", "location": "North car park, Building 3",
  "latitude": 40.6303, "longitude": -8.6575, "physicalCapacity": 25 }

// hub response
{ "id": "uuid", "organizationId": "uuid", "name": "…", "location": "…",
  "latitude": 40.6303, "longitude": -8.6575,
  "physicalCapacity": 25, "ruleCapacity": null, "effectiveCapacity": 25, "currentCount": 0, "version": 0,
  "warnings": [ { "code": "HUB_MARGIN_LOW", "detail": "…", "sumEffectiveCapacity": 70, "allocatedVehicles": 60 } ] }
```

## Field rules

| Field | Rule | Provenance |
| --- | --- | --- |
| `name` | required, trimmed, 1–120 chars, unique per organization case-insensitively | Official requirement (required); rest Engineering recommendation |
| `location` | required, trimmed, 1–200 chars, free text | Official requirement (required); format Engineering recommendation |
| `latitude` | required, −90 ≤ x ≤ 90, up to 6 decimals | Developer contract with WW-88 |
| `longitude` | required, −180 ≤ x ≤ 180, up to 6 decimals | Developer contract with WW-88 |
| `physicalCapacity` | integer ≥ 1; no product maximum (fits a 32-bit int) | Official requirement (AC1); bound Engineering recommendation |
| `organizationId` | an existing CLIENT organization | Official requirement (Jira: hubs of client organizations) |
| `version` | optimistic lock on capacity change | Engineering recommendation |

Duplicate name → `409 HUB_NAME_TAKEN` (depends on existing data; same convention as `VEHICLE_IDENTIFIER_TAKEN` in the code and duplicate departments in WW-22, XD-14). An unknown `organizationId` in the body stays a 422 field error (Jira AC4; exception to XD-14, see note above). A 404 for another organization's hub has the same body as for a random id (except `instance`).

## Not provided

No DELETE, no name/location/coordinates edit (RQ-14). No endpoint to change the margin `A`.
