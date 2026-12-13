package pt.ua.workwheels.organization.api;

import java.util.UUID;

/**
 * The one implementation of BR11 (per hub) and BR23 (per organization, with the {@code
 * HUB_MARGIN_LOW} warning), published by WW-105 for WW-13, WW-23, WW-33, WW-87 and WW-88
 * (contracts/capacity-check.md). Consumers call it and never re-implement the rule or the counts.
 *
 * <p>Binding contract (§5):
 *
 * <ul>
 *   <li>Every method requires an open transaction ({@code Propagation.MANDATORY}) and fails fast
 *       without one. A decision is not a reservation: it holds only until the caller commits, and
 *       the caller writes its change in the same transaction.
 *   <li>The tenant scope is the caller's, bound before the transaction began; these methods never
 *       switch scope. Called without any scope they fail.
 *   <li>Locks follow the global order {@code organization → … → vehicle → hub} (XD-17). A caller
 *       holding a vehicle lock must never call an organization-level method.
 * </ul>
 */
public interface HubCapacity {
    /**
     * BR11 for a vehicle arriving at a hub. The caller already holds the vehicle row lock; this
     * locks the hub row, counts the vehicles there and compares with the effective capacity. A hub
     * that is unknown, outside the scope or of another organization than {@code
     * vehicleOrganizationId} is {@code HUB_NOT_FOUND}. Only decides; the caller writes.
     */
    CapacityDecision admitVehicle(UUID hubId, UUID vehicleOrganizationId);

    /**
     * BR23 for allocating {@code additionalVehicles} more vehicles to the organization (WW-13).
     * Locks the organization row; the caller then locks the vehicles (in the order of {@code
     * VehicleTicketGuard.inLockOrder}) and writes.
     */
    CapacityDecision admitAllocation(UUID organizationId, int additionalVehicles);

    /**
     * BR23 for registering a hub of {@code physicalCapacity} places. Locks the organization row.
     * Only decides; the caller inserts the hub.
     */
    CapacityDecision admitHubRegistration(UUID organizationId, int physicalCapacity);

    /**
     * Changes a hub's physical capacity (≥ 1). Locks organization then hub; refuses below the
     * vehicles at the hub, below an explicit rule capacity, and BR23. Writes the new value itself
     * when accepted.
     */
    CapacityDecision changePhysicalCapacity(UUID hubId, int newPhysicalCapacity);

    /**
     * Sets ({@code ≥ 0}) or clears ({@code null}, effective = physical) a hub's client rule
     * capacity (WW-23). Locks organization then hub; refuses a rule above physical, below the
     * vehicles at the hub, and BR23. Writes the new value itself when accepted.
     */
    CapacityDecision changeRuleCapacity(UUID hubId, Integer newRuleCapacityOrNull);
}
