package pt.ua.workwheels.maintenance.adapter.web;

import java.time.Instant;
import java.util.UUID;
import pt.ua.workwheels.maintenance.application.TicketView;
import pt.ua.workwheels.maintenance.domain.Ticket;

/**
 * A ticket as the operator sees it. Every answer (list, open, assign, status change) is built from
 * a {@link TicketView}, so {@code vehicleIdentifier}, {@code timeLeftSeconds} and {@code
 * nearDeadline} are always filled (WW-240); {@code vehicleIdentifier} is null only if the vehicle
 * no longer exists. {@code outcome} is set only in the answer to open. {@code tripId} is the
 * overdue trip of a RECOVERY ticket opened by the overdue job (WW-118), null otherwise.
 */
record TicketResponse(
        UUID id,
        UUID vehicleId,
        String vehicleIdentifier,
        String kind,
        String priority,
        boolean blocking,
        String faultCategory,
        String description,
        String status,
        String assignee,
        Instant createdAt,
        Instant deadline,
        Long timeLeftSeconds,
        Boolean nearDeadline,
        long version,
        String outcome,
        UUID tripId) {
    TicketResponse withOutcome(String outcome) {
        return new TicketResponse(
                id,
                vehicleId,
                vehicleIdentifier,
                kind,
                priority,
                blocking,
                faultCategory,
                description,
                status,
                assignee,
                createdAt,
                deadline,
                timeLeftSeconds,
                nearDeadline,
                version,
                outcome,
                tripId);
    }

    static TicketResponse of(TicketView view) {
        Ticket t = view.ticket();
        return new TicketResponse(
                t.id(),
                t.vehicleId(),
                view.vehicleIdentifier(),
                t.kind().name(),
                t.priority().name(),
                t.blocking(),
                t.faultCategory(),
                t.description(),
                t.status().name(),
                t.assigneeSubject(),
                t.createdAt(),
                t.deadline(),
                view.timeLeft().toSeconds(),
                view.nearDeadline(),
                t.version(),
                null,
                view.tripId());
    }
}
