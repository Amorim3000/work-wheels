package pt.ua.workwheels.maintenance.application;

/** WW-35 (BR18): what resolving a ticket did to its vehicle, and why. */
public enum VehicleRelease {
    /** The vehicle left MAINTENANCE and is AVAILABLE (still inactive if it was inactive). */
    RELEASED,
    /** Another unresolved blocking ticket keeps the vehicle in maintenance. */
    KEPT_BY_TICKET,
    /** The vehicle reports a blocking fault (or an unlisted code, D-12), so it stays. */
    KEPT_BY_FAULT,
    /** Nothing to release: the vehicle is not in MAINTENANCE (retired, in use, available...). */
    NOT_IN_MAINTENANCE,
    /** A cosmetic ticket never blocked the vehicle, so resolving it does not release it. */
    NOT_BLOCKING
}
