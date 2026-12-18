package pt.ua.workwheels.fleet.domain;

/**
 * Why a history entry exists. REGISTER and BASELINE are initial entries; ALLOCATED (WW-13's
 * allocation) and DEALLOCATED record an organization change, not a change of state or flag.
 */
public enum LifecycleCause {
    REGISTER,
    BASELINE,
    ACTIVATE,
    DEACTIVATE,
    RETIRE,
    DEALLOCATED,
    ALLOCATED,
    BLOCKING_FAULT,
    MAINTENANCE_RELEASED,
    BOOKING_WINDOW_OPENED,
    BOOKING_RELEASED,
    TRIP_STARTED,
    TRIP_ENDED
}
