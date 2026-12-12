package pt.ua.workwheels.reporting.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

/**
 * One department's simultaneous bookings at one instant (WW-24, phase 1). The quotas are the ones
 * {@code organization} answers; reporting never derives the effective one.
 */
public record CurrentDepartmentUsage(
        UUID departmentId,
        String departmentName,
        int usage,
        int effectiveQuota,
        int configuredQuota) {

    public QuotaState state() {
        if (usage > effectiveQuota) {
            return QuotaState.OVER;
        }
        if (effectiveQuota == 0) {
            return QuotaState.NO_CAPACITY;
        }
        return usage == effectiveQuota ? QuotaState.FULL : QuotaState.BELOW;
    }

    /** One decimal and not capped at 100; null with no capacity to divide by (FR-007). */
    public BigDecimal percentage() {
        return effectiveQuota == 0
                ? null
                : BigDecimal.valueOf(usage * 100L)
                        .divide(BigDecimal.valueOf(effectiveQuota), 1, RoundingMode.HALF_UP);
    }
}
