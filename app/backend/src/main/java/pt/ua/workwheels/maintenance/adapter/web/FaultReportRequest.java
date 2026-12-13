package pt.ua.workwheels.maintenance.adapter.web;

/** Everything is nullable so a missing field is a validation error, not a parse error. */
record FaultReportRequest(String vehicleIdentifier, String faultCategory, String note) {}
