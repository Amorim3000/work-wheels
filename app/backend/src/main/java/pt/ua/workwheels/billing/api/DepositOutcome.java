package pt.ua.workwheels.billing.api;

/**
 * WW-118 FR-006, FR-007: what happens to the deposit when the operator closes an overdue trip.
 * Exactly one per trip (SC-007).
 */
public enum DepositOutcome {
    /** A fault reported by the trip's user during the trip, confirmed by the operator (R-4). */
    RELEASE,
    /** An unreturned vehicle, or a fault the operator did not confirm (BR12). */
    CAPTURE
}
