package pt.ua.workwheels.maintenance.adapter.web;

import java.time.Instant;
import java.util.UUID;
import pt.ua.workwheels.maintenance.application.TicketView;
import pt.ua.workwheels.maintenance.domain.Ticket;

/**
 * {@code timeLeftSeconds}, {@code nearDeadline} and {@code vehicleIdentifier} are filled for the
 * operator list; they are null in the answers to open and assign. {@code outcome} is set only in
 * the answer to open.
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
        String outcome) {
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
                outcome);
    }

    static TicketResponse of(Ticket t) {
        return new TicketResponse(
                t.id(),
                t.vehicleId(),
                null,
                t.kind().name(),
                t.priority().name(),
                t.blocking(),
                t.faultCategory(),
                t.description(),
                t.status().name(),
                t.assigneeSubject(),
                t.createdAt(),
                t.deadline(),
                null,
                null,
                t.version(),
                null);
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
                null);
    }
}
