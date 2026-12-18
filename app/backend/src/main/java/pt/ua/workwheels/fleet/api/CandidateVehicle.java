package pt.ua.workwheels.fleet.api;

import java.util.UUID;

/**
 * Caller-scoped vehicle projection for availability search and booking assignment (A1/A8);
 * intentionally contains no persistence types.
 *
 * @see HubVehicles
 */
public record CandidateVehicle(
        UUID id,
        String identifier,
        String type,
        String state,
        boolean active,
        UUID organizationId,
        UUID currentHubId,
        boolean relocating,
        long version) {}
