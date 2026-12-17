package pt.ua.workwheels.telemetry.api;

/** A fault code of the approved catalogue with its category key and severity. */
public record FaultCategory(String code, String category, boolean blocking) {}
