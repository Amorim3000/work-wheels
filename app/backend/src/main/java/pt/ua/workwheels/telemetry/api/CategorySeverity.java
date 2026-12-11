package pt.ua.workwheels.telemetry.api;

/** A fault category key of the approved catalogue and whether it blocks the vehicle. */
public record CategorySeverity(String category, boolean blocking) {}
