package pt.ua.workwheels.maintenance.adapter.web;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import pt.ua.workwheels.maintenance.domain.TicketEvent;
import pt.ua.workwheels.organization.api.PersonDirectory;

/**
 * One history row (WW-35 AC5). {@code actorName} and {@code assigneeName} come from the person
 * directory and are null when the name is unknown; the screen then shows the subject (W35-D9).
 */
record TicketEventResponse(
        long version,
        String type,
        String fromStatus,
        String toStatus,
        Instant occurredAt,
        String actor,
        String actorName,
        String assignee,
        String assigneeName,
        String priority,
        Boolean blocking) {

    static List<TicketEventResponse> of(List<TicketEvent> events, PersonDirectory people) {
        Map<String, String> names = names(events, people);
        return events.stream().map(e -> of(e, names)).toList();
    }

    static TicketEventResponse of(TicketEvent e, Map<String, String> names) {
        return new TicketEventResponse(
                e.ticketVersion(),
                e.type().name(),
                e.fromStatus() == null ? null : e.fromStatus().name(),
                e.toStatus().name(),
                e.occurredAt(),
                e.actor(),
                names.get(e.actor()),
                e.assigneeSubject(),
                e.assigneeSubject() == null ? null : names.get(e.assigneeSubject()),
                e.priority() == null ? null : e.priority().name(),
                e.blocking());
    }

    static Map<String, String> names(Collection<TicketEvent> events, PersonDirectory people) {
        List<String> subjects =
                events.stream()
                        .flatMap(e -> Stream.of(e.actor(), e.assigneeSubject()))
                        .filter(Objects::nonNull)
                        .distinct()
                        .toList();
        return subjects.isEmpty() ? Map.of() : people.displayNames(subjects);
    }
}
