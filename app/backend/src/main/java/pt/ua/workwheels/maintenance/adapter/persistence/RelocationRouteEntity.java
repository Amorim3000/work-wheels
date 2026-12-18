package pt.ua.workwheels.maintenance.adapter.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

/** JPA mapping of relocation_route (WW-33). */
@Entity
@Table(name = "relocation_route")
public class RelocationRouteEntity {
    @Id
    @Column(name = "ticket_id")
    private UUID ticketId;

    @Column(name = "organization_id")
    private UUID organizationId;

    @Column(name = "origin_hub_id")
    private UUID originHubId;

    @Column(name = "destination_hub_id")
    private UUID destinationHubId;

    public UUID getTicketId() {
        return ticketId;
    }

    public void setTicketId(UUID ticketId) {
        this.ticketId = ticketId;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public void setOrganizationId(UUID organizationId) {
        this.organizationId = organizationId;
    }

    public UUID getOriginHubId() {
        return originHubId;
    }

    public void setOriginHubId(UUID originHubId) {
        this.originHubId = originHubId;
    }

    public UUID getDestinationHubId() {
        return destinationHubId;
    }

    public void setDestinationHubId(UUID destinationHubId) {
        this.destinationHubId = destinationHubId;
    }
}
