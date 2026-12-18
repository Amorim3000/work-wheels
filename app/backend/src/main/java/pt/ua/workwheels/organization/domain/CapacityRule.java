package pt.ua.workwheels.organization.domain;

import java.math.BigDecimal;
import pt.ua.workwheels.organization.api.CapacityDecision.Outcome;

/**
 * BR11 and BR23 as pure functions (WW-105, contracts/capacity-check.md §2). The only place the rule
 * is written: open product answers (XD-04, XD-05) change this class and nothing else.
 *
 * <p>Effective capacity = the client rule capacity when set, otherwise the physical capacity
 * (XD-03). {@code C} = sum of effective capacities of the organization's hubs, {@code F} =
 * allocated vehicles (XD-02), {@code A} = the organization's margin. Arithmetic is exact: {@code A}
 * is a decimal and sums are longs, never floating point.
 */
public final class CapacityRule {
    private CapacityRule() {}

    /**
     * BR23: {@code C < F} refuses; {@code A × C < F} accepts with the {@code HUB_MARGIN_LOW}
     * warning; otherwise accepts.
     */
    public static Outcome aggregate(
            long sumEffectiveCapacity, long allocatedVehicles, BigDecimal margin) {
        if (margin == null || margin.signum() <= 0 || margin.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("The hub margin must be in (0, 1]");
        }
        if (sumEffectiveCapacity < allocatedVehicles) {
            return Outcome.BELOW_ALLOCATED_FLEET;
        }
        BigDecimal guaranteed = margin.multiply(BigDecimal.valueOf(sumEffectiveCapacity));
        return guaranteed.compareTo(BigDecimal.valueOf(allocatedVehicles)) < 0
                ? Outcome.ACCEPTED_WITH_MARGIN_WARNING
                : Outcome.ACCEPTED;
    }

    /** BR11 for one more vehicle at a hub. */
    public static Outcome perHub(long occupancy, int effectiveCapacity) {
        return occupancy + 1 > effectiveCapacity ? Outcome.HUB_FULL : Outcome.ACCEPTED;
    }

    public static int effective(int physicalCapacity, Integer ruleCapacity) {
        return ruleCapacity == null ? physicalCapacity : ruleCapacity;
    }

    /**
     * A new physical capacity for a hub. Checks, in this order (hubs-rest-api.md): not below the
     * vehicles at the hub, not below an explicit rule capacity (which it never edits), then BR23.
     *
     * @param otherHubsCapacity sum of effective capacities of the organization's other hubs
     */
    public static Outcome physicalCapacityChange(
            int newPhysical,
            Integer ruleCapacity,
            long occupancy,
            long otherHubsCapacity,
            long allocatedVehicles,
            BigDecimal margin) {
        if (newPhysical < 1) {
            throw new IllegalArgumentException("A physical capacity is at least 1");
        }
        int newEffective = effective(newPhysical, ruleCapacity);
        if (newEffective < occupancy) {
            return Outcome.BELOW_HUB_OCCUPANCY;
        }
        if (ruleCapacity != null && newPhysical < ruleCapacity) {
            return Outcome.BELOW_RULE_CAPACITY;
        }
        return aggregate(otherHubsCapacity + newEffective, allocatedVehicles, margin);
    }

    /**
     * A new client rule capacity ({@code null} clears it). Checks, in this order: not above the
     * physical capacity, not below the vehicles at the hub, then BR23. An effective capacity of 0
     * is allowed only on an empty hub that BR23 still allows.
     */
    public static Outcome ruleCapacityChange(
            Integer newRule,
            int physicalCapacity,
            long occupancy,
            long otherHubsCapacity,
            long allocatedVehicles,
            BigDecimal margin) {
        if (newRule != null && newRule < 0) {
            throw new IllegalArgumentException("A rule capacity is at least 0");
        }
        if (newRule != null && newRule > physicalCapacity) {
            return Outcome.RULE_ABOVE_PHYSICAL;
        }
        int newEffective = effective(physicalCapacity, newRule);
        if (newEffective < occupancy) {
            return Outcome.BELOW_HUB_OCCUPANCY;
        }
        return aggregate(otherHubsCapacity + newEffective, allocatedVehicles, margin);
    }
}
