package pt.ua.workwheels.telemetry.domain;

/** WW-28 AC6: the alerts a reading can raise. "Offline" is derived when alerts are read. */
public enum AlertKind {
    BATTERY_DROP,
    MOVEMENT_WITHOUT_TRIP
}
