package pt.ua.workwheels.booking.api;

import java.time.Instant;
import java.util.UUID;

public record OverdueCandidate(
        UUID tripId,
        UUID organizationId,
        Instant plannedEnd,
        int bookedDuration,
        Instant fullHubExtensionGrantedAt) {}
