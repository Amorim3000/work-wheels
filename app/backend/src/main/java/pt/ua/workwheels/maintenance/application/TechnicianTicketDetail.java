package pt.ua.workwheels.maintenance.application;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import pt.ua.workwheels.maintenance.domain.Ticket;

/**
 * What a technician needs on the way to the vehicle (US2). {@code battery} is null when the vehicle
 * never reported; a reading older than the staleness limit is returned flagged {@code stale}, with
 * its age, never as fresh (BR5). The hub carries the same freshness as the list ({@code
 * locationAge}, {@code locationStale}).
 */
public record TechnicianTicketDetail(
        Ticket ticket,
        String vehicleIdentifier,
        String hubId,
        Duration locationAge,
        boolean locationStale,
        List<Fault> faults,
        Battery battery,
        Duration timeLeft) {
    /** A fault code the vehicle reports, with the category and severity of the catalogue. */
    public record Fault(String code, String category, boolean blocking) {}

    public record Battery(int percent, Instant observedAt, Duration age, boolean stale) {}
}
