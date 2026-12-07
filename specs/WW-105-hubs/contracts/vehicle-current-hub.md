> Status: Draft — review consolidated 2026-12-07; not approved.

# Contract: vehicle `currentHub` (D-05, XD-13) and hub operations in `fleet.api`

**Producer:** WW-105 (column, shared primitives, initial placement). Day 1.
**Consumers and their operations:** WW-87 (trip start), WW-88 (return), WW-33 (relocation start and completion), WW-91 (lifecycle; retirement per XD-12), WW-29/WW-30 (filter by hub).
**Sources:** D-05 (PO decision recorded in WW-107, PR #80 not merged yet); WW-33 Q1=B and Q4=A (Reviewer decisions, WW-33 Jira rewording pending PO); Spec Table 4.4; ADR 0003; [capacity-check.md](capacity-check.md).

## 1. Semantics (XD-13)

| Situation | `currentHub` | Provenance |
| --- | --- | --- |
| Parked, or reserved but still parked | the hub id | PO decision D-05 |
| In a trip (started by WW-87) | null | PO decision D-05 |
| In relocation transit (WW-33 ticket IN_PROGRESS) | null | PO decision D-05 ("in transit"); WW-33 Q1=B |
| Relocation OPEN or ASSIGNED, not started | origin hub | Reviewer decision (WW-33 Q1=B) |
| At the operator's location (never placed, or brought back) | null | PO decision D-05 |
| Returned | the return hub | PO decision D-05 |

- Occupancy counts only `currentHub = hub`; never use `AVAILABLE` or `active` to count (XD-13).
- `organization_id` (allocation) says whom the vehicle serves; `currentHub` says where it is (D-05).
- **Same-organization invariant** (Reviewer decision, XD-13): when set, `currentHub` belongs to the vehicle's organization; an unallocated vehicle has no current hub. Database: composite FK and CHECK ([data-model.md](../data-model.md)).
- Telemetry `hub_id` never writes `currentHub` (Engineering recommendation).
- Relocation is **not** atomic origin → destination: the vehicle leaves the origin when the technician starts and reaches the destination at completion, each step its own transaction. A destination that is full at completion gives `409 HUB_FULL`; the ticket stays IN_PROGRESS, `currentHub` stays null, and completion can be retried (WW-33 Q4=A). A failed step rolls back to the state before that step.

## 2. Shape (additions to `pt.ua.workwheels.fleet.api`)

The earlier single `placeAtHub` (which refused IN_USE yet was "used by trip end") is replaced by **operation-specific methods** that share two internal primitives. Names are proposals (Engineering recommendation).

Internal primitives (fleet application, package-private, not in `api`):

- `assignHub(lockedVehicle, hubId)`: requires `currentHub` null and the vehicle allocated; calls `HubCapacity.admitVehicle` (hub lock, BR11); on acceptance writes `current_hub_id`.
- `clearHub(lockedVehicle)`: sets `current_hub_id` null. No capacity check.

Public operations (each locks the vehicle row first, then uses a primitive):

| Method | Owner of the business rule | Preconditions (besides the primitive's) | Idempotent repeat |
| --- | --- | --- | --- |
| `placeFromOperatorLocation(vehicleId, hubId)` | WW-105 | state not `IN_USE`; not in relocation transit | already at `hubId` → `PLACED`, no change |
| `leaveHubForTrip(vehicleId)` | WW-87 | caller (booking) has validated the trip start | already null → no-op |
| `parkAtReturn(vehicleId, hubId)` | WW-88 | caller has validated the trip end; hub of the vehicle's organization (BR10) | already at `hubId` → `PLACED` |
| `startRelocation(vehicleId, expectedOriginHubId)` | WW-33 | `currentHub = expectedOriginHubId` | already null for this ticket → no-op |
| `completeRelocation(vehicleId, destinationHubId)` | WW-33 | vehicle in relocation transit | already at destination → `PLACED` |

WW-105 implements the primitives and `placeFromOperatorLocation`. WW-87, WW-88 and WW-33 add their methods on top of the primitives in their own stories (Developer contract with each). Lifecycle state changes (IN_USE → AVAILABLE, etc.) stay with the calling story and WW-91.

```java
public record VehiclePlacement(UUID vehicleId, UUID organizationId, UUID currentHubId /* nullable */) {}

public record PlacementResult(Outcome outcome) {
    public enum Outcome { PLACED, HUB_FULL, HUB_NOT_FOUND, VEHICLE_NOT_FOUND, VEHICLE_NOT_PLACEABLE }
}
```

`VEHICLE_NOT_PLACEABLE` covers: not allocated, hub of another organization, already at another hub, `IN_USE`, in relocation transit.

## 3. Open point: telling "in relocation transit" from "at the operator's location"

Both have `currentHub = null`. Fleet cannot read maintenance tickets (Table 4.4), so `placeFromOperatorLocation` could otherwise put a vehicle that is in transit at an arbitrary hub, bypassing WW-33. **Developer contract with WW-33** (to agree before implementation): `startRelocation` leaves a marker that fleet can read (proposal: a nullable `relocating_to_hub_id` on `vehicle`, set by `startRelocation`, cleared by `completeRelocation`). WW-105 only reads it. If WW-33 prefers another marker, only the guard changes.

## 4. Transactions and scope

- Every operation is `Propagation.MANDATORY` when called from another module inside its transaction (WW-87, WW-88, WW-33). The WW-105 REST endpoint opens its own transaction.
- The caller's tenant scope applies, bound before the transaction began. The existing `SystemFleetApi` pattern (`TenantContext.system(...)` around a call, `SystemFleetApi.java:56-74`) works only when no transaction is open, so these operations never switch scope (XD-16).
- Lock order: vehicle row, then hub row inside `HubCapacity.admitVehicle` (XD-17).

## 5. Not in this contract

Lifecycle transitions and activation (WW-91), the relocation ticket (WW-33), trips (WW-87/WW-88), retirement (XD-12: until decided, retirement does not touch `currentHub`).
