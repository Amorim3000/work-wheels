package pt.ua.workwheels.fleet.api;

import java.util.UUID;

/**
 * Why maintenance moves a vehicle, recorded by fleet in its history in the same transaction
 * (FR-010), stamped with the time of the write. {@code actorSubject} is the person who caused it,
 * or null for the system.
 */
public record MaintenanceChange(UUID ticketId, String actorSubject) {}
