package pt.ua.workwheels.billing.api;

/** Recorded state of a trip's deposit hold; {@code NONE} when no hold was ever recorded. */
public enum HoldStatus {
    NONE,
    PENDING,
    SUCCEEDED,
    FAILED,
    CLOSED
}
