> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-01/XD-02/XD-17 (WW-105 developer contract).

# Contract: fleet allocation operation and the WW-105 capacity contract it consumes

**Change on 2026-12-07 (Engineering recommendation):** the earlier proposal added `allocateUnallocated(organizationId, count)` and `countAllocated(organizationId)` to `fleet.api.FleetApi`, called by an organization orchestrator. Both are **withdrawn**:
- organization calling `fleet.api` reverses Table 4.4 (organization may depend only on iam) and, with WW-105's `HubOccupancy` implemented by fleet, creates a package cycle;
- the allocated count has one owner, WW-105's `HubOccupancy.vehiclesAllocatedTo` (XD-02); a second counter in WW-13 is removed.

## What WW-13 adds (fleet-internal, no new `fleet.api` method)

```java
// pt.ua.workwheels.fleet.application
@Transactional  // begins in the caller's operator scope (XD-16)
AllocationResult allocate(UUID organizationId, int count, Integer expectedAllocatedCount);

sealed interface AllocationResult {
    record Allocated(List<UUID> vehicleIds, int allocatedVehiclesTotal, List<Warning> warnings) implements AllocationResult {}
}
// Refusals are exceptions mapped to Problem Details: OrganizationNotFound (404),
// CapacityBelowFleet (409 HUB_CAPACITY_BELOW_FLEET), InsufficientVehicles(available) (409),
// AllocationChanged(current) (409, optional guard).
```

Semantics:
- Eligible = `organization_id IS NULL` and state `AVAILABLE`, any `active` flag (Reviewer decision, RQ-3), and no unresolved maintenance ticket (FR-014, PO decision in PR #84; checked through the `VehicleTicketGuard` port that `maintenance` implements, see plan.md).
- All or nothing; no partial result.
- Changes only `organization_id` and `version`; never state, `active` or `current_hub_id`.
- Vehicles are picked in the order their maintenance advisory locks are taken (ascending lock key, the vehicle id breaking a tie between colliding keys; `VehicleTicketGuard.inLockOrder`): organization lock, then advisory locks, then vehicle rows in that same order. Any other writer of several vehicles must use that order. Ascending id was the earlier wording and is not safe: it does not match the key order and can deadlock (engineering change found during implementation; not approved).
- Only the vehicles needed are locked, not the whole pool. Vehicles that already have an unresolved ticket are left out first, by a read without locks (`VehicleTicketGuard.findWithUnresolvedTickets`); a ticket opened after that read is still seen under the vehicle's lock.
- At most 1 000 vehicles per operation.
- Not idempotent: see plan.md, "Retries".

## What WW-13 consumes (Developer contract with WW-105)

From WW-105's capacity contract (`organization.api`, draft in the WW-105 spec):

```java
CapacityDecision admitAllocation(UUID organizationId, int additionalVehicles);
// CapacityDecision(outcome, sumEffectiveCapacity, allocatedVehicles)
// outcome: ACCEPTED | ACCEPTED_WITH_MARGIN_WARNING | BELOW_ALLOCATED_FLEET | ...
```

WW-13 relies on these properties; they must hold in the published version:

1. `Propagation.MANDATORY`: runs inside WW-13's transaction; called before any vehicle lock.
2. Locks the organization row (`SELECT … FOR UPDATE`) before reading F and C, so concurrent allocations and capacity changes of one organization serialize (XD-17).
3. F = `HubOccupancy.vehiclesAllocatedTo(organizationId)`, counting every vehicle with that organization whatever its state or `active` flag (XD-02).
4. The rule, its arithmetic and its outcomes are WW-105's: WW-13 uses the `CapacityDecision` returned by `admitAllocation` (WW-105 `contracts/capacity-check.md` §2 and §4) and does not restate or re-implement BR23. The margin A is read by WW-105 from `organization.hub_margin` (default 0.75, the single source of A); WW-13 does not read it.
5. The decision is not a reservation: WW-13 writes its update in the same transaction before commit.
6. Mapping to HTTP (XD-14): `BELOW_ALLOCATED_FLEET` → `409 HUB_CAPACITY_BELOW_FLEET`; `ACCEPTED_WITH_MARGIN_WARNING` → warning `HUB_MARGIN_LOW` in the 200 body.
7. `CapacityDecision.allocatedVehicles` is F **before** the addition (not F + k). WW-13's optional double-submit guard compares it with `expectedAllocatedCount`. Confirmed: WW-105 states it in `contracts/capacity-check.md` §4 (WW-105 commit 4f4e0d3).

Implemented against WW-105's `organization.api.HubCapacity` on the integration base (not yet on main); no stub in production code.
