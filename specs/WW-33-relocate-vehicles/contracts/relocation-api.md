> Status: Draft — review consolidated 2026-12-07; not approved.

# Contract (owned by WW-33): relocation REST resource

Engineering recommendation (Q8); Developer contract with WW-116 and WW-35. Conventions per ADR 0016 and XD-14: RFC 9457 Problem Details with `code`; 401 unauthenticated; 403 role not allowed; 404 unknown or not visible; 409 state-dependent refusal; 422 only `VALIDATION_FAILED`. Ticket fields and assignment: WW-116 (PR #84). Transitions: WW-35.

## Create — `POST /api/v1/relocations`

Role: `FLEET_MANAGER`.

```json
{ "vehicleId": "uuid", "originHubId": "uuid", "destinationHubId": "uuid",
  "priority": "P1|P2|P3", "description": "text" }
```

Opens a WW-116 ticket of kind `RELOCATION`, fault category `RELOCATION`, `blocking = false` (Q7, not accepted from the client), and stores the route, in one transaction. The generic `POST /api/v1/tickets` refuses kind `RELOCATION` (WW-116 contract).

| Result | Status | Code |
| --- | --- | --- |
| Created | 201 | — (`Relocation`) |
| Same vehicle and route already unresolved | 200 | — (existing `Relocation`, Q6) |
| Different route already unresolved for the vehicle | 409 | `RELOCATION_ALREADY_OPEN` |
| Missing/invalid fields, origin = destination | 422 | `VALIDATION_FAILED` with `fields` |
| Hub not of the vehicle's organization | 409 | `HUB_NOT_IN_VEHICLE_ORGANIZATION` |
| Vehicle's current hub ≠ origin, or none | 409 | `ORIGIN_MISMATCH` |
| Vehicle `IN_USE` | 409 | `VEHICLE_IN_TRIP` |
| Vehicle `RESERVED`, `MAINTENANCE`, `RETIRED` | 409 | `VEHICLE_NOT_RELOCATABLE` |
| Client or technician role | 403 | — |
| Unknown vehicle or hub | 404 | `VEHICLE_NOT_FOUND` / `HUB_NOT_FOUND` |

When several refusals apply, the first in this order is answered: 403, 422, 404, `RELOCATION_ALREADY_OPEN` (or the idempotent 200), `VEHICLE_IN_TRIP`, `VEHICLE_NOT_RELOCATABLE`, `HUB_NOT_IN_VEHICLE_ORGANIZATION`, `ORIGIN_MISMATCH` (an unallocated vehicle has no hub of its organization, so it gets `HUB_NOT_IN_VEHICLE_ORGANIZATION`). The idempotent 200 compares vehicle, origin and destination; a different priority or description on the same route still returns the existing relocation unchanged. *Engineering recommendation (test-design findings).*

No capacity check at creation: BR11 binds only at completion, and no place is reserved (Q4).

## Read — `GET /api/v1/relocations/{ticketId}`

Roles: `FLEET_MANAGER`; `TECHNICIAN` only for tickets assigned to them. 404 when absent or not visible.

## Assign, start, complete

- Assign: WW-116 `PUT /api/v1/tickets/{ticketId}/assignee`, unchanged.
- Start and complete: the WW-35 transition endpoints (assigned technician only). For kind `RELOCATION` WW-35 calls WW-33's effects in the same transaction, which can add these refusals (nothing changes, ticket keeps its status):

| Step | Status | Code |
| --- | --- | --- |
| Start | 409 | `VEHICLE_IN_TRIP`, `VEHICLE_NOT_RELOCATABLE`, `ORIGIN_MISMATCH`, `VEHICLE_HAS_BOOKINGS` |
| Complete | 409 | `HUB_FULL`, `VEHICLE_IN_TRIP`, `HUB_NOT_IN_VEHICLE_ORGANIZATION` |
| Repeat of a done step | 200 | current state, no new history entry |

## `Relocation` representation

```json
{ "ticketId": "uuid", "vehicleId": "uuid", "vehicleIdentifier": "string",
  "originHubId": "uuid", "destinationHubId": "uuid",
  "ticketStatus": "OPEN|ASSIGNED|IN_PROGRESS|RESOLVED", "assignee": "string|null",
  "priority": "P1|P2|P3", "deadline": "instant", "createdAt": "instant",
  "originHubName": "string", "destinationHubName": "string",
  "currentHubId": "uuid|null", "currentHubName": "string|null" }
```

The names and the current hub were added on implementation (2026-12-13): the screens show fleet's location, never the
last telemetry reading. A vehicle with no current hub while the ticket is `IN_PROGRESS` is in transit.

A `RELOCATION` ticket opened through the generic endpoint before this story has no route: `GET` answers 404 for it,
starting and resolving it have no effect on the vehicle, and creating a relocation for that vehicle answers
`RELOCATION_ALREADY_OPEN` until it is resolved.

Start/resolution times and actors come from the WW-35 ticket history.

`VehicleResponse` (the vehicle endpoints) also carries `relocatingToHubId`: the destination while the vehicle is in
transit, otherwise null.
