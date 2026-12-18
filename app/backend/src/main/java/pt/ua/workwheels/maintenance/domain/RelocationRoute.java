package pt.ua.workwheels.maintenance.domain;

import java.util.UUID;

/**
 * WW-33: where a relocation ticket moves its vehicle. Immutable. {@code organizationId} is the
 * vehicle's organization when the ticket was opened.
 */
public record RelocationRoute(
        UUID ticketId, UUID organizationId, UUID originHubId, UUID destinationHubId) {
    public RelocationRoute {
        if (originHubId.equals(destinationHubId)) {
            throw new IllegalArgumentException("origin and destination must differ");
        }
    }

    public boolean sameAs(UUID origin, UUID destination) {
        return originHubId.equals(origin) && destinationHubId.equals(destination);
    }
}
