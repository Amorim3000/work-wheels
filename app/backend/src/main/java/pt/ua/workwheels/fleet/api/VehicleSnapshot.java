package pt.ua.workwheels.fleet.api;

import java.util.UUID;

/**
 * What other modules may know about a vehicle: identity, state name, active flag and owning
 * organization (null when unallocated).
 */
public record VehicleSnapshot(
        UUID id, String identifier, String state, boolean active, UUID organizationId) {}
