package pt.ua.workwheels.reporting.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * One lifecycle entry of a vehicle as WW-90 needs it (WW-91 C3, translated by the application).
 * {@code mine} says whether the vehicle is the caller organization's from {@code at} on: false for
 * the entry that removes it from the organization.
 */
public record StateChange(
        UUID vehicleId,
        long version,
        Instant at,
        String fromState,
        String toState,
        boolean active,
        boolean mine) {}
