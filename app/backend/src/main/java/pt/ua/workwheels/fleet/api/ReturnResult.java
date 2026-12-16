package pt.ua.workwheels.fleet.api;

/** Atomic outcome of placing a trip vehicle at its return hub. */
public record ReturnResult(Outcome outcome, String resultingState) {
    public enum Outcome {
        PARKED,
        PARKED_IN_MAINTENANCE,
        HUB_FULL,
        HUB_NOT_FOUND,
        VEHICLE_NOT_FOUND,
        VEHICLE_NOT_PLACEABLE
    }

    public static ReturnResult of(Outcome outcome) {
        return new ReturnResult(outcome, null);
    }
}
