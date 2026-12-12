package pt.ua.workwheels.fleet.api;

import java.util.UUID;

/**
 * What a dashboard needs to count a vehicle: type, lifecycle state, active flag (independent of the
 * state, ADR 0013) and owning organization (null when unallocated).
 */
public record InventoryVehicle(
        UUID id, String type, String state, boolean active, UUID organizationId) {}
