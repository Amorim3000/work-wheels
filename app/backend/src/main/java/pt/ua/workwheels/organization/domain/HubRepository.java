package pt.ua.workwheels.organization.domain;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Hub persistence port. Every read is filtered by row-level security on {@code hub} with the
 * caller's tenant scope (ADR 0016): a hub outside it is simply absent.
 */
public interface HubRepository {
    Optional<Hub> find(UUID id);

    /** {@code SELECT … FOR UPDATE}: the hub row lock of the XD-17 order. */
    Optional<Hub> lock(UUID id);

    /** Ordered by name, then id. A null organization means every hub visible in the scope. */
    List<Hub> list(UUID organizationIdOrNull);

    /** Sum of effective capacities of the organization's hubs (C), as a long. */
    long sumEffectiveCapacity(UUID organizationId);

    /**
     * {@code SELECT … FOR UPDATE} on the organization row (XD-17), returning its margin A. Empty
     * when the organization does not exist.
     */
    Optional<BigDecimal> lockOrganizationMargin(UUID organizationId);

    /** {@code CLIENT} or {@code OPERATOR}; empty when the organization does not exist. */
    Optional<String> organizationKind(UUID organizationId);

    boolean nameTaken(UUID organizationId, String name);

    /**
     * @throws HubNameTakenException when the unique name index refuses the row
     */
    void insert(Hub hub);

    /** Writes both capacities and increments the version. */
    void updateCapacities(UUID hubId, int physicalCapacity, Integer ruleCapacity);
}
