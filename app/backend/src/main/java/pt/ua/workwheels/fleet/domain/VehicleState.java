package pt.ua.workwheels.fleet.domain;

/** Lifecycle states of the product specification. Independent of organization allocation. */
public enum VehicleState {
    AVAILABLE,
    RESERVED,
    IN_USE,
    MAINTENANCE,
    RETIRED
}
