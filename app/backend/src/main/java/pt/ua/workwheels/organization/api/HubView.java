package pt.ua.workwheels.organization.api;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Cross-module view of a hub (WW-105, contracts/organization-api-hubs.md). A plain read: the values
 * may be stale as soon as they are returned, so no placement, return or capacity change may be
 * decided from it; those go through {@link HubCapacity}, which takes the locks.
 *
 * @param effectiveCapacity the client rule capacity when set, otherwise the physical capacity
 *     (XD-03)
 * @param currentCount vehicles whose current hub is this hub, in any lifecycle state (D-05, XD-13)
 */
public record HubView(
        UUID id,
        UUID organizationId,
        String name,
        BigDecimal latitude,
        BigDecimal longitude,
        int effectiveCapacity,
        int currentCount) {
    public int freePlaces() {
        return Math.max(0, effectiveCapacity - currentCount);
    }
}
