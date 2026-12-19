package pt.ua.workwheels.billing.api;

import java.time.Instant;
import java.util.UUID;

public record TripEndFacts(
        UUID tripId,
        UUID organizationId,
        UUID departmentId,
        Instant plannedEnd,
        Instant actualEnd,
        int bookedDuration,
        boolean fullHubExtensionGranted,
        boolean wasOverdue) {}
