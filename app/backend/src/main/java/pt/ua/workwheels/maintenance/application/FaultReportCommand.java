package pt.ua.workwheels.maintenance.application;

/** An employee's fault report as received; {@link FaultReportService} validates it. */
public record FaultReportCommand(
        String vehicleIdentifier, String faultCategory, String note, String reporter) {}
