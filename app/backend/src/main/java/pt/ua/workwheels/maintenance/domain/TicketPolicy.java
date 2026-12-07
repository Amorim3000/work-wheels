package pt.ua.workwheels.maintenance.domain;

/**
 * The product decisions of ticket opening that are still open for the Product Owner. Each is a
 * setting so it can be changed without touching code: {@code
 * work-wheels.maintenance.in-use-vehicle}, {@code stricter-repeat} and {@code
 * enforce-category-severity}. The defaults are the documented choices (D2, D8, W116-F-23); every
 * alternative is pinned by {@code TicketPolicyTest}.
 */
public record TicketPolicy(
        InUseVehicle inUseVehicle, StricterRepeat stricterRepeat, boolean enforceCategorySeverity) {

    /** D2: what a blocking ticket does to a vehicle that is on a trip. */
    public enum InUseVehicle {
        /** The trip continues; the vehicle goes to maintenance after it (WW-107 D-04). */
        KEEP_TRIP,
        /** The vehicle goes to maintenance at once, whatever its trip. */
        MOVE_NOW
    }

    /** D8: what a repeated request for the same vehicle and category does when it is stricter. */
    public enum StricterRepeat {
        /** The existing ticket is raised to the stricter priority and blocking flag. */
        ESCALATE,
        /** The existing ticket is returned unchanged (the first request wins). */
        KEEP_EXISTING
    }

    public TicketPolicy {
        if (inUseVehicle == null || stricterRepeat == null) {
            throw new IllegalArgumentException("A ticket policy needs every setting");
        }
    }

    public static TicketPolicy defaults() {
        return new TicketPolicy(InUseVehicle.KEEP_TRIP, StricterRepeat.ESCALATE, false);
    }
}
