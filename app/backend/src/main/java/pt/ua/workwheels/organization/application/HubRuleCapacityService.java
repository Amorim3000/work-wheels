package pt.ua.workwheels.organization.application;

import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.organization.api.CapacityDecision;
import pt.ua.workwheels.organization.api.CapacityDecision.Outcome;
import pt.ua.workwheels.organization.api.HubCapacity;
import pt.ua.workwheels.organization.application.HubService.Result;
import pt.ua.workwheels.organization.domain.HubCapacityRefusedException;
import pt.ua.workwheels.organization.domain.HubNotFoundException;
import pt.ua.workwheels.organization.domain.QuotaPolicy;
import pt.ua.workwheels.organization.domain.UseRulesValidationException;

/**
 * WW-23 US4 (Jira AC4): the client's rule capacity of a hub. BR11, BR23, "rule ≤ physical" and
 * their locks (organization → hub, XD-17) are WW-105's {@link HubCapacity#changeRuleCapacity},
 * which also writes the value; this class only validates the input and turns a refusal into an
 * exception so the transaction rolls back (FR-014/FR-015, XD-01, XD-03). It re-implements none of
 * the rules.
 */
@Service
@Transactional
public class HubRuleCapacityService {
    private final HubCapacity capacity;
    private final HubQueryService query;

    HubRuleCapacityService(HubCapacity capacity, HubQueryService query) {
        this.capacity = capacity;
        this.query = query;
    }

    /**
     * Sets ({@code ≥ 0}) or clears ({@code clear}, effective = physical) the rule capacity. Order
     * of refusals: 422, 404 (unknown or another organization's hub), then WW-105's 409s.
     */
    public Result change(UUID hubId, boolean clear, BigDecimal ruleCapacity) {
        Integer rule = null;
        if (!clear) {
            try {
                rule = QuotaPolicy.parse(ruleCapacity);
            } catch (UseRulesValidationException e) {
                throw UseRulesValidationException.of(
                        "ruleCapacity", "must be a whole number of at least 0, or null to clear");
            }
        }
        CapacityDecision decision = capacity.changeRuleCapacity(hubId, rule);
        if (decision.outcome() == Outcome.HUB_NOT_FOUND) {
            throw new HubNotFoundException();
        }
        if (!decision.accepted()) {
            throw new HubCapacityRefusedException(decision);
        }
        return new Result(
                query.findDetails(hubId).orElseThrow(HubNotFoundException::new), decision);
    }
}
