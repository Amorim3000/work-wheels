package pt.ua.workwheels.iam;

import java.util.UUID;

/**
 * What an authenticated caller may see in reporting, resolved by {@code iam} from the effective
 * authorities and the local memberships and handed over as a request attribute. Absent means no
 * access. It is not a database tenant scope.
 *
 * @param platform fleet managers and admins see the whole platform
 * @param organizationId the client manager's one organization; null for the platform
 */
public record ReportingAccess(boolean platform, UUID organizationId) {
    /** Request attribute holding the {@code ReportingAccess}. */
    public static final String ATTRIBUTE = "pt.ua.workwheels.reportingAccess";

    /** Request attribute holding the caller's one organization (UUID), for request metrics. */
    public static final String CALLER_ORGANIZATION = "pt.ua.workwheels.callerOrganization";

    /**
     * Request attribute holding the organization the caller manages as Client Manager (UUID), for
     * WW-24 and WW-90. It comes from that membership alone: operator roles neither add to it nor
     * widen it.
     */
    public static final String MANAGED_ORGANIZATION = "pt.ua.workwheels.managedOrganization";
}
