package pt.ua.workwheels.maintenance.adapter.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * JPA mapping of ticket_event (WW-35): append-only, one row per ticket version. Public so tests can
 * read and try to change rows directly.
 */
@Entity
@Table(name = "ticket_event")
public class TicketEventEntity {
    @Id private UUID id;

    @Column(name = "ticket_id")
    private UUID ticketId;

    @Column(name = "ticket_version")
    private long ticketVersion;

    @Column(name = "event_type")
    private String eventType;

    @Column(name = "from_status")
    private String fromStatus;

    @Column(name = "to_status")
    private String toStatus;

    @Column(name = "actor_subject")
    private String actorSubject;

    @Column(name = "occurred_at")
    private Instant occurredAt;

    @Column(name = "assignee_subject")
    private String assigneeSubject;

    private String priority;
    private Boolean blocking;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getTicketId() {
        return ticketId;
    }

    public void setTicketId(UUID ticketId) {
        this.ticketId = ticketId;
    }

    public long getTicketVersion() {
        return ticketVersion;
    }

    public void setTicketVersion(long ticketVersion) {
        this.ticketVersion = ticketVersion;
    }

    public String getEventType() {
        return eventType;
    }

    public void setEventType(String eventType) {
        this.eventType = eventType;
    }

    public String getFromStatus() {
        return fromStatus;
    }

    public void setFromStatus(String fromStatus) {
        this.fromStatus = fromStatus;
    }

    public String getToStatus() {
        return toStatus;
    }

    public void setToStatus(String toStatus) {
        this.toStatus = toStatus;
    }

    public String getActorSubject() {
        return actorSubject;
    }

    public void setActorSubject(String actorSubject) {
        this.actorSubject = actorSubject;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public void setOccurredAt(Instant occurredAt) {
        this.occurredAt = occurredAt;
    }

    public String getAssigneeSubject() {
        return assigneeSubject;
    }

    public void setAssigneeSubject(String assigneeSubject) {
        this.assigneeSubject = assigneeSubject;
    }

    public String getPriority() {
        return priority;
    }

    public void setPriority(String priority) {
        this.priority = priority;
    }

    public Boolean getBlocking() {
        return blocking;
    }

    public void setBlocking(Boolean blocking) {
        this.blocking = blocking;
    }
}
