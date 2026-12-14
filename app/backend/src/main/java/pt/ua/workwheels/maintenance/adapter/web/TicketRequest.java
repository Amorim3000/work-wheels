package pt.ua.workwheels.maintenance.adapter.web;

import java.util.UUID;

/**
 * Everything is nullable so a missing field is reported as a validation error, not a parse error.
 */
record TicketRequest(
        UUID vehicleId,
        String kind,
        String priority,
        Boolean blocking,
        String faultCategory,
        String description) {}
