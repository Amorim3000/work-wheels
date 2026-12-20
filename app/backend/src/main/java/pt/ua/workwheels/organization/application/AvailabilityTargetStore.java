package pt.ua.workwheels.organization.application;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

/** WW-90 Q-06: the stored contract availability target of a client organization (V28). */
public interface AvailabilityTargetStore {
    /** The organization's target; its percent is null when none is configured. */
    record Target(UUID organizationId, BigDecimal targetPercent) {}

    /** Empty when the organization has no rules of use visible in the caller's scope. */
    Optional<Target> find(UUID organizationId);

    /** False when the organization has no rules of use visible in the caller's scope. */
    boolean change(UUID organizationId, BigDecimal targetPercent);
}
