package pt.ua.workwheels.reporting.domain;

/** How a department stands against its effective quota (WW-24 FR-005, labels pending PO-24-4). */
public enum QuotaState {
    BELOW,
    FULL,
    OVER,
    NO_CAPACITY
}
