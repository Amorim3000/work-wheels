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
        Instant fullHubExtensionAt,
        boolean wasOverdue,
        Instant overtimeStoppedAt) {

    /**
     * WW-118 (PO Q-01, 19 Dec): the instant of the full-hub extension, not a boolean, so an
     * extension granted after the overdue threshold does not raise the frozen charge (R-2). {@code
     * overtimeStoppedAt} is the fault-stop instant {@code S} of R-4, or null.
     */
    public boolean fullHubExtensionGranted() {
        return fullHubExtensionAt != null;
    }
}
