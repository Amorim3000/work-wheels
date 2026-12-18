package pt.ua.workwheels.booking.api;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Current quota usage per department at a given instant under BR2 (WW-30), shared so reporting
 * (WW-24) never duplicates the counting predicate.
 */
public interface QuotaUsageQuery {
    Map<UUID, Integer> usageAt(UUID organizationId, Instant asOf);
}
