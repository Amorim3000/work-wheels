package pt.ua.workwheels.booking.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Employee-visible trip facts; starting attempts and provider data never appear here. */
public record TripView(
        UUID id,
        UUID bookingId,
        String status,
        String vehicleIdentifier,
        boolean vehicleSwapped,
        UUID startHubId,
        Instant actualStart,
        Instant plannedEnd,
        Instant returnBy,
        Instant actualEnd,
        UUID endHubId,
        List<Warning> warnings) {
    public record Warning(String code, Instant at, Instant returnBy) {}
}
