package pt.ua.workwheels.reporting.domain;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Where current quota usage comes from. It must be answered by booking's BR2 counting predicate
 * (WW-30), the one enforcement uses: reporting adds no condition of its own. There is no
 * implementation until WW-30 publishes it, and none may answer "zero" by default.
 */
public interface QuotaUsageSource {
    /**
     * Bookings of the organization that consume quota at {@code asOf}, by the booking's stored
     * department. A department that is absent has none.
     */
    Map<UUID, Integer> usageAt(UUID organizationId, Instant asOf);
}
