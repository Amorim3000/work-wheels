package pt.ua.workwheels.maintenance.adapter.web;

import java.time.Instant;
import java.util.UUID;
import pt.ua.workwheels.maintenance.application.FaultReportResult;

/**
 * What the employee sees after reporting (WW-32 AC1): the ticket reference and the vehicle
 * identifier. {@code outcome} is CREATED, EXISTING (the same fault was already reported, AC5) or
 * ESCALATED (that ticket was made stricter, D8). Priority, deadline and assignee are operator
 * information and are not returned.
 */
record FaultReportResponse(
        UUID ticketId,
        String vehicleIdentifier,
        String faultCategory,
        boolean blocking,
        String status,
        Instant reportedAt,
        String outcome) {
    static FaultReportResponse of(FaultReportResult result) {
        String outcome =
                result.created() ? "CREATED" : result.escalated() ? "ESCALATED" : "EXISTING";
        return new FaultReportResponse(
                result.ticket().id(),
                result.vehicleIdentifier(),
                result.ticket().faultCategory(),
                result.ticket().blocking(),
                result.ticket().status().name(),
                result.ticket().createdAt(),
                outcome);
    }
}
