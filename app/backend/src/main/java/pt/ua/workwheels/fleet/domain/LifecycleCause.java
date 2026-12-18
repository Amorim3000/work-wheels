package pt.ua.workwheels.fleet.domain;

/**
 * Why a history entry exists. REGISTER and BASELINE are initial entries; ALLOCATED (written inside
 * WW-13's allocation, not built yet) and DEALLOCATED record an organization change, not a change of
 * state or flag.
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
    MAINTENANCE_RELEASED
}
