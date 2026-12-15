package pt.ua.workwheels.reporting.domain;

import java.util.UUID;

/** What the dashboard counts about one vehicle; {@code organizationId} is null when unallocated. */
public record VehicleFacts(String type, String state, boolean active, UUID organizationId) {}
