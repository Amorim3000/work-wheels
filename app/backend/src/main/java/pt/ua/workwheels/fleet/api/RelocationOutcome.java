package pt.ua.workwheels.fleet.api;

/**
 * Outcome of a relocation operation on a vehicle (WW-33, contracts/fleet-relocation-port.md).
 * Anything but {@code ACCEPTED} means that nothing was changed.
 */
public enum RelocationOutcome {
    ACCEPTED,
    VEHICLE_NOT_FOUND,
    HUB_NOT_FOUND,
    VEHICLE_IN_TRIP,
    VEHICLE_NOT_RELOCATABLE,
    HUB_NOT_IN_VEHICLE_ORGANIZATION,
    ORIGIN_MISMATCH,
    HUB_FULL
}
