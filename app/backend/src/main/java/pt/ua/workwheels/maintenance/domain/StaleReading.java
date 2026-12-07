package pt.ua.workwheels.maintenance.domain;

/**
 * WW-34 decision D4 (BR5): what the technician sees when the latest telemetry is older than the
 * staleness limit. Setting: {@code work-wheels.maintenance.stale-reading}. The default is {@link
 * #SHOW_FLAGGED}; {@link #UNKNOWN} is the stricter reading of the baseline wording "stale telemetry
 * is shown as unknown". Both are tested by {@code TechnicianTicketServiceTest}.
 */
public enum StaleReading {
    /** The last value is shown, flagged stale, with its age. */
    SHOW_FLAGGED,
    /** The battery and the location are shown as unknown; only the fault codes are kept. */
    UNKNOWN
}
