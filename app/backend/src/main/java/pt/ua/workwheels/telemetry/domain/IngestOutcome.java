package pt.ua.workwheels.telemetry.domain;

/**
 * Result of one message; the lower-case name is the {@code result} tag of the {@code
 * telemetry.messages} counter.
 */
public enum IngestOutcome {
    APPLIED,
    DUPLICATE,
    STALE,
    INVALID,
    UNKNOWN_VEHICLE,
    FUTURE,
    ERROR;

    public String tag() {
        return name().toLowerCase();
    }
}
