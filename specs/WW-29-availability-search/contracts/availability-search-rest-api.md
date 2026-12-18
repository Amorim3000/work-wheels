> Status: Draft / Pending independent approval. The contract is implemented in the local WW-29 branch; executable evidence is in [handoff.md](../handoff.md). Independent contract approval remains pending.

# Contract: availability search REST API (owner WW-29)

Conventions: ADR 0016 (RFC 9457 `application/problem+json` with top-level `code`; `fields[]` on validation), XD-14 (401 unauthenticated, 403 role lacks permission, 404 unknown or outside tenant, 409 state-dependent refusal, 422 only validation). Route and role gate are proposals (RQ-01, RQ-10). Status codes appear in the generated OpenAPI (Specification §5.2). The inventory route `GET /api/v1/vehicles` is **not** part of this contract and does not change.

## Authorization

| Caller | Result |
|---|---|
| unauthenticated | 401 |
| any role without EMPLOYEE | 403 `ACCESS_DENIED` |
| EMPLOYEE without a booking department (`bookingDepartmentOf` empty) | 403 `ACCESS_DENIED` |
| EMPLOYEE | allowed; organization and department come from the caller, never from parameters |

## `GET /api/v1/availability`

| Parameter | Required | Rule |
|---|---|---|
| `hubId` | yes | UUID. Malformed or missing: 422 `fields.hubId`. Well-formed but unknown or other organization: 404 |
| `type` | yes | vehicle type name in `VehicleTypeCatalogue.vehicleTypes()`. Malformed or unknown type: 422 `VALIDATION_FAILED` (`fields.type`, aligned with `POST /api/v1/bookings`). Known catalogue type is eligible for every department in the MVP |
| `start` | yes | `now`, or an ISO-8601 instant with `Z` or an offset. Past instant, no offset, other text: 422. After now but less than 5 minutes ahead: 422 (exactly 5 minutes accepted; an instant equal to the server clock counts as `now`). Later than now + 30 days: 422 (exactly +30 days accepted) |
| `durationMinutes` | yes | integer ≥ 1 and ≤ the organization's maximum duration (120 default; 120 accepted, 121 refused). Over the maximum with every other parameter valid: 422 `MAX_DURATION`; any other invalid value: 422 `VALIDATION_FAILED` |

Parameter names equal the body names of `POST /api/v1/bookings` so the page hands the same four values to the booking. Unknown extra parameters are ignored.

### 200 with vehicles

```json
{
  "hubId": "7c1f…",
  "type": "ELECTRIC_BIKE",
  "start": "2026-12-15T14:00:00Z",
  "end": "2026-12-15T15:00:00Z",
  "evaluatedAt": "2026-12-14T09:12:41Z",
  "vehicles": [
    { "identifier": "EB-0003", "type": "ELECTRIC_BIKE", "batteryPercent": 82,
      "batteryUnknown": false, "batteryObservedAt": "2026-12-14T09:12:35Z" },
    { "identifier": "EB-0007", "type": "ELECTRIC_BIKE", "batteryPercent": null,
      "batteryUnknown": true, "batteryObservedAt": null }
  ],
  "reason": null,
  "alternatives": null
}
```

`start` and `end` are the resolved interval in UTC (`end = start + durationMinutes`; for `now`, the server instant). `vehicles` is ordered by the booking ranking. `batteryPercent` is null exactly when `batteryUnknown` is true (scope pending, RQ-02; if the PO moves the flag to WW-27, `batteryUnknown` and `batteryObservedAt` disappear and, for future starts, `batteryPercent` is omitted too). `batteryObservedAt` is the time of the last reading when it is stale, null when the vehicle never reported; it never accompanies a number for a stale reading.

### 200 empty

```json
{
  "hubId": "7c1f…", "type": "ELECTRIC_BIKE",
  "start": "2026-12-15T14:00:00Z", "end": "2026-12-15T15:00:00Z",
  "evaluatedAt": "2026-12-14T09:12:41Z",
  "vehicles": [],
  "reason": "NO_VEHICLE_AVAILABLE",
  "alternatives": {
    "nextFreeStart": { "start": "2026-12-15T15:10:00Z", "end": "2026-12-15T16:10:00Z", "vehicleCount": 1 },
    "otherHubs": [ { "hubId": "a93b…", "name": "Main Building", "distanceMeters": 850, "vehicleCount": 2 } ]
  }
}
```

| Field | Rule |
|---|---|
| `reason` | `null` when vehicles are listed; `QUOTA_EXCEEDED` when the department's quota blocks the interval (takes precedence); otherwise `NO_VEHICLE_AVAILABLE` |
| `alternatives` | `null` when vehicles are listed; otherwise an object with `nextFreeStart` (object or `null`) and `otherHubs` (list, at most 3, possibly empty) |
| `nextFreeStart` | earliest start after the requested one, ≥ now + 5 minutes and ≤ now + 30 days, with the same duration, passing the same rules at the same hub including quota; `vehicleCount` = vehicles bookable then |
| `otherHubs` | other hubs of the caller's organization with at least one vehicle bookable for the requested interval; nearest first (great-circle distance from the requested hub, then hub id); empty for `QUOTA_EXCEEDED` |

Alternatives are suggestions: the page repeats the search at that start or hub. They are not held. The `alternatives` object is the one WW-30 places in its 409 bodies. They have no time limit of their own; if their calculation fails, the answer is still 200, with `nextFreeStart` null and `otherHubs` empty (RQ-21).

### Headers

`Cache-Control: no-store`. No `ETag`.

### Problem Details

| Status | `code` | When | Notes |
|---|---|---|---|
| 401 | `UNAUTHENTICATED` | no session or token | existing filter shape |
| 403 | `ACCESS_DENIED` | no EMPLOYEE role or no department | |
| 404 | `HUB_NOT_FOUND` | hub unknown or of another organization | identical body for both, except `instance` |
| 409 | none | the search has no state-dependent refusal: an empty answer is a 200 | stated so tests do not expect one |
| 422 | `VALIDATION_FAILED` | any invalid parameter | `fields: [{field, message}]` listing **all** wrong fields (a too-long duration is listed too) |
| 422 | `MAX_DURATION` | `durationMinutes` is a valid integer over the organization's maximum and every other syntax check passed | code named by BR3, same as `POST /api/v1/bookings`; `fields: [{field: "durationMinutes", message}]`. allowed by XD-14 as amended on 2026-12-15 (RQ-07) |
| 500 | `INTERNAL_ERROR` | technical failure (for example the telemetry read, unknown rules or the database) | no partial result and no internal detail; counted as outcome `error`. An empty answer never stands for a failure |

Order when several apply: 401, 403, 422 (all field errors together), 404, 200. One status per response keeps tests deterministic.

## `GET /api/v1/availability/options` (Proposed, RQ-11)

EMPLOYEE only, same 401/403. Response 200:

```json
{ "eligibleTypes": ["CARGO_BIKE", "ELECTRIC_BIKE"], "maxDurationMinutes": 120, "horizonDays": 30 }
```

`eligibleTypes` is the full vehicle type catalogue (sorted) in the MVP. Hubs come from the existing `GET /api/v1/hubs` (readable by EMPLOYEE). The options are a convenience for the form; the search remains the authority.

## Existing route, unchanged

`GET /api/v1/vehicles` (`FLEET_MANAGER`, `CLIENT_MANAGER`) keeps returning the scoped inventory and ignoring query parameters. Evidence: `VehicleController.java:57-62`, `SecurityConfiguration.java:126-129` on `main` 20e7711. A contract test pins this (FR-018).

## Measurement binding (SLO2)

SLO2 is measured on this route: `http.server.requests` tagged `uri=/api/v1/availability` (the `workwheels.api.requests` meter has no `uri` tag and is only an aggregate), and the k6 tag `name:search`. A 200 empty answer is a normal result, not an error; 404 and 422 are expected refusals; only 5xx and transport failures count as errors.

## Contract tests (planned)

OpenAPI conformance for the status and body shapes above; two-organization 404 equality; ordering of validation versus 404; boundary table of the spec; `Cache-Control` present; the inventory route unchanged.
