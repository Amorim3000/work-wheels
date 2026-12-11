> Status: Draft — review consolidated 2026-12-07; not approved.

# Contract: vehicle `currentHub` (D-05, XD-13) and hub operations in `fleet.api`

**Producer:** WW-105 (column, shared primitives, initial placement). Day 1.
**Consumers and their operations:** WW-87 (trip start), WW-88 (return), WW-33 (relocation start and completion), WW-91 (lifecycle; retirement per XD-12), WW-29/WW-30 (filter by hub).
**Sources:** D-05 (PO decision recorded in WW-107, PR #80 not merged yet); WW-33 Q1=B and Q4=A (Reviewer decisions, WW-33 Jira rewording pending PO); relocation methods and transit marker: Developer contract WW-105↔WW-33 (coordinator resolution 2026-12-07); Spec Table 4.4; ADR 0003; [capacity-check.md](capacity-check.md).

## 1. Semantics (XD-13)

| Situation | `currentHub` | Provenance |
| --- | --- | --- |
| Parked, or reserved but still parked | the hub id | PO decision D-05 |
| In a trip (started by WW-87) | null | PO decision D-05 |
| In relocation transit (WW-33 ticket IN_PROGRESS) | null, and `relocating_to_hub_id` = destination | PO decision D-05 ("in transit"); WW-33 Q1=B; marker: Developer contract with WW-33 |
| Relocation OPEN or ASSIGNED, not started | origin hub | Reviewer decision (WW-33 Q1=B) |
| At the operator's location (never placed, or brought back) | null | PO decision D-05 |
| Returned | the return hub | PO decision D-05 |

- Occupancy counts only `currentHub = hub`; never use `AVAILABLE` or `active` to count (XD-13).
- `organization_id` (allocation) says whom the vehicle serves; `currentHub` says where it is (D-05).
- **Same-organization invariant** (Reviewer decision derived from D-05, XD-13; listed for PO confirmation in the WW-153 page under the XD-13/D-05 context, not a PO-approved rule): when set, `currentHub` belongs to the vehicle's organization; an unallocated vehicle has no current hub. Database: composite FK and CHECK ([data-model.md](../data-model.md)).
- Telemetry `hub_id` never writes `currentHub` (Engineering recommendation).
- Read for other modules: `fleet.api` exposes the current hub (id and name, or none) so that consumers such as the WW-34 technician list show it as the vehicle's location and the telemetry `hub_id` only as "last reported" (Developer contract with WW-34, PR #105, 2026-12-10; FR-021).
- Relocation is **not** atomic origin → destination: the vehicle leaves the origin when the technician starts and reaches the destination at completion, each step its own transaction. A destination that is full at completion gives `409 HUB_FULL`; the ticket stays IN_PROGRESS, `currentHub` stays null, and completion can be retried (WW-33 Q4=A). A failed step rolls back to the state before that step.

## 2. Shape (interface `pt.ua.workwheels.fleet.api.VehicleHubs`)

The earlier single `placeAtHub` (which refused IN_USE yet was "used by trip end") is replaced by **operation-specific methods** on one interface, `fleet.api.VehicleHubs`, owned by WW-105; the other stories add their methods to it (not to `FleetApi`). The methods share two internal primitives. The interface name and the WW-33 method signatures are a Developer contract with WW-33 (coordinator resolution 2026-12-07); the other method names are proposals (Engineering recommendation).

Internal primitives (fleet application, package-private, not in `api`):

- `assignHub(lockedVehicle, hubId)`: requires `currentHub` null and the vehicle allocated; does the same-organization check (the hub belongs to the vehicle's organization) here, once, for every operation; calls `HubCapacity.admitVehicle` (hub lock, BR11); on acceptance writes `current_hub_id`. It returns an outcome (placed, hub full, hub not found, hub of another organization, not placeable); it never chooses the public error code.
- `clearHub(lockedVehicle)`: sets `current_hub_id` null. No capacity check.

Public operations (each locks the vehicle row first, then uses a primitive):

| Method | Owner of the business rule | Preconditions (besides the primitive's) | Repeat |
| --- | --- | --- | --- |
| `placeFromOperatorLocation(vehicleId, hubId)` | WW-105 | state not `IN_USE`; `relocating_to_hub_id` null (not in relocation transit; guard added by WW-33, §3) | already at `hubId` → `PLACED`, no change |
| `leaveHubForTrip(vehicleId)` | WW-87 | caller (booking) has validated the trip start | already null → no-op |
| `parkAtReturn(vehicleId, hubId)` | WW-88 | caller has validated the trip end; hub of the vehicle's organization (BR10) | already at `hubId` → `PLACED` |
| `startRelocation`, `completeRelocation` | WW-33 | defined only in WW-33 `contracts/fleet-relocation-port.md`, the single contract for their signatures, return and exception types and idempotency; not redefined here. They use `clearHub` and `assignHub` | see WW-33 |

WW-105 implements the primitives and `placeFromOperatorLocation`. WW-87, WW-88 and WW-33 add their methods to `VehicleHubs` on top of the primitives in their own stories (Developer contract with each). Lifecycle state changes (IN_USE → AVAILABLE, etc.) stay with the calling story and WW-91.

**Error codes (Developer contract with WW-33, coordinator resolution 2026-12-07):** the shared primitive returns an outcome (the same-organization check included) and each operation maps it to its own code. Initial placement maps a hub of another organization (and every other refusal listed below) to `VEHICLE_NOT_PLACEABLE`; WW-33 maps the same outcome to `HUB_NOT_IN_VEHICLE_ORGANIZATION`.

```java
public record VehiclePlacement(UUID vehicleId, UUID organizationId, UUID currentHubId /* nullable */) {}

public record PlacementResult(Outcome outcome) {
    public enum Outcome { PLACED, HUB_FULL, HUB_NOT_FOUND, VEHICLE_NOT_FOUND, VEHICLE_NOT_PLACEABLE }
}
```

For `placeFromOperatorLocation`, `VEHICLE_NOT_PLACEABLE` covers: not allocated, hub of another organization, already at another hub, `IN_USE`, in relocation transit (`relocating_to_hub_id` set).

## 3. Relocation-transit marker (decided)

Both "in relocation transit" and "at the operator's location" have `currentHub = null`, and fleet cannot read maintenance tickets (Table 4.4). **Decided** (Developer contract WW-105↔WW-33, coordinator resolution 2026-12-07): `vehicle.relocating_to_hub_id` (uuid, nullable). `startRelocation` sets it to the destination; `completeRelocation` checks it equals the destination and clears it. WW-33's migration adds the column, and WW-33 adds the guard in WW-105's `placeFromOperatorLocation` that refuses a vehicle whose marker is set (`VEHICLE_NOT_PLACEABLE`), with its test. Before WW-33 lands no vehicle can be in transit, so WW-105 ships without it.

The marker exists only because the vehicle leaves the origin at start (XD-13, WW-33 AC2/AC3 rewording Pending PO approval). If the PO rejects that rewording, the marker is unnecessary and this section is revisited.

## 4. Transactions and scope

- Every operation is `Propagation.MANDATORY` when called from another module inside its transaction (WW-87, WW-88, WW-33). The WW-105 REST endpoint opens its own transaction.
- The caller's tenant scope applies, bound before the transaction began. The existing `SystemFleetApi` pattern (`TenantContext.system(...)` around a call; on origin/main `fleet/application/SystemFleetApi.java:27,33,39`) works only when no transaction is open, so these operations never switch scope (XD-16).
- Lock order: vehicle row, then hub row inside `HubCapacity.admitVehicle` (XD-17).

## 5. Not in this contract

Lifecycle transitions and activation (WW-91), the relocation ticket (WW-33), trips (WW-87/WW-88), retirement and the removal confirmation (XD-12, PO decision 2026-12-09: retirement alone does not touch `currentHub`; the confirmation clears it and deallocates the vehicle in one transaction, built by WW-91).
