package pt.ua.workwheels.organization.api;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Read-only quota for reporting (WW-24, T009b), separate from {@link UseRulesApi} so reporting
 * never sees {@code lockQuota}. Takes no lock; opens its own read-only transaction or joins the
 * caller's. Obeys the caller's tenant scope.
 */
public interface DepartmentQuotaQuery {
    /**
     * Configured, F and effective quota (XD-07). Empty for an unknown department, one outside the
     * caller's scope, or no scope at all.
     */
    Optional<DepartmentQuota> quotaOf(UUID departmentId);

    /**
     * The quota of every department of the organization, reading F once. Empty for an organization
     * without departments, outside the caller's scope, or no scope at all.
     */
    List<DepartmentQuota> quotasOf(UUID organizationId);
}
