package pt.ua.workwheels.fleet.api;

import java.util.UUID;

/** Fresh fleet facts needed by booking assignment; intentionally contains no persistence types. */
public record CandidateVehicle(
        UUID id,
        String identifier,
        String type,
        String state,
        boolean active,
        UUID organizationId,
        UUID currentHubId,
        boolean relocating,
        Long version) {}
