> Status: Draft for review, not approved. Prepared 2026-12-07.

# Contract (owned by WW-33): fleet operation that moves a vehicle for a relocation

Proposed, pending review. Added to `pt.ua.workwheels.fleet.api.FleetApi` (which exists on main and is extended by PR #84). The vehicle's `currentHub` attribute and the capacity check are **WW-105** contracts; this operation only uses them.

```java
/**
 * Moves the vehicle's current hub from origin to destination for a relocation (WW-33).
 * Must run inside the caller's transaction. Locks the vehicle row (ADR 0003) and then lets the
 * WW-105 capacity operation lock and check the destination hub (BR11, BR23, F12).
 * Nothing changes when it throws.
 *
 * @throws RelocationRefusedException with a reason code: VEHICLE_IN_TRIP, VEHICLE_NOT_RELOCATABLE,
 *     ORIGIN_MISMATCH, CROSS_ORGANIZATION, or the WW-105 capacity code
 */
void relocate(UUID vehicleId, UUID expectedOriginHubId, UUID destinationHubId);
```

- **Not idempotent on its own** (the caller's relocation row is the idempotency key, see research R3); a second call after a successful move fails with `ORIGIN_MISMATCH`, which the caller never reaches because it checks `completed_at` first under its own lock.
- **Transaction:** joins the caller's transaction (propagation `REQUIRED`). Unlike `SystemFleetApi`'s current calls, it does not open its own tenant scope; it runs under the caller's (operator) scope.
- **Lock order:** vehicle, then hub (see plan.md).
- A read companion for creation-time validation: `VehicleSnapshot` from PR #84 extended with `currentHubId` — **that field belongs to WW-105** (it owns `currentHub`); WW-33 only reads it.
