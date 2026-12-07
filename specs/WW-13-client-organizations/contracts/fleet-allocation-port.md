> Status: Draft for review, not approved. Prepared 2026-12-07.

# Contract (owned by WW-13, to agree with the fleet owner): `fleet.api` allocation port

Proposed, pending review. Added to `pt.ua.workwheels.fleet.api.FleetApi` (fleet/api/FleetApi.java). PR #84 (WW-116) also changes `FleetApi`; agree merge order.

```java
/** Allocates exactly {@code count} eligible unallocated vehicles to {@code organizationId}, or none.
 *  Must be called inside the caller's transaction, which must have begun in operator scope. */
AllocationResult allocateUnallocated(UUID organizationId, int count);

/** Vehicles currently allocated to the organization (input to the BR23 check, if WW-105 needs it). */
long countAllocated(UUID organizationId);

sealed interface AllocationResult {
    record Allocated(List<UUID> vehicleIds) implements AllocationResult {}
    record Shortage(int available) implements AllocationResult {}
}
```

**Semantics**
- Eligible = `organization_id IS NULL` and the RQ-3 rule (not decided).
- All-or-nothing: `Shortage` means no row changed.
- Never changes state, active flag or current hub; increments each allocated vehicle's version.
- Concurrency: two callers never receive the same vehicle (row locks, conditional update).
- Not idempotent by design: a retried request allocates again; the caller's transaction boundary prevents partial results.

**Consumers:** WW-13's organization orchestrator only. Not for relocation (WW-33 owns moving a vehicle between organizations or hubs).
