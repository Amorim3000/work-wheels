package pt.ua.workwheels.maintenance.adapter.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/** JPA mapping of maintenance_ticket. Public so tests can seed rows through the repository. */
@Entity
@Table(name = "maintenance_ticket")
public class TicketEntity {
    @Id private UUID id;

    @Column(name = "vehicle_id")
    private UUID vehicleId;

    @Column(name = "organization_id")
    private UUID organizationId;

    private String kind;
    private String priority;
    private boolean blocking;

    @Column(name = "fault_category")
    private String faultCategory;

    private String description;
    private String status;

    @Column(name = "assignee_subject")
    private String assigneeSubject;

    @Column(name = "created_at")
    private Instant createdAt;

    private Instant deadline;

    @Column(name = "created_by")
    private String createdBy;

    @Version private Long version;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getVehicleId() {
        return vehicleId;
    }

    public void setVehicleId(UUID vehicleId) {
        this.vehicleId = vehicleId;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public void setOrganizationId(UUID organizationId) {
        this.organizationId = organizationId;
    }

    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    public String getPriority() {
        return priority;
    }

    public void setPriority(String priority) {
        this.priority = priority;
    }

    public boolean isBlocking() {
        return blocking;
    }

    public void setBlocking(boolean blocking) {
        this.blocking = blocking;
    }

    public String getFaultCategory() {
        return faultCategory;
    }

    public void setFaultCategory(String faultCategory) {
        this.faultCategory = faultCategory;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getAssigneeSubject() {
        return assigneeSubject;
    }

    public void setAssigneeSubject(String assigneeSubject) {
        this.assigneeSubject = assigneeSubject;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getDeadline() {
        return deadline;
    }

    public void setDeadline(Instant deadline) {
        this.deadline = deadline;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(String createdBy) {
        this.createdBy = createdBy;
    }

    public Long getVersion() {
        return version;
    }
}
