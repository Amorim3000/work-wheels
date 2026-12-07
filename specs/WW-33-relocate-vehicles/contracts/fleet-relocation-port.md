> Status: Draft — review consolidated 2026-12-07; not approved.

# Contract (owned by WW-33): fleet operations for a relocation

Engineering recommendation; Developer contract with WW-105 (it owns `currentHub` and the capacity check) and WW-35 (it calls these from its transitions). Added to `pt.ua.workwheels.fleet.api.FleetApi`. These are operation-specific methods built on WW-105's internal primitives (vehicle row lock, the one capacity check); they replace the earlier idea of a generic `relocate` or of reusing `placeAtHub`/`leaveHub` (XD-13, cross-story note C2).

```java
/**
 * Relocation start (WW-33): the vehicle leaves its origin and is in transit (currentHub = null)
 * and records its destination in vehicle.relocating_to_hub_id, so fleet can tell "in transit"
 * from "at the operator's location" without reading maintenance tickets.
 * Joins the caller's transaction (Propagation.MANDATORY). Locks the vehicle row (ADR 0003).
 * No hub lock: leaving a hub cannot break BR11.
 *
 * @throws RelocationRefusedException VEHICLE_IN_TRIP, VEHICLE_NOT_RELOCATABLE, ORIGIN_MISMATCH
 */
void startRelocation(UUID vehicleId, UUID expectedOriginHubId);

/**
 * Relocation completion (WW-33): places the in-transit vehicle at the destination.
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

- **Callers:** only `maintenance.application.RelocationService`, from the WW-35 start/resolve transactions, after locking the ticket row (order ticket → vehicle → hub, XD-17).
- **Not idempotent alone:** idempotency is on the ticket status (research R3); the caller never calls them twice for one transition.
- **Transit marker (Developer contract with WW-105, coordinator decision 2026-12-07):** nullable `vehicle.relocating_to_hub_id` (FK → hub), added by WW-33's migration. WW-105 initial placement refuses a vehicle whose marker is set; WW-30/WW-87 treat it as "at no hub". Both methods are written by WW-33 in `fleet` on WW-105's primitives (`assignHub`, `clearHub` and the capacity check), as the WW-105 spec states.
- **BR23:** not checked; relocation changes neither `F` nor `C` (XD-01).
- **Tenant scope:** runs under the caller's operator scope set before the transaction; never switches to `TenantContext.system(...)` inside it (XD-16).
- **Read companion:** `VehicleSnapshot` (PR #84) with `currentHubId` — that field is WW-105's; WW-33 only reads it.
