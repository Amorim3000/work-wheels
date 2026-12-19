package pt.ua.workwheels.organization.api;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

/**
 * WW-90 (PO Q-03, 19 Dec 2026): the contract availability target of a client organization, a
 * percentage between 0 and 100 (90 by default). Read in the caller's tenant scope. Empty when no
 * target is configured: the caller must show "target unavailable", never 0 %.
 */
public interface AvailabilityTargets {
    Optional<BigDecimal> targetPercentOf(UUID organizationId);
}
