package pt.ua.workwheels.organization.application;

import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.organization.domain.UseRulesNotFoundException;
import pt.ua.workwheels.organization.domain.UseRulesValidationException;

/**
 * WW-90 Q-06 (PO decision, 20 Dec 2026): the availability target is a term of each client's
 * contract, 90 % by default, and the operator sets it. A percentage between 0 and 100 with at most
 * two decimals (V28 {@code numeric(5,2)}); null removes it, which the KPI page shows as "target
 * unavailable", never as 0 % or a miss. Runs in the caller's scope: the operator's fleet manager
 * sees every client organization (row-level security), anyone else is refused at the route.
 */
@Service
@Transactional
public class AvailabilityTargetService {
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private final AvailabilityTargetStore store;

    AvailabilityTargetService(AvailabilityTargetStore store) {
        this.store = store;
    }

    @Transactional(readOnly = true)
    public AvailabilityTargetStore.Target target(UUID organizationId) {
        return store.find(organizationId).orElseThrow(UseRulesNotFoundException::new);
    }

    public AvailabilityTargetStore.Target change(UUID organizationId, BigDecimal targetPercent) {
        if (targetPercent != null) {
            if (targetPercent.signum() < 0 || targetPercent.compareTo(HUNDRED) > 0) {
                throw UseRulesValidationException.of(
                        "targetPercent", "must be between 0 and 100, or null for no target");
            }
            if (targetPercent.stripTrailingZeros().scale() > 2) {
                throw UseRulesValidationException.of(
                        "targetPercent", "must have at most two decimals");
            }
        }
        if (!store.change(organizationId, targetPercent)) throw new UseRulesNotFoundException();
        return target(organizationId);
    }
}
