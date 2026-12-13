package pt.ua.workwheels.organization.application;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.organization.api.CapacityDecision;
import pt.ua.workwheels.organization.api.CapacityDecision.Outcome;
import pt.ua.workwheels.organization.api.HubCapacity;
import pt.ua.workwheels.organization.api.HubOccupancy;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.domain.CapacityRule;
import pt.ua.workwheels.organization.domain.Hub;
import pt.ua.workwheels.organization.domain.HubRepository;
import pt.ua.workwheels.organization.domain.HubVersionConflictException;

/**
 * The one BR11/BR23 enforcement (F12 option A): organization takes the organization and hub locks
 * and applies {@link CapacityRule}; fleet supplies the counts through {@link HubOccupancy}. Every
 * value the rule reads is read after the locks that protect it (contracts/capacity-check.md §5).
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class HubCapacityService implements HubCapacity {
    private final HubRepository hubs;
    private final HubOccupancy occupancy;

    HubCapacityService(HubRepository hubs, HubOccupancy occupancy) {
        this.hubs = hubs;
        this.occupancy = occupancy;
    }

    @Override
    public CapacityDecision admitVehicle(UUID hubId, UUID vehicleOrganizationId) {
        requireScope();
        Optional<Hub> hub = hubs.lock(hubId);
        if (hub.isEmpty() || !hub.get().organizationId().equals(vehicleOrganizationId)) {
            return notFound();
        }
        return new CapacityDecision(
                CapacityRule.perHub(occupancyOf(hubId), hub.get().effectiveCapacity()), 0, 0);
    }

    @Override
    public CapacityDecision admitAllocation(UUID organizationId, int additionalVehicles) {
        if (additionalVehicles < 0) {
            throw new IllegalArgumentException("additionalVehicles must not be negative");
        }
        return admitOrganizationChange(organizationId, 0, additionalVehicles);
    }

    @Override
    public CapacityDecision admitHubRegistration(UUID organizationId, int physicalCapacity) {
        if (physicalCapacity < 1) {
            throw new IllegalArgumentException("A physical capacity is at least 1");
        }
        return admitOrganizationChange(organizationId, physicalCapacity, 0);
    }

    private CapacityDecision admitOrganizationChange(
            UUID organizationId, long extraCapacity, int extraVehicles) {
        Optional<BigDecimal> margin = lockOrganization(organizationId);
        if (margin.isEmpty()) {
            return notFound();
        }
        long c = hubs.sumEffectiveCapacity(organizationId) + extraCapacity;
        int f = occupancy.vehiclesAllocatedTo(organizationId);
        return new CapacityDecision(
                CapacityRule.aggregate(c, (long) f + extraVehicles, margin.get()), c, f);
    }

    @Override
    public CapacityDecision changePhysicalCapacity(UUID hubId, int newPhysicalCapacity) {
        return changePhysicalCapacity(hubId, newPhysicalCapacity, null);
    }

    /**
     * As {@link #changePhysicalCapacity(UUID, int)}, with the optimistic version of the REST API
     * checked under the hub lock, before any capacity rule.
     *
     * @throws HubVersionConflictException when {@code expectedVersion} is stale
     */
    public CapacityDecision changePhysicalCapacity(
            UUID hubId, int newPhysicalCapacity, Long expectedVersion) {
        return changeHub(
                hubId,
                expectedVersion,
                (hub, occupied, others, f, margin) ->
                        new Change(
                                CapacityRule.physicalCapacityChange(
                                        newPhysicalCapacity,
                                        hub.ruleCapacity(),
                                        occupied,
                                        others,
                                        f,
                                        margin),
                                newPhysicalCapacity,
                                hub.ruleCapacity()));
    }

    @Override
    public CapacityDecision changeRuleCapacity(UUID hubId, Integer newRuleCapacityOrNull) {
        return changeHub(
                hubId,
                null,
                (hub, occupied, others, f, margin) ->
                        new Change(
                                CapacityRule.ruleCapacityChange(
                                        newRuleCapacityOrNull,
                                        hub.physicalCapacity(),
                                        occupied,
                                        others,
                                        f,
                                        margin),
                                hub.physicalCapacity(),
                                newRuleCapacityOrNull));
    }

    private record Change(Outcome outcome, int physical, Integer rule) {}

    @FunctionalInterface
    private interface Decide {
        Change apply(Hub hub, long occupied, long otherHubs, int allocated, BigDecimal margin);
    }

    /** Organization lock, then hub lock (XD-17); every count is read after both. */
    private CapacityDecision changeHub(UUID hubId, Long expectedVersion, Decide decide) {
        requireScope();
        Optional<Hub> seen = hubs.find(hubId);
        if (seen.isEmpty()) {
            return notFound();
        }
        UUID organizationId = seen.get().organizationId();
        Optional<BigDecimal> margin = lockOrganization(organizationId);
        Optional<Hub> locked = hubs.lock(hubId);
        if (margin.isEmpty() || locked.isEmpty()) {
            return notFound();
        }
        Hub hub = locked.get();
        if (expectedVersion != null && expectedVersion != hub.version()) {
            throw new HubVersionConflictException();
        }
        long others = hubs.sumEffectiveCapacity(organizationId) - hub.effectiveCapacity();
        int f = occupancy.vehiclesAllocatedTo(organizationId);
        Change change = decide.apply(hub, occupancyOf(hubId), others, f, margin.get());
        CapacityDecision decision =
                new CapacityDecision(
                        change.outcome(),
                        others + CapacityRule.effective(change.physical(), change.rule()),
                        f);
        if (decision.accepted()) {
            hubs.updateCapacities(hubId, change.physical(), change.rule());
        }
        return decision;
    }

    private long occupancyOf(UUID hubId) {
        return occupancy.vehiclesAt(List.of(hubId)).getOrDefault(hubId, 0);
    }

    /**
     * Organization-level checks lock the organization row (row-level security since V16 guards it
     * too) and count vehicles under the caller's scope: a client scope may only act on its own
     * organization, or the counts would be incomplete. Outside the scope is "not found".
     */
    private Optional<BigDecimal> lockOrganization(UUID organizationId) {
        TenantContext.Scope scope = requireScope();
        if (!scope.allOrganizations() && !scope.organizationId().equals(organizationId)) {
            return Optional.empty();
        }
        return hubs.lockOrganizationMargin(organizationId);
    }

    private static TenantContext.Scope requireScope() {
        TenantContext.Scope scope = TenantContext.current();
        if (scope == null) {
            // Without a scope row-level security hides every hub and vehicle, so the counts would
            // be 0: fail closed instead of deciding on them.
            throw new IllegalStateException("The capacity check needs the caller's tenant scope");
        }
        return scope;
    }

    private static CapacityDecision notFound() {
        return new CapacityDecision(Outcome.HUB_NOT_FOUND, 0, 0);
    }
}
