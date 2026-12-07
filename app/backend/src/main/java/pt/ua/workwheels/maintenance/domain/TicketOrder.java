package pt.ua.workwheels.maintenance.domain;

import java.util.Comparator;

/** The order of a technician's work list (BR16): total, so it never depends on storage order. */
public final class TicketOrder {
    private TicketOrder() {}

    /** Priority (P1 first), earlier deadline, earlier creation, then id as the last tie-break. */
    public static Comparator<Ticket> forTechnician() {
        return Comparator.comparing(Ticket::priority)
                .thenComparing(Ticket::deadline)
                .thenComparing(Ticket::createdAt)
                .thenComparing(Ticket::id);
    }
}
