package pt.ua.workwheels.organization.api;

import java.util.UUID;

/**
 * Taken by any operation that changes an organization's allocated vehicle count F, first in its
 * transaction (XD-17): {@code SELECT … FOR UPDATE} on the organization row, which excludes {@code
 * lockQuota} (FOR SHARE) and the capacity checks.
 */
public interface FleetSizeLock {
    void lockForFleetSizeChange(UUID organizationId);
}
