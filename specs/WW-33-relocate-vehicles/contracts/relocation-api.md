> Status: Draft for review, not approved. Prepared 2026-12-07.

# Contract (owned by WW-33): relocation REST resource

Proposed, pending review. Conventions per ADR 0016 (`/api/v1`, problem responses, 404 for other organizations' resources). Consumed contracts are referenced, not redefined: ticket fields and assignment per WW-116 (PR #84); hub ids and the capacity refusal code per the WW-105 plan.

## Create — `POST /api/v1/relocations`

Role: `FLEET_MANAGER`.

```json
{ "vehicleId": "uuid", "originHubId": "uuid", "destinationHubId": "uuid",
  "priority": "P1|P2|P3", "description": "text" }
```

`priority` and `blocking` semantics: per Q7 (proposal: priority chosen by the operator, `blocking` not accepted and stored as `false`). The ticket is opened with kind `RELOCATION` and fault category `RELOCATION` (WW-116 D3).

| Result | Status | Body |
| --- | --- | --- |
| Created | 201 | `Relocation` |
| Identical unresolved relocation exists (same vehicle and route) | 200 | existing `Relocation` (Q6) |
| Different unresolved relocation exists | 409 | `RELOCATION_ALREADY_OPEN` (Q6) |
| Field errors | 400 | field list (WW-116 style) |
| Origin = destination | 422 | `RELOCATION_SAME_HUB` |
| Hub not in the vehicle's organization | 422 | `CROSS_ORGANIZATION` |
| Origin ≠ vehicle's current hub | 422 | `ORIGIN_MISMATCH` (Q5) |
| Vehicle in an active trip | 409 | `VEHICLE_IN_TRIP` (AC4) |
| Vehicle state not relocatable | 409 | `VEHICLE_NOT_RELOCATABLE` (Q5/Q2) |
| Destination full now (early, non-binding) | 409 | WW-105 capacity code (Q4) |
| Client role | 403 | — |
| Unknown vehicle or hub | 404 | — |

## Read — `GET /api/v1/relocations/{ticketId}`

Role: `FLEET_MANAGER`, `TECHNICIAN` (assigned). 404 when absent or not visible.

## Complete — `POST /api/v1/relocations/{ticketId}/completion`

Role: per Q3 (proposal: `FLEET_MANAGER` or the assigned `TECHNICIAN`). No body. Idempotent.

| Result | Status | Body |
| --- | --- | --- |
| Completed now | 200 | `Relocation` with `completedAt` |
| Already completed (repeat or concurrent duplicate) | 200 | same `Relocation`, unchanged `completedAt` |
| Destination full | 409 | WW-105 capacity code; nothing changed |
| Vehicle in an active trip | 409 | `VEHICLE_IN_TRIP`; nothing changed |
| Vehicle no longer at origin | 409 | `ORIGIN_MISMATCH`; nothing changed |
| Not assigned technician | 403 | — |

## Assignment

Reuses WW-116 `PUT /api/v1/tickets/{ticketId}/assignee` unchanged.

## `Relocation` representation

```json
{ "ticketId": "uuid", "vehicleId": "uuid", "vehicleIdentifier": "string",
  "originHubId": "uuid", "destinationHubId": "uuid",
  "ticketStatus": "OPEN|ASSIGNED|IN_PROGRESS|RESOLVED", "assignee": "string|null",
  "priority": "P1|P2|P3", "deadline": "instant",
  "createdAt": "instant", "completedAt": "instant|null", "completedBy": "string|null" }
```
