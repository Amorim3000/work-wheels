package pt.ua.workwheels.fleet.api;

/** Outcome of a hub operation on a vehicle (contracts/vehicle-current-hub.md §2). */
public record PlacementResult(Outcome outcome) {
    public enum Outcome {
        PLACED,
        HUB_FULL,
        HUB_NOT_FOUND,
        VEHICLE_NOT_FOUND,
        /**
         * For initial placement: not allocated, hub of another organization, already at another
         * hub, or in a trip ({@code IN_USE}).
         */
        VEHICLE_NOT_PLACEABLE
    }

    public static PlacementResult of(Outcome outcome) {
        return new PlacementResult(outcome);
    }

    public boolean placed() {
        return outcome == Outcome.PLACED;
    }
}
