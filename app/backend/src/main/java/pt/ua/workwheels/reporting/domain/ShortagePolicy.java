package pt.ua.workwheels.reporting.domain;

/**
 * When is a client short of vehicles (decisions W26-D3 and W26-D4, the only place they live).
 *
 * @param threshold a client is short when its available count is at most this (default 0: "no
 *     available vehicle"); property {@code work-wheels.reporting.shortage-threshold}
 * @param availableRequiresActive whether only an active vehicle counts as available (default false
 *     until activation exists, WW-91; ADR 0013 says an inactive vehicle is never offered); property
 *     {@code work-wheels.reporting.available-requires-active}
 */
public record ShortagePolicy(int threshold, boolean availableRequiresActive) {
    static final String AVAILABLE = "AVAILABLE";

    public ShortagePolicy {
        if (threshold < 0) {
            throw new IllegalArgumentException("The shortage threshold must not be negative");
        }
    }

    public static ShortagePolicy defaults() {
        return new ShortagePolicy(0, false);
    }

    /** W26-D4. */
    public boolean countsAsAvailable(VehicleFacts vehicle) {
        return AVAILABLE.equals(vehicle.state()) && (!availableRequiresActive || vehicle.active());
    }

    /** W26-D3. */
    public boolean isShortage(long available) {
        return available <= threshold;
    }
}
