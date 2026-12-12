package pt.ua.workwheels.maintenance.application;

import java.util.UUID;

/** Raw input of the open-ticket use case; the domain validates it. */
public record OpenTicketCommand(
        UUID vehicleId,
        String kind,
        String priority,
        boolean blocking,
        String faultCategory,
        String description,
        String createdBy) {}
