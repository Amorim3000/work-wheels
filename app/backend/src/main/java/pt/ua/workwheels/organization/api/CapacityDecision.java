package pt.ua.workwheels.organization.api;

/**
 * Outcome of the one BR11/BR23 check (contracts/capacity-check.md §4).
 *
 * <p>For the organization-level checks (registration, capacity changes, allocation) {@code
 * sumEffectiveCapacity} is {@code C} after the change being admitted and {@code allocatedVehicles}
 * is {@code F} read under the organization lock, <em>before</em> the change (for {@link
 * HubCapacity#admitAllocation} the count without {@code additionalVehicles}); callers never add or
 * subtract it again. For the per-hub check ({@link HubCapacity#admitVehicle}) both are 0. {@code C}
 * is a long because a sum of 32-bit capacities can exceed an int.
 */
public record CapacityDecision(Outcome outcome, long sumEffectiveCapacity, int allocatedVehicles) {
    public enum Outcome {
        ACCEPTED,
        /** Saved, with the warning {@code HUB_MARGIN_LOW}: {@code A × C < F ≤ C}. */
        ACCEPTED_WITH_MARGIN_WARNING,
        /** BR11: the hub's vehicles already reach its effective capacity. */
        HUB_FULL,
        /** BR11 on a capacity decrease: below the vehicles currently at the hub. */
        BELOW_HUB_OCCUPANCY,
        /** Physical capacity below an explicit client rule capacity (XD-03). */
        BELOW_RULE_CAPACITY,
        /** Rule capacity above the physical capacity. */
        RULE_ABOVE_PHYSICAL,
        /** BR23 blocking part: {@code C < F}. */
        BELOW_ALLOCATED_FLEET,
        /** Unknown hub or organization, or outside the caller's scope. */
        HUB_NOT_FOUND
    }

    public boolean accepted() {
        return outcome == Outcome.ACCEPTED || outcome == Outcome.ACCEPTED_WITH_MARGIN_WARNING;
    }

    public boolean marginWarning() {
        return outcome == Outcome.ACCEPTED_WITH_MARGIN_WARNING;
    }
}
