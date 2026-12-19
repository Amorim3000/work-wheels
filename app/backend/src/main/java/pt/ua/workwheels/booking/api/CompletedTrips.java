package pt.ua.workwheels.booking.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface CompletedTrips {
    record Fact(UUID tripId, UUID departmentId, Instant actualStart, Instant actualEnd) {}

    List<Fact> between(UUID organizationId, Instant from, Instant to);
}
