package pt.ua.workwheels.organization.application;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.organization.api.CapacityDecision;
import pt.ua.workwheels.organization.api.CapacityDecision.Outcome;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.application.HubQueryService.HubDetails;
import pt.ua.workwheels.organization.domain.Hub;
import pt.ua.workwheels.organization.domain.HubCapacityRefusedException;
import pt.ua.workwheels.organization.domain.HubNameTakenException;
import pt.ua.workwheels.organization.domain.HubNotFoundException;
import pt.ua.workwheels.organization.domain.HubRepository;

/**
 * Operator use cases of WW-105: register a hub and change its physical capacity. Each runs in one
 * transaction under the caller's scope and goes through {@link HubCapacityService} for BR11/BR23.
 * Refusals throw, so the transaction rolls back and nothing is stored.
 */
@Service
@Transactional
public class HubService {
    private final HubRepository hubs;
    private final HubCapacityService capacity;
    private final HubQueryService query;

    HubService(HubRepository hubs, HubCapacityService capacity, HubQueryService query) {
        this.hubs = hubs;
        this.capacity = capacity;
        this.query = query;
    }

    /** The hub after the change, and the decision that admitted it (for the margin warning). */
    public record Result(HubDetails hub, CapacityDecision decision) {}

    /**
     * Order of refusals: 422 for every invalid field together (an unknown or non-client
     * organization is a field error, Jira AC4), then 409 {@code HUB_NAME_TAKEN}, then 409 BR23.
     */
    public Result register(
            String organizationId,
            String name,
            String location,
            BigDecimal latitude,
            BigDecimal longitude,
            BigDecimal physicalCapacity) {
        UUID organization = parse(organizationId);
        String problem = organizationProblem(organizationId, organization);
        Hub hub =
                Hub.register(
                        organization,
                        problem,
                        name,
                        location,
                        latitude,
                        longitude,
                        physicalCapacity);
        // Locks the organization row: the name check and C below are read under it.
        CapacityDecision decision =
                capacity.admitHubRegistration(organization, hub.physicalCapacity());
        if (decision.outcome() == Outcome.HUB_NOT_FOUND) {
            // The organization exists (checked above) but is outside the caller's scope.
            throw new HubNotFoundException();
        }
        if (hubs.nameTaken(organization, hub.name())) {
            throw new HubNameTakenException();
        }
        if (!decision.accepted()) {
            throw new HubCapacityRefusedException(decision);
        }
        hubs.insert(hub);
        return new Result(query.details(java.util.List.of(hub)).get(0), decision);
    }

    /**
     * Order of refusals (hubs-rest-api.md): 422, 404, then 409 version conflict, below occupancy,
     * below rule, below fleet.
     */
    public Result changePhysicalCapacity(UUID hubId, BigDecimal physicalCapacity, Long version) {
        int newCapacity = Hub.validCapacityChange(physicalCapacity, version);
        CapacityDecision decision = capacity.changePhysicalCapacity(hubId, newCapacity, version);
        if (decision.outcome() == Outcome.HUB_NOT_FOUND) {
            throw new HubNotFoundException();
        }
        if (!decision.accepted()) {
            throw new HubCapacityRefusedException(decision);
        }
        return new Result(
                query.findDetails(hubId).orElseThrow(HubNotFoundException::new), decision);
    }

    private String organizationProblem(String raw, UUID organization) {
        if (raw == null || raw.isBlank()) {
            return "is required";
        }
        if (organization == null) {
            return "must be the id of an existing client organization";
        }
        // An organization outside the caller's scope looks exactly like an unknown id, before its
        // kind is read. Row-level security enforces it too (V16); this is the second layer.
        TenantContext.Scope scope = TenantContext.current();
        if (scope == null) {
            throw new IllegalStateException("Hub registration needs a tenant scope");
        }
        if (!scope.allOrganizations() && !organization.equals(scope.organizationId())) {
            return "must be the id of an existing client organization";
        }
        Optional<String> kind = hubs.organizationKind(organization);
        if (kind.isEmpty()) {
            return "must be the id of an existing client organization";
        }
        return "CLIENT".equals(kind.get()) ? null : "must be a client organization";
    }

    private static UUID parse(String raw) {
        try {
            return raw == null ? null : UUID.fromString(raw.strip());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
