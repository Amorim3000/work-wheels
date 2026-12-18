> Status: Draft — review consolidated 2026-12-07; not approved.

# Contract (owned by WW-33): fleet operations for a relocation

Engineering recommendation; Developer contract with WW-105 (it owns `currentHub` and the capacity check) and WW-35 (it calls these from its transitions). Added to `pt.ua.workwheels.fleet.api.VehicleHubs`, the interface WW-105 owns (not to `FleetApi`; coordinator resolution 2026-12-07). These are operation-specific methods built on WW-105's internal primitives (vehicle row lock, the one capacity check); they replace the earlier idea of a generic `relocate` or of reusing `placeAtHub`/`leaveHub` (XD-13, cross-story note C2).

Implemented on 2026-12-13. A third operation was needed for creation:
`assessRelocation(vehicleId, originHubId, destinationHubId)` locks the vehicle row, changes nothing and returns the
vehicle's organization and the refusal that applies, if any (`RelocationAssessment`), so the vehicle rules stay in
fleet. Every operation throws `RelocationRefusedException(RelocationOutcome)` and also reports `VEHICLE_NOT_FOUND`
and `HUB_NOT_FOUND`. `startRelocation` also reports `HUB_NOT_IN_VEHICLE_ORGANIZATION`; `completeRelocation` reports a
marker that does not name the destination as `VEHICLE_NOT_RELOCATABLE`.

```java
/**
 * Relocation start (WW-33): requires currentHub = expectedOriginHubId and no transit marker;
 * clears currentHub and sets vehicle.relocating_to_hub_id = destinationHubId, so fleet can tell
 * "in transit" from "at the operator's location" without reading maintenance tickets.
 * Joins the caller's transaction (Propagation.MANDATORY). Locks the vehicle row (ADR 0003).
 * No hub lock: leaving a hub cannot break BR11.
 *
 * @throws RelocationRefusedException VEHICLE_IN_TRIP, VEHICLE_NOT_RELOCATABLE, ORIGIN_MISMATCH
 */
void startRelocation(UUID vehicleId, UUID expectedOriginHubId, UUID destinationHubId);

/**
 * Relocation completion (WW-33): requires vehicle.relocating_to_hub_id = destinationHubId;
 * places the in-transit vehicle at the destination.
 * Joins the caller's transaction (Propagation.MANDATORY). Locks the vehicle row, then the
 * WW-105 capacity check locks the destination hub and checks BR11 against its current
 * effective capacity, sets currentHub = destination and clears relocating_to_hub_id.
 * Keeps the vehicle's lifecycle state. Nothing changes when it throws.
 *
 * @throws RelocationRefusedException VEHICLE_IN_TRIP, HUB_NOT_IN_VEHICLE_ORGANIZATION,
 *     or HUB_FULL (WW-105 code)
 */
void completeRelocation(UUID vehicleId, UUID destinationHubId);
```

- **Callers:** only `maintenance.application.RelocationService`, from the WW-35 start/resolve transactions, inside WW-35's `withVehicleLock` (order maintenance advisory lock → ticket → vehicle → hub, XD-17; agreed in PR #106).
- **Not idempotent alone:** idempotency belongs to the WW-33 ticket status (research R3); the caller never calls them twice for one transition. A second `startRelocation` finds no current hub at the origin and is refused; a second `completeRelocation` finds no marker and is refused. A marker that does not equal `destinationHubId` at completion is an invariant breach: refused, nothing changes.
- **Error codes:** WW-105's shared primitive returns an outcome and each operation maps it to its own code. For a hub of another organization, WW-33 returns `HUB_NOT_IN_VEHICLE_ORGANIZATION`; WW-105 initial placement returns `VEHICLE_NOT_PLACEABLE` for the same outcome (Developer contract with WW-105, coordinator resolution 2026-12-07).
- **Transit marker (decided; Developer contract with WW-105, coordinator resolution 2026-12-07):** nullable `vehicle.relocating_to_hub_id` (FK → hub), added by WW-33's migration. If the PO rejects the AC2/AC3 rewording (XD-13), the vehicle never leaves the origin before completion and the marker is unnecessary. WW-105 initial placement refuses a vehicle whose marker is set; WW-30/WW-87 treat it as "at no hub". Both methods are written by WW-33 in `fleet` on WW-105's primitives (`assignHub`, `clearHub` and the capacity check), as the WW-105 spec states.
- **BR23:** not checked; relocation changes neither `F` nor `C` (XD-01).
- **Tenant scope:** runs under the caller's operator scope set before the transaction; never switches to `TenantContext.system(...)` inside it (XD-16).
- **Read companion:** `VehicleHubs.placement(vehicleId)` (WW-105) gives the current hub; WW-33 only reads it.
