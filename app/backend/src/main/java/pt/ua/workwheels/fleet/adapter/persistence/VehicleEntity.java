package pt.ua.workwheels.fleet.adapter.persistence;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * JPA mapping of the vehicle table. Public so tests can allocate or change state through the
 * repository.
 */
@Entity
@Table(name = "vehicle")
public class VehicleEntity {
    @Id private UUID id;
    private String identifier;
    private String type;
    private String state;
    private boolean active;

    @Column(name = "organization_id")
    private UUID organizationId;

    /** WW-105 (D-05): null in a trip, in relocation transit or at the operator's location. */
    @Column(name = "current_hub_id")
    private UUID currentHubId;

    /** WW-33: set while the vehicle is in transit to that hub. */
    @Column(name = "relocating_to_hub_id")
    private UUID relocatingToHubId;

    @Version private Long version;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "vehicle_attribute", joinColumns = @JoinColumn(name = "vehicle_id"))
    @MapKeyColumn(name = "attribute_name")
    @Column(name = "attribute_value")
    private Map<String, String> attributes = new HashMap<>();

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public String getIdentifier() {
        return identifier;
    }

    public void setIdentifier(String identifier) {
        this.identifier = identifier;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getState() {
        return state;
    }

    public void setState(String state) {
        this.state = state;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public void setOrganizationId(UUID organizationId) {
        this.organizationId = organizationId;
    }

    public UUID getCurrentHubId() {
        return currentHubId;
    }

    public void setCurrentHubId(UUID currentHubId) {
        this.currentHubId = currentHubId;
    }

    public UUID getRelocatingToHubId() {
        return relocatingToHubId;
    }

    public void setRelocatingToHubId(UUID relocatingToHubId) {
        this.relocatingToHubId = relocatingToHubId;
    }

    public Long getVersion() {
        return version;
    }

    public Map<String, String> getAttributes() {
        return attributes;
    }

    public void setAttributes(Map<String, String> attributes) {
        this.attributes = attributes;
    }
}
