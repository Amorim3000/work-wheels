package pt.ua.workwheels.organization.domain;

import java.math.BigDecimal;

/**
 * Department quota (BR2, XD-07). The configured quota is a whole number ≥ 0 and, at the moment it
 * is changed, at most F (the organization's allocated vehicles, XD-02). The quota booking enforces
 * is the effective one, min(configured, F): when F falls the configured value is kept and the
 * effective one recovers by itself when F rises again. The initial value of a new department is
 * {@link pt.ua.workwheels.organization.api.DepartmentQuotaRule}.
 */
public final class QuotaPolicy {
    private QuotaPolicy() {}

    /** FR-002: whole number ≥ 0, else a field error on {@code quota} (422). */
    public static int parse(BigDecimal quota) {
        return WholeNumbers.of(quota)
                .filter(q -> q >= 0)
                .orElseThrow(() ->
                        UseRulesValidationException.of(
                                "quota", "must be a whole number of at least 0"));
    }

    /** BR2 at change time: {@code quota ≤ F}, else {@link QuotaAboveAllocationException}. */
    public static int requireWithinAllocation(int quota, int allocatedVehicles) {
        if (quota < 0 || allocatedVehicles < 0) {
            throw new IllegalArgumentException("Quota and F are never negative");
        }
        if (quota > allocatedVehicles) {
            throw new QuotaAboveAllocationException(allocatedVehicles);
        }
        return quota;
    }

    public static int effective(int configured, int allocatedVehicles) {
        if (configured < 0 || allocatedVehicles < 0) {
            throw new IllegalArgumentException("Quota and F are never negative");
        }
        return Math.min(configured, allocatedVehicles);
    }
}
