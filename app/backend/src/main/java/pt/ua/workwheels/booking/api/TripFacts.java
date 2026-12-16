package pt.ua.workwheels.booking.api;

import java.time.Instant;
import java.util.UUID;

/** Module-safe trip snapshot published to other domains. */
public record TripFacts(
        UUID id,
        UUID organizationId,
        UUID bookingId,
        String subject,
        UUID departmentId,
        UUID vehicleId,
        String status,
        Instant actualStart,
        Instant plannedEnd,
        UUID startHubId,
        Instant actualEnd,
        UUID endHubId,
        Instant fullHubExtensionAt) {}
