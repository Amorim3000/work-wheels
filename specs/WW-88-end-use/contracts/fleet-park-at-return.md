> Status: Draft / Pending independent approval. Approver: none. Interface owner: fleet module (Francisco Correia must agree). Business rule and implementation: WW-88.

# Contract: `fleet.api.VehicleHubs.parkAtReturn`

**Kind:** inter-module Java port, **proposed** (does not exist). It is entry A3b of the fleet/organization additions list (branch `WW-30-booking`, `specs/WW-30-booking/contracts/required-api-additions.md`); signature and outcomes below are that entry's. WW-105 promised it in `specs/WW-105-hubs/contracts/vehicle-current-hub.md` (branch `WW-105-hubs`, PR #109): "`parkAtReturn(vehicleId, hubId)` | WW-88 | caller has validated the trip end; hub of the vehicle's organization (BR10) | already at `hubId` → `PLACED`", and "lifecycle state changes (IN_USE → AVAILABLE, etc.) stay with the calling story and WW-91".
**Consumer:** `booking` (end trip). **Capacity rule:** reused, never re-implemented: `organization.api.HubCapacity.admitVehicle` (existing, `HubCapacity.java:29` @ 07853fa, the merge of WW-33 a797945 and WW-24 00954d9).

## Why the state change lives here (Q88-7)

Only fleet may write the vehicle (Table 4.4, ArchUnit `otherModulesUseOnlyFleetApi`). If booking set the state in a second call, a crash or a refusal between "hub written" and "state written" would leave an available vehicle in use or the reverse. One method changes current hub and state under one vehicle lock. This departs from the WW-105 draft sentence above (`vehicle-current-hub.md:41-42`); one request to Francisco to change that line, and he decides (`review-questions.md` Q88-7).

## Existing pieces it builds on (@ 07853fa)

- `VehiclePlacementService.assignHub(Vehicle, HubView)` (`:126`): same-organization check, then `capacity.admitVehicle`, then `vehicles.update(vehicle.atHub(hubId))`.
- `Vehicle.atHub` (`Vehicle.java:253`): needs an allocated vehicle, no other hub, no relocation marker. It throws; `parkAtReturn` must pre-check and return outcomes instead.
- `Vehicle.markUnderMaintenance()` (`:378`) and `releaseFromMaintenance()` (`:401`). `FleetApi.markUnderMaintenanceUnlessInUse` exists so tickets and telemetry leave an in-use vehicle alone.
- `LifecycleCause` has no trip values yet (`fleet/domain/LifecycleCause.java`): `TRIP_ENDED` is added with `TRIP_STARTED`, `BOOKING_WINDOW_OPENED` and `BOOKING_RELEASED` once, by WW-87 (A4); WW-88 only uses `TRIP_ENDED`.

## Shape (names are proposals; semantics are the contract)

```java
// in pt.ua.workwheels.fleet.api.VehicleHubs
ReturnResult parkAtReturn(UUID vehicleId, UUID hubId, BooleanSupplier blockedWhileVehicleLocked);

public record ReturnResult(Outcome outcome, VehicleState resultingState) {
    public enum Outcome {
        PARKED,                // placed at the hub, state AVAILABLE
        PARKED_IN_MAINTENANCE, // placed at the hub, state MAINTENANCE
        HUB_FULL,              // BR11: nothing changed
        HUB_NOT_FOUND,         // unknown, outside scope or another organization: nothing changed
        VEHICLE_NOT_FOUND,
        VEHICLE_NOT_PLACEABLE  // see preconditions: nothing changed
    }
}
```

The supplier is owned by booking and reads the blocking maintenance-ticket and telemetry facts. Fleet invokes it exactly once after locking and validating the vehicle, while the vehicle row remains locked. This preserves fleet's dependency boundary while avoiding a second vehicle lock in booking (`contracts/rest-trip-end.md` step 5). The interface-owner decision remains pending with Francisco (Q88-7).

## Semantics

1. Locks the vehicle row (`FOR NO KEY UPDATE`, existing `lockVehicle`). Precondition: caller holds no hub lock and has already locked booking and trip.
2. Finds the hub in the caller's scope (`Hubs.find`); empty → `HUB_NOT_FOUND`. Hub of another organization than the vehicle → `HUB_NOT_FOUND` (same as `admitVehicle`).
3. **Preconditions on the vehicle** (else `VEHICLE_NOT_PLACEABLE`, nothing changed, caller counts a metric): allocated; `relocating_to_hub_id` is null; `currentHub` is null or equals `hubId`; state is `IN_USE`, or `MAINTENANCE` (a vehicle that was put in maintenance by a path that moves in-use vehicles, `markUnderMaintenance`). `RESERVED`, `AVAILABLE` without being at this hub, `RETIRED` are refused.
4. **Repeat:** vehicle already at `hubId` and not in a trip (state AVAILABLE or MAINTENANCE) → returns `PARKED` / `PARKED_IN_MAINTENANCE` with no change and **without** a capacity check (like `placeFromOperatorLocation`). The trip layer's own status check makes this a defensive path only.
5. Invoke `blockedWhileVehicleLocked` once, after preconditions and before the capacity check. Its reads run while the vehicle row is locked; fleet imports neither maintenance nor telemetry.
6. `HubCapacity.admitVehicle(hubId, vehicle.organizationId())`: `HUB_FULL` → return `HUB_FULL`, nothing written. Accepted or accepted with margin warning → continue (the warning has no meaning for a return).
7. Write, same transaction, one `vehicles.update`: `currentHub = hubId`; state: `MAINTENANCE` if the callback returned true or the vehicle was already `MAINTENANCE`, else `AVAILABLE`. The `active` flag is never changed. A history entry (`TRIP_ENDED`, with the resulting state) is written **only when `LifecycleTransition.recorded(before, saved)` is true** (if the vehicle was already `MAINTENANCE`, `V19` `ck_lifecycle_real_change` forbids inserting a no-op state transition). Clarify `actorSubject` (`USER` vs `SYSTEM`, `V19` `ck_lifecycle_actor`) with Francisco.
7. When the result is `PARKED_IN_MAINTENANCE`, publish `VehicleWithdrawn(BLOCKED)` after commit (enum value exists, no publisher; A6: fleet publishes, the return call site is WW-88's). The event carries `organizationId`; WW-30's listener binds it and calls `reassignBooking` in its own transaction with no lock held (R13 pattern in WW-30 `contracts/booking-reassignment.md`). Events are best effort; WW-30's sweep is the guarantee.

## Transaction and locks

`Propagation.MANDATORY`; caller's tenant scope (bound before the transaction, XD-16; never switches scope). Order inside: vehicle → hub (inside `admitVehicle`). Global order for the caller: `booking → trip → vehicle → hub → ledger_entry` (see `plan.md` for how it differs from the XD-17 text). No organization-level call, no maintenance advisory lock, no external call.

## Failure behaviour

Outcomes are values, so a full hub commits the caller's extension write. Unexpected exceptions roll back everything (including the trip update). `VehicleBusyException` (optimistic version conflict inside fleet, existing) is mapped by the caller to **409 `VEHICLE_BUSY`** (existing code and status); nothing is written and a retry is safe. A lock wait that times out is a different case: 503 `BOOKING_BUSY` (`rest-trip-end.md`).

## Concurrency guarantee

Two callers returning two vehicles to the last place: both lock their own vehicle, both ask `admitVehicle`, which serialises on the hub row and counts occupancy after the first writer commits. READ COMMITTED sees the committed count; exactly one is accepted. Capacity changes (`changePhysicalCapacity`, `changeRuleCapacity`: organization → hub) meet returns only on the hub row.

## Approval and tests

Approval: none; needs Francisco (fleet interface) and the WW-105 developer. Contract tests (planned): every outcome; repeat at the same hub; precondition refusals including relocation marker; state table (IN_USE→AVAILABLE, IN_USE→MAINTENANCE, MAINTENANCE kept); history entry; `active` flag untouched; two concurrent returns to the last place; return versus capacity decrease; fake implementation (in-memory) for booking tests behaves identically.
