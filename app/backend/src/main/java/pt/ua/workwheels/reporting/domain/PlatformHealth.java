package pt.ua.workwheels.reporting.domain;

/** The backend's own health, independent of the metrics source (FR-015). Only UP is healthy. */
public enum PlatformHealth {
    UP,
    DOWN,
    UNKNOWN
}
