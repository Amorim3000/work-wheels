> Status: Draft for review, not approved. Prepared 2026-12-07.

# Contract: BR11 / BR23 capacity check (one reusable operation)

**Owner (producer):** WW-105. **Status:** proposed, to be published day 1 (interface and decision type first; implementation in WW-105).
**Consumers:** WW-13 (allocation), WW-33 (relocation), WW-23 (client rule capacity), WW-88 (return). They call it; they do not re-implement BR11 or BR23.
**Sources:** BR11, BR23 (product-baseline, tier a); ADR 0011 (validation on allocation, relocation, capacity changes and trip end; F12); Product Spec §3.2.4 ("Capacity must be checked atomically; the implementation owner and locking design are engineering decisions (F12)"); D-05, D-07 (tier b); PR #80 review point 3 (tier c, open); ADR 0003 (locks).
**Enforcing module (F12):** proposed `organization` (option A in [research.md](../research.md)), pending review.

## Shape (package `pt.ua.workwheels.organization.api`)

```java
public interface HubCapacity {

    /** Per-hub limit (BR11). A vehicle is about to get currentHub = hubId. */
    CapacityDecision admitVehicle(UUID hubId, UUID vehicleOrganizationId);

    /** Aggregate (BR23) for one more vehicle allocated to the organization (WW-13). */
    CapacityDecision admitAllocation(UUID organizationId, int additionalVehicles);

    /** A hub's effective capacity becomes newEffectiveCapacity (operator physical change here, client rule in WW-23). */
    CapacityDecision changeCapacity(UUID hubId, int newEffectiveCapacity);
}

public record CapacityDecision(Outcome outcome, int sumEffectiveCapacity, int allocatedVehicles) {
    public enum Outcome {
        ACCEPTED,
        ACCEPTED_WITH_MARGIN_WARNING,   // BR23 warning part
        HUB_FULL,                       // BR11
        BELOW_HUB_OCCUPANCY,            // BR11 on a capacity decrease (FR-007, RQ-08)
        BELOW_ALLOCATED_FLEET,          // BR23 blocking part
        HUB_NOT_FOUND                   // unknown or outside scope (ADR 0016)
    }
    public boolean accepted() { return outcome == Outcome.ACCEPTED || outcome == Outcome.ACCEPTED_WITH_MARGIN_WARNING; }
}
```

The rule itself lives once, as a pure function in the organization domain (no Spring/JPA):

```text
CapacityRule.evaluate(sumEffective, allocated, A):
  if sumEffective < allocated                → BELOW_ALLOCATED_FLEET      (BR23 blocking)
  if A × sumEffective < allocated            → ACCEPTED_WITH_MARGIN_WARNING (BR23 warning)
  else                                       → ACCEPTED
A is held as an exact ratio (default 3/4): compare 4 × allocated > 3 × sumEffective. No floating point.
```

Boundary table (allocated = 60, A = 0.75), the oracle for unit tests: 80 → ACCEPTED; 79 → WARNING; 70 → WARNING; 60 → WARNING; 59 → BELOW_ALLOCATED_FLEET. Per hub (BR11): capacity 5, count 4 → admit; count 5 → HUB_FULL.

Open inputs (see [review-questions.md](../review-questions.md)): which vehicles count as allocated (RQ-05); whether an increase that stays below the allocated fleet is accepted (RQ-02); which capacity is the per-hub hard limit (RQ-03); who sets A (RQ-07).

## Transactional and scope contract (binding for every consumer)

1. **Every `HubCapacity` method is `Propagation.MANDATORY`.** It must run inside the caller's transaction, because the locks it takes are only useful until the caller has written its own change (vehicle `currentHub`, allocation, new capacity) and committed. Called without a transaction it fails fast.
2. **The caller writes its change in the same transaction, after an accepted decision, and before commit.** A decision is not a reservation that survives the transaction.
3. **Tenant scope is the caller's.** The scope is bound when the transaction begins (ADR 0016, `TenantTransactionManager.java:133-153`); these methods never switch it. The caller's scope must see the hub and the vehicles at it. With the same-organization placement invariant ([vehicle-current-hub.md](vehicle-current-hub.md), RQ-04), every vehicle at a hub belongs to the hub's organization, so a client-scope count is complete. Operator and system work use the system scope bound *before* the transaction starts (the `SystemFleetApi` pattern); a consumer that already has a transaction cannot get system scope by calling a `System*Api` wrapper inside it.
4. **Lock order (one global order for all stories; proposed, pending review):**
   1. `organization` row (`SELECT … FOR UPDATE`) — only for operations that change BR23's sides: allocation and de-allocation (WW-13), capacity changes and hub registration (WW-105, WW-23), cross-organization moves (later, ADR 0017);
   2. `department` row — booking (ADR 0003, WW-30); listed for completeness, never taken by these methods;
   3. `vehicle` rows, ascending id — the caller (fleet, booking, maintenance) locks the vehicle first to validate its state (ADR 0003: booking and relocation lock the vehicle row);
   4. `hub` rows, ascending id — taken inside `admitVehicle` / `changeCapacity`.
   No operation takes them in another order, so no lock cycle exists. `admitAllocation` and `changeCapacity` take (1) themselves; a caller that already holds a vehicle lock and needs (1) violates the order and must restructure (lock the organization first).
5. **What each method locks and counts:**
   - `admitVehicle`: locks the hub row (4); counts vehicles at the hub (`HubOccupancy`) after the lock; compares with the hub's capacity. Every operation that *adds* a vehicle to a hub goes through it, so two placements into the last place serialize on the hub row and the second sees the first's committed vehicle. Operations that *remove* a vehicle from a hub (trip start, relocation start) do not need the lock: they only lower the count, which can only make a concurrent check more conservative.
   - `changeCapacity`: locks the organization (1) then the hub (4); checks BR11 against the hub's current count, then BR23 with the new sum. Two decreases on different hubs of one organization serialize on (1).
   - `admitAllocation`: locks the organization (1); checks BR23 with allocated + n.

## Coverage of PR #80 review point 3 (tier c, open) — how the contract supports it

| Concurrent pair | Serialized on | Result |
| --- | --- | --- |
| Two placements / returns / relocation completions into the last place of one hub | hub row | at most one admitted (BR11, AC6) |
| Return into hub H vs capacity decrease of H | hub row (decrease also holds org row) | the decrease counts the returned vehicle, or the return sees the new capacity |
| Two capacity decreases on hubs H1, H2 of one organization | organization row | the second sees the first's sum (BR23) |
| Allocation vs capacity decrease in one organization | organization row | BR23 holds for both |
| Trip start (leaves hub) vs anything | no lock needed | count only decreases; checks stay safe |
| Same-organization relocation A→B | vehicle row, then hub B | only BR11 at B; BR23 unchanged (both sides constant) |

Why a returning vehicle always finds a place **while the organization satisfies BR23** (D-07 reasoning, tier b). If RQ-02 lets an organization sit below BR23 while hubs are being added, the guarantee does not hold in that state: an operator could place a vehicle into the place an in-use vehicle just left, and the return would meet only full hubs. BR23 is checked against *allocated* vehicles, which include vehicles in use; a vehicle in use occupies no place (D-05); so parked vehicles ≤ allocated − 1 < sum of effective capacities, and some hub of the organization has a free place. This holds under concurrency because every capacity decrease is checked against the allocated count under the organization lock and against the per-hub count under the hub lock, and every addition to a hub takes the hub lock. It also requires that vehicles of other organizations cannot occupy the organization's hubs (RQ-04).

**Not decided here:** what a return does at a full hub, a second full hub, the extension and the "nearest hub" (WW-88; D-06, BR24). WW-88 calls `admitVehicle` at the actual return, in its own transaction, and decides the behaviour on `HUB_FULL`.

## Errors returned to HTTP callers (mapping used by WW-105's API; consumers map their own)

| Outcome | HTTP | Problem `code` |
| --- | --- | --- |
| HUB_FULL | 409 | `HUB_FULL` |
| BELOW_HUB_OCCUPANCY | 409 | `HUB_CAPACITY_BELOW_OCCUPANCY` |
| BELOW_ALLOCATED_FLEET | 409 | `HUB_CAPACITY_BELOW_FLEET` |
| HUB_NOT_FOUND | 404 | `NOT_FOUND` (same body as any unknown id) |
| ACCEPTED_WITH_MARGIN_WARNING | 200/201 | body `warnings: [{"code": "HUB_MARGIN_LOW", ...}]` |

Codes are proposed, pending review; the existing code list is in ADR 0016.
