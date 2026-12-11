> Status: Draft — review consolidated 2026-12-07; not approved.

# Contract: BR11 / BR23 capacity check and the allocated-vehicle count

**Producer:** WW-105. Interfaces published on day 1; implementation in WW-105.
**Consumers:** WW-13 (allocation), WW-23 (rule capacity, quota ceiling), WW-33 (relocation completion), WW-87 (trip start, no check), WW-88 (return). They call this contract; they never re-implement BR11, BR23 or the count.
**Register items implemented here:** XD-01 (BR23), XD-02 (count), XD-03 (physical vs effective), XD-13 (occupancy by `currentHub`), XD-14 (codes), XD-16 (scope), XD-17 (lock order).
**Sources:** BR11, BR23 (Official requirement, Product Spec §3.2.4); ADR 0011; ADR 0003; ADR 0016; D-05, D-07 (PO decision recorded in WW-107, PR #80 not merged yet).
**Enforcing module (F12):** `organization` (option A, Engineering recommendation, [research.md R1](../research.md)).

## 1. Definitions (binding for every consumer)

| Term | Definition | Provenance |
| --- | --- | --- |
| `F` (allocated vehicles) | count of `vehicle` rows with `organization_id` = org, **any** state (AVAILABLE, RESERVED, IN_USE, MAINTENANCE, RETIRED) and any `active` value | Official requirement (BR23 "allocated"), XD-02. Retirement deallocation: PO decision XD-12 (2026-12-09), done by WW-91's removal confirmation |
| Physical capacity | `hub.physical_capacity`, integer ≥ 1, set by the Fleet Manager (WW-105) | Official requirement (AC1, ADR 0011) |
| Rule capacity | `hub.rule_capacity`, nullable integer, 0 ≤ rule ≤ physical, set by the Client Manager (WW-23) | Official requirement (ADR 0011, Figure 3.1a); column placement XD-03 |
| Effective capacity | `rule_capacity` when not null, otherwise `physical_capacity` | Official requirement; default when null is a Reviewer decision (XD-03) |
| `C` | sum of effective capacities of the organization's hubs | Official requirement (BR23) |
| Occupancy of a hub | count of vehicles with `current_hub_id` = hub. Never filtered by state or `active` | PO decision D-05, XD-13 |
| `A` | `organization.hub_margin`, default 0.75, no write path in WW-105. The single source of A: every consumer reads it here; WW-23 `RuleDefaults` only provides the default value, never a second A | Official requirement (Table 3.1); per-organization storage is a Reviewer decision |

BR11 and BR23 always use the **current** effective capacity, never a value copied into a booking (XD-03).

## 2. The rule (one pure function, organization domain)

```text
CapacityRule.aggregate(C, F, A):
  C < F            → BELOW_ALLOCATED_FLEET                 (409 HUB_CAPACITY_BELOW_FLEET)
  A × C < F        → ACCEPTED_WITH_MARGIN_WARNING          (warning HUB_MARGIN_LOW)
  otherwise        → ACCEPTED
CapacityRule.perHub(occupancy, effective):
  occupancy + 1 > effective → HUB_FULL                    (409 HUB_FULL)
Exact arithmetic: A is numeric(3,2); compare F × 100 > A×100 × C in integers. No floating point.
```

Oracle table (from the Product Specification, not from code). `F = 60`, `A = 0.75`:

| `C` | Outcome |
| ---: | --- |
| 80 | ACCEPTED |
| 79 | ACCEPTED_WITH_MARGIN_WARNING |
| 70 | ACCEPTED_WITH_MARGIN_WARNING |
| 60 | ACCEPTED_WITH_MARGIN_WARNING |
| 59 | BELOW_ALLOCATED_FLEET |

Per hub: effective 5, occupancy 4 → admit; occupancy 5 → HUB_FULL.

## 3. Which operation checks what (XD-01)

| Operation | Owner | Changes | Checks |
| --- | --- | --- | --- |
| Register hub | WW-105 | `C` up | BR23 on the final state (see §6, XD-04) |
| Change physical capacity | WW-105 | effective may change | not below occupancy; not below explicit rule; BR23 |
| Change rule capacity (set, change, clear) | WW-23 | effective changes | rule ≤ physical (`RULE_ABOVE_PHYSICAL`, checked inside `changeRuleCapacity` under the organization → hub lock; WW-23 does no pre-check); not below occupancy; BR23. Effective 0 is allowed only when the hub is empty and BR23 holds |
| Allocate N vehicles | WW-13 | `F` up by N | BR23 with `F + N` (all-or-nothing) |
| Initial placement | WW-105 | occupancy +1 | BR11 at the hub |
| Trip start | WW-87 | occupancy −1 | none |
| Return (trip end) | WW-88 | occupancy +1 | BR11 at the return hub |
| Relocation start (IN_PROGRESS) | WW-33 | occupancy −1 at origin | none |
| Relocation completion | WW-33 | occupancy +1 at destination | BR11 at the destination only (`F`, `C` unchanged) |
| Deallocation after confirmed physical removal of a retired vehicle | WW-91 | `F` down, occupancy −1 | none (only makes the invariants easier). XD-12, PO decision 2026-12-09 |

D-07 (WW-107) also says BR23 is checked "on relocation"; relocation cannot change `F` or `C`, so the only check is BR11 at the destination. The Google Doc sync of D-07 is pending (XD-01).

## 4. Shape (package `pt.ua.workwheels.organization.api`)

Names are proposals (Engineering recommendation); semantics are the contract.

```java
public interface HubCapacity {
    /** BR11. Caller already holds the vehicle row lock. Locks the hub row, counts occupancy, compares with effective capacity. */
    CapacityDecision admitVehicle(UUID hubId, UUID vehicleOrganizationId);

    /** BR23 for WW-13. Locks the organization row. Caller then locks the vehicles (ascending id) and writes. */
    CapacityDecision admitAllocation(UUID organizationId, int additionalVehicles);

    /** WW-105 registration. Locks the organization row; BR23 with C + physicalCapacity. */
    CapacityDecision admitHubRegistration(UUID organizationId, int physicalCapacity);

    /** WW-105. Locks organization then hub; occupancy, explicit rule, BR23. */
    CapacityDecision changePhysicalCapacity(UUID hubId, int newPhysicalCapacity);

    /** WW-23. null clears the rule (effective = physical). Locks organization then hub; refuses a rule above physical (RULE_ABOVE_PHYSICAL). */
    CapacityDecision changeRuleCapacity(UUID hubId, Integer newRuleCapacityOrNull);
}

// allocatedVehicles = F read under the lock, BEFORE the change being admitted (for admitAllocation:
// the count without additionalVehicles). Callers never add or subtract it again.
public record CapacityDecision(Outcome outcome, int sumEffectiveCapacity, int allocatedVehicles) {
    public enum Outcome {
        ACCEPTED,
        ACCEPTED_WITH_MARGIN_WARNING,   // HUB_MARGIN_LOW
        HUB_FULL,                       // BR11
        BELOW_HUB_OCCUPANCY,            // BR11 on a capacity decrease
        BELOW_RULE_CAPACITY,            // physical below explicit client rule (XD-03)
        RULE_ABOVE_PHYSICAL,            // changeRuleCapacity: rule above physical, checked under the organization → hub lock
        BELOW_ALLOCATED_FLEET,          // BR23 blocking part
        HUB_NOT_FOUND                   // unknown or outside scope
    }
    public boolean accepted() { return outcome == Outcome.ACCEPTED || outcome == Outcome.ACCEPTED_WITH_MARGIN_WARNING; }
}

/** Declared by organization, implemented by fleet (dependency inversion; fleet → organization.api). Runs in the caller's transaction and scope. */
public interface HubOccupancy {
    Map<UUID, Integer> vehiclesAt(Collection<UUID> hubIds);   // occupancy, D-05
    int vehiclesAllocatedTo(UUID organizationId);              // F, XD-02: the single count for WW-13, WW-23, WW-105
}
```

`changePhysicalCapacity` and `changeRuleCapacity` write the new value themselves (organization owns the hub row). `admitVehicle`, `admitAllocation` and `admitHubRegistration` only decide; the caller writes its change in the same transaction after an accepted decision.

## 5. Transaction, scope and lock contract (binding)

1. **`Propagation.MANDATORY`** on every `HubCapacity` method. Called without a transaction it fails fast. A decision is not a reservation; it is only valid until the caller's commit.
2. **The caller writes in the same transaction** and commits; on any later failure the whole transaction rolls back (no partial state).
3. **Tenant scope is the caller's**, bound before the transaction starts (ADR 0016, XD-16). These methods never switch to `TenantContext.system(...)`. Because only vehicles allocated to the hub's organization can be at its hubs (data-model I3), a client-scope count is complete.
4. **Global lock order** (XD-17, Engineering recommendation; Developer contract with WW-13, WW-23, WW-30, WW-31, WW-33, WW-87, WW-88; maintenance advisory lock agreed with the WW-35 developer, PR #106, 2026-12-10): `account → membership → organization → department → maintenance advisory lock (per vehicle) → ticket → booking → trip → vehicle → hub`; rows of one type by ascending id; take only what the operation needs.

| Operation | Story | Locks in order |
| --- | --- | --- |
| Register hub, change physical capacity | WW-105 | organization → hub |
| Change rule capacity | WW-23 | organization → hub |
| Allocate N vehicles | WW-13 | organization → maintenance advisory locks (ascending key) → vehicles (ascending id) |
| Initial placement | WW-105 | vehicle → hub |
| Start trip | WW-87 | account (share) → booking → trip → vehicle; no hub lock |
| End trip (return) | WW-88 | trip → vehicle → hub |
| Relocation start / completion | WW-33 | maintenance advisory lock → ticket → vehicle (→ hub on completion) |
| Confirm physical removal | WW-91 | maintenance advisory lock → vehicle → hub |

A caller holding a vehicle lock must never then ask for the organization lock (`admitAllocation`, `admitHubRegistration`, capacity changes). Deadlock freedom is **not** proven by this table; the concurrency tests in each story check it per operation. PostgreSQL aborts any unforeseen deadlock; the loser surfaces a retryable error and writes nothing.

5. **Why decreases need no hub lock:** trip start and relocation start only lower occupancy, which can only make a concurrent check stricter.

## 6. Organizations already below BR23 (XD-04, Pending PO approval)

Until the PO decides, the rule is applied **literally**: any registration or change that leaves `C < F` is refused, also when it improves an existing deficit. Example: 48 allocated vehicles, no hubs; registering one hub of 30 → `C = 30 < 48` → refused.

Data actually affected today: only databases loaded with the opt-in seed profile `synthetic-inventory-100` (`WW_SYNTHETIC_DATA_ENABLED=true`, default false; set in `app/deploy.env.example`): Hospital da Ria 48 and Universidade de Aveiro 29 allocated vehicles, no hubs. Migrations V1–V8 allocate no vehicle; no product operation allocates vehicles before WW-13. The new seed profile (FR-019) creates hubs before placing vehicles, so a fresh or reset database never enters this state.

Options presented to the PO (not implemented until decided):
- **A** (Reviewer preference): while `C < F`, allow only hub registrations and capacity increases, refuse new allocations; restrictions on trip starts are for the PO, because D-07's return guarantee does not hold below BR23.
- **B** (Engineering alternative, KISS): no exception. Register several hubs in one atomic request and/or create hubs in the same seed step, so BR23 is checked once on the final state (48 vehicles → two hubs of 30 registered together → 60 ≥ 48, accepted with `HUB_MARGIN_LOW`).

No organization state machine either way.

## 7. Return guarantee (D-07) and its conditions

While BR23 holds, a returning vehicle has a place: it is in use, so it occupies no place (D-05); parked vehicles ≤ `F − 1` < `C`; so some hub of the organization has a free place. Conditions: every addition to a hub goes through `admitVehicle` under the hub lock; every change to `C` or `F` goes through this contract under the organization lock; only the organization's own vehicles occupy its hubs. Vehicles in relocation transit also count in `F` and occupy no place, so the guarantee still holds for them. What a return does at a full hub (BR24, D-06) is WW-88's.

## 8. HTTP mapping (XD-14; consumers use the same codes)

| Outcome | HTTP | Problem `code` |
| --- | --- | --- |
| HUB_FULL | 409 | `HUB_FULL` |
| BELOW_HUB_OCCUPANCY | 409 | `HUB_CAPACITY_BELOW_OCCUPANCY` |
| BELOW_RULE_CAPACITY | 409 | `HUB_CAPACITY_BELOW_RULE` (Engineering recommendation; new code) |
| RULE_ABOVE_PHYSICAL | 409 | `RULE_CAPACITY_ABOVE_PHYSICAL` (coordinator decision 2026-12-07; WW-23 maps it) |
| BELOW_ALLOCATED_FLEET | 409 | `HUB_CAPACITY_BELOW_FLEET` |
| HUB_NOT_FOUND | 404 | `HUB_NOT_FOUND`, same body for an unknown hub and a hub outside the caller's scope |
| ACCEPTED_WITH_MARGIN_WARNING | 200 / 201 | `"warnings": [{"code": "HUB_MARGIN_LOW", "detail": "…"}]` |

## 9. Not in this contract

Exceptional overflow places for returns (XD-05, Pending PO approval; the official two-capacity model stays). The full-hub extension and nearest hub (WW-88). Retirement (WW-91, XD-12).
