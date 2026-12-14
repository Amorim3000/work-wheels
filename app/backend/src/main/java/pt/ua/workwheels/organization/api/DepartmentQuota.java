package pt.ua.workwheels.organization.api;

import java.util.UUID;

/**
 * Quota of one department (XD-07): the stored configured value, F (allocated vehicles, XD-02) and
 * the effective quota min(configured, F) that booking enforces. Always all three, never one value.
 */
public record DepartmentQuota(
        UUID departmentId,
        UUID organizationId,
        int configuredQuota,
        int allocatedVehicles,
        int effectiveQuota) {}
