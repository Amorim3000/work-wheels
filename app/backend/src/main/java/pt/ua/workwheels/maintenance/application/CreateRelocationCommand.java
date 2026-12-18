package pt.ua.workwheels.maintenance.application;

import java.util.UUID;

public record CreateRelocationCommand(
        UUID vehicleId,
        UUID originHubId,
        UUID destinationHubId,
        String priority,
        String description,
        String createdBy) {}
