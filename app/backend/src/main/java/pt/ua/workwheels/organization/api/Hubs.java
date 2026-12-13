package pt.ua.workwheels.organization.api;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Hub query published by WW-105 for WW-13, WW-23, WW-29, WW-30, WW-33 and WW-88
 * (contracts/organization-api-hubs.md). Runs in the caller's tenant scope (row-level security on
 * {@code hub}); joins the caller's transaction or opens a read-only one.
 */
public interface Hubs {
    /**
     * Hubs visible in the caller's scope, ordered by name then id. {@code organizationIdOrNull}
     * narrows the result to one organization; it never widens the caller's scope.
     */
    List<HubView> list(UUID organizationIdOrNull);

    /** Empty when the hub does not exist or is outside the caller's scope (indistinguishable). */
    Optional<HubView> find(UUID hubId);
}
