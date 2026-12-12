package pt.ua.workwheels.organization.api;

/**
 * WW-23 initial-quota rule (XD-07, Reviewer decision): a department is created with quota = F, the
 * number of vehicles allocated to its organization at that moment (XD-02, read through {@link
 * HubOccupancy#vehiclesAllocatedTo}). Published here so department creation (WW-22), a new
 * organization's default department and the seeds all apply the one rule. The caller reads F in the
 * creation transaction, under the organization row lock its own contract names.
 */
public final class DepartmentQuotaRule {
    private DepartmentQuotaRule() {}

    public static int initialQuota(int allocatedVehicles) {
        if (allocatedVehicles < 0) {
            throw new IllegalArgumentException("F cannot be negative: " + allocatedVehicles);
        }
        return allocatedVehicles;
    }
}
