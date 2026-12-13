package pt.ua.workwheels.fleet.api;

import java.util.Optional;
import java.util.UUID;

/**
 * What fleet says about a requested relocation of an existing vehicle between two existing hubs
 * (WW-33): its organization and, when it cannot be relocated now, why.
 */
public record RelocationAssessment(UUID organizationId, Optional<RelocationOutcome> refusal) {}
