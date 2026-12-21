package pt.ua.workwheels.maintenance.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A maintenance ticket. Immutable: every change returns a new value. {@code organizationId} is
 * copied from the vehicle (null for an unallocated vehicle) and drives row-level security.
 */
public record Ticket(
        UUID id,
        UUID vehicleId,
        UUID organizationId,
        TicketKind kind,
        Priority priority,
        boolean blocking,
        String faultCategory,
        String description,
        TicketStatus status,
        String assigneeSubject,
        Instant createdAt,
        Instant deadline,
        String createdBy,
        long version) {
    static final int MAX_DESCRIPTION = 2000;

    /** Opens a ticket; every invalid field is reported together. */
    public static Ticket open(
            UUID vehicleId,
            UUID organizationId,
            String kind,
            String priority,
            boolean blocking,
            String faultCategory,
            String description,
            String createdBy,
            Instant now,
            SlaPolicy sla) {
        List<FieldError> errors = new ArrayList<>();
        TicketKind parsedKind = parse(TicketKind.class, kind, "kind", errors);
        Priority parsedPriority = parse(Priority.class, priority, "priority", errors);
        if (faultCategory == null || faultCategory.isBlank()) {
            errors.add(new FieldError("faultCategory", "must not be blank"));
        }
        if (description == null || description.isBlank()) {
            errors.add(new FieldError("description", "must not be blank"));
        } else if (description.strip().length() > MAX_DESCRIPTION) {
            errors.add(
                    new FieldError(
                            "description", "must be at most " + MAX_DESCRIPTION + " characters"));
        }
        if (!errors.isEmpty()) {
            throw new TicketValidationException(errors);
        }
        return new Ticket(
                UUID.randomUUID(),
                vehicleId,
                organizationId,
                parsedKind,
                parsedPriority,
                blocking,
                faultCategory.strip(),
                description.strip(),
                TicketStatus.OPEN,
                null,
                now,
                sla.deadline(parsedPriority, now),
                createdBy,
                0L);
    }

    /**
     * Assigns (or reassigns, D5) the ticket. Repeating the same assignee changes nothing. A ticket
     * in progress or resolved cannot be assigned.
     */
    public Ticket assignTo(String technician) {
        if (technician == null || technician.isBlank()) {
            throw new TicketValidationException(
                    List.of(new FieldError("technician", "must not be blank")));
        }
        if (status == TicketStatus.IN_PROGRESS || status == TicketStatus.RESOLVED) {
            throw new TicketNotAssignableException();
        }
        if (status == TicketStatus.ASSIGNED && technician.equals(assigneeSubject)) {
            return this;
        }
        return new Ticket(
                id,
                vehicleId,
                organizationId,
                kind,
                priority,
                blocking,
                faultCategory,
                description,
                TicketStatus.ASSIGNED,
                technician,
                createdAt,
                deadline,
                createdBy,
                version);
    }

    /**
     * Decision D8: a repeated request for the same vehicle and fault category never creates a
     * second ticket, but it may make the existing one stricter. The priority becomes the more
     * urgent of the two and the blocking flag the stronger; nothing is ever lowered. A raised
     * priority takes the new priority's window counted from {@code now}, but the deadline never
     * moves later. Status, assignee and version are kept. Returns this ticket when the request is
     * not stricter.
     */
    public Ticket escalate(
            Priority askedPriority, boolean askedBlocking, Instant now, SlaPolicy sla) {
        Priority newPriority = askedPriority.compareTo(priority) < 0 ? askedPriority : priority;
        boolean newBlocking = blocking || askedBlocking;
        if (newPriority == priority && newBlocking == blocking) {
            return this;
        }
        Instant newDeadline = deadline;
        if (newPriority != priority) {
            Instant fromNow = sla.deadline(newPriority, now);
            newDeadline = fromNow.isBefore(deadline) ? fromNow : deadline;
        }
        return new Ticket(
                id,
                vehicleId,
                organizationId,
                kind,
                newPriority,
                newBlocking,
                faultCategory,
                description,
                status,
                assigneeSubject,
                createdAt,
                newDeadline,
                createdBy,
                version);
    }

    /** True when {@code subject} is the ticket's assignee; anything else is not theirs. */
    public boolean isAssignedTo(String subject) {
        return subject != null && subject.equals(assigneeSubject);
    }

    /**
     * WW-35 AC1: the assignee starts work on an assigned ticket. Someone else's ticket is "not
     * found" (W35-D11); any other status is an invalid transition.
     */
    public TicketTransition startWork(String actor, Instant at) {
        requireAssignee(actor);
        if (status != TicketStatus.ASSIGNED) {
            throw new TicketTransitionException(status, TicketStatus.IN_PROGRESS);
        }
        return moveTo(TicketStatus.IN_PROGRESS, TicketEventType.IN_PROGRESS, actor, at);
    }

    /**
     * WW-35 AC2: the assignee resolves a ticket in progress. ASSIGNED, IN_PROGRESS, RESOLVED is
     * mandatory (W35-D3, decided by the PO on PR #106, 2026-12-09): an assigned ticket cannot be
     * resolved without starting work. Someone else's ticket is "not found"; any other status is an
     * invalid transition. A resolved ticket is never reopened.
     */
    public TicketTransition resolve(String actor, Instant at) {
        requireAssignee(actor);
        if (status != TicketStatus.IN_PROGRESS) {
            throw new TicketTransitionException(status, TicketStatus.RESOLVED);
        }
        return moveTo(TicketStatus.RESOLVED, TicketEventType.RESOLVED, actor, at);
    }

    /**
     * WW-118 Q-03: the user returned the overdue trip's vehicle, so its RECOVERY ticket has nothing
     * left to recover. Only an unresolved RECOVERY ticket; the history names who returned it.
     */
    public TicketTransition closeOnReturn(String returnedBy, Instant at) {
        if (kind != TicketKind.RECOVERY || !isUnresolved()) {
            throw new TicketTransitionException(status, TicketStatus.RESOLVED);
        }
        return moveTo(TicketStatus.RESOLVED, TicketEventType.RESOLVED, returnedBy, at);
    }

    private void requireAssignee(String actor) {
        if (!isAssignedTo(actor)) {
            throw new TicketNotFoundException();
        }
    }

    private TicketTransition moveTo(
            TicketStatus target, TicketEventType type, String actor, Instant at) {
        Ticket next =
                new Ticket(
                        id,
                        vehicleId,
                        organizationId,
                        kind,
                        priority,
                        blocking,
                        faultCategory,
                        description,
                        target,
                        assigneeSubject,
                        createdAt,
                        deadline,
                        createdBy,
                        version);
        return new TicketTransition(next, new TicketChange(type, status, actor, at));
    }

    public boolean isUnresolved() {
        return status != TicketStatus.RESOLVED;
    }

    public boolean isUnresolvedBlocking() {
        return blocking && isUnresolved();
    }

    private static <E extends Enum<E>> E parse(
            Class<E> type, String value, String field, List<FieldError> errors) {
        if (value != null) {
            for (E candidate : type.getEnumConstants()) {
                if (candidate.name().equals(value)) {
                    return candidate;
                }
            }
        }
        errors.add(new FieldError(field, "must be one of " + List.of(type.getEnumConstants())));
        return null;
    }
}
