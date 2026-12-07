> Status: Draft for review, not approved. Prepared 2026-12-07.

# Contract: vehicle `currentHub` (D-05) and placement in `fleet.api`

**Owner (producer):** WW-105. **Status:** proposed, to be published day 1.
**Consumers:** WW-33 (relocation start/completion), WW-13 (allocation), WW-88 (return), WW-91 (lifecycle), WW-29/WW-30 (filter vehicles by hub). **To agree:** WW-87 (trip start must call `leaveHub`, which D-05 counting needs); WW-87 is not a consumer in the ownership matrix, so this obligation must be agreed with its owner.
**Sources:** D-05 (tier b, decided text quoted in [spec.md](../spec.md)); Jira WW-105 design ("fleet stores the vehicle's current hub and asks `organization.api` for capacity"); Spec Table 4.4; ADR 0003 (vehicle row lock); the capacity check in [capacity-check.md](capacity-check.md).

## Semantics

- `currentHub` is optional and owned by `fleet` (column on `vehicle`, see [data-model.md](../data-model.md)).
- **Empty** when the vehicle is in use or in transit (D-05), and when it has not yet been placed at a hub ("Vehicles not yet placed at a hub may stay at the operator's location", D-05 decided text).
- **Distinct from allocation:** `organization_id` (allocation, V1) says whom the vehicle serves; `currentHub` says where it is (D-05).
- **Same-organization placement invariant (proposed, needs PO confirmation RQ-04):** when set, `currentHub` belongs to the organization the vehicle is allocated to; an unallocated vehicle has no current hub. Enforced in the database by a composite foreign key `(current_hub_id, organization_id) → hub (id, organization_id)` plus `CHECK (current_hub_id IS NULL OR organization_id IS NOT NULL)`.
  - Flag (D-05 wording difference): the earlier proposal let unallocated vehicles "sit at an operator hub"; the decided text says "operator's location". This contract follows the decided text: the operator's location is not a hub, so unallocated vehicles have no current hub. If the PO answers RQ-04 otherwise, the constraint and the count scope change.
- Telemetry's `hub_id` (string such as `hub-001`, `LatestTelemetry.hubId`) is an observation and never writes `currentHub` (review-questions.md, Notes).

## Shape (additions to `pt.ua.workwheels.fleet.api`)

```java
public record VehicleRef(UUID id, String identifier) {}                  // unchanged
public record VehiclePlacement(UUID vehicleId, UUID organizationId, UUID currentHubId /* nullable */) {}

public interface VehicleHubs {   // name proposed; may be folded into FleetApi
    Optional<VehiclePlacement> placement(UUID vehicleId);

    /**
     * Sets currentHub = hubId. Locks the vehicle row, refuses if it is in use or at another hub
     * (moving between hubs is relocation, WW-33; already at hubId = PLACED, no change), then calls HubCapacity.admitVehicle under the hub lock.
     * Used by: WW-105 initial placement, WW-88 return, WW-33 relocation completion.
     */
    PlacementResult placeAtHub(UUID vehicleId, UUID hubId);

    /** Clears currentHub (trip start WW-87; relocation start WW-33 only if WW-33 Q1 introduces a transit phase, which WW-33 recommends against). Idempotent. No capacity lock needed. */
    void leaveHub(UUID vehicleId);
}

public record PlacementResult(Outcome outcome) {
    public enum Outcome { PLACED, HUB_FULL, HUB_NOT_FOUND, VEHICLE_NOT_FOUND, VEHICLE_NOT_PLACEABLE }
}
```

**Idempotency (ownership matrix: WW-33 moves `currentHub` "atomically and idempotently"):** `placeAtHub(v, H)` when `v` is already at `H` returns `PLACED` and changes nothing; `leaveHub` on a vehicle without a hub is a no-op. WW-33 calls `leaveHub` and `placeAtHub` in one transaction at completion, which makes origin → destination atomic; a retried completion is harmless.

Whether WW-88 and WW-33 call `placeAtHub` with a vehicle that is "in use" (return) or "in transit" (relocation completion): the state precondition differs per caller. Proposed: `placeAtHub` checks only "no current hub"; the lifecycle state rules (IN_USE → AVAILABLE on return, etc.) stay with the calling story and WW-91. For the WW-105 operator placement, the REST layer additionally refuses IN_USE and RESERVED (FR-010, RQ-09).

## Transactional and scope contract

- `placeAtHub` and `leaveHub` are `Propagation.MANDATORY` when called from another module inside its transaction (WW-88's return, WW-33's completion): the vehicle change and the caller's own change commit together. The REST entry point of WW-105 opens the transaction itself.
- The caller's tenant scope applies (bound before the transaction began). The existing `SystemFleetApi` binds `TenantContext.system(...)` around a call (`SystemFleetApi.java:56-74`); that only works when no transaction is open yet. These new operations therefore do **not** switch scope; a caller that needs system scope binds it before opening its transaction.
- Lock order: vehicle row first (this operation), then hub row (inside `HubCapacity.admitVehicle`). See [capacity-check.md](capacity-check.md).

## Not in this contract

Vehicle lifecycle transitions and the activation operation (WW-91), the relocation ticket (WW-33), the trip (WW-87/WW-88).
