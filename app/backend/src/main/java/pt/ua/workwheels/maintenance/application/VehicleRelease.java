package pt.ua.workwheels.maintenance.application;

/** WW-35 (BR18): what resolving a ticket did to its vehicle, and why. */
public enum VehicleRelease {
    /** The vehicle left MAINTENANCE and is AVAILABLE (still inactive if it was inactive). */
    RELEASED,
    /** Another unresolved blocking ticket keeps the vehicle in maintenance. */
    KEPT_BY_TICKET,
    /** The vehicle reports a blocking fault (or an unlisted code, D-12), so it stays. */
    KEPT_BY_FAULT,
    /**
     * Telemetry reported a fault of this maintenance, and no fresh reading (BR5) has shown it gone
     * yet (W35-D6). The vehicle stays; the fleet manager releases it once it reports (W35-D10).
     */
    KEPT_AWAITING_READING,
    /** Nothing to release: the vehicle is not in MAINTENANCE (retired, in use, available...). */
    NOT_IN_MAINTENANCE,
    /** A cosmetic ticket never blocked the vehicle, so resolving it does not release it. */
    NOT_BLOCKING,
    /**
     * The resolution is saved, but what happened to the vehicle afterwards could not be confirmed
     * (the post-commit fault check, putting the vehicle back, or reading it failed). Someone should
     * check the vehicle's state (review finding M2).
     */
    RELEASE_UNCERTAIN
}
