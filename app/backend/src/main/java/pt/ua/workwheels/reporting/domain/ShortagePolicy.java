package pt.ua.workwheels.reporting.domain;

/**
 * When is a client short of vehicles (decisions W26-D3 and W26-D4, the only place they live).
 *
 * <p>W26-D4 (decided by the PO on PR #107, 2026-12-09): a shortage is about operational fleet
 * availability, not booking eligibility, so "available" is the lifecycle state AVAILABLE whatever
 * the active flag; the dashboard does not repeat Booking's rules.
 *
 * @param threshold a client is short when its available count is at most this (default 0: "no
 *     available vehicle"); property {@code work-wheels.reporting.shortage-threshold}
 */
public record ShortagePolicy(int threshold) {
    static final String AVAILABLE = "AVAILABLE";

    public ShortagePolicy {
        if (threshold < 0) {
            throw new IllegalArgumentException("The shortage threshold must not be negative");
        }
    }

    public static ShortagePolicy defaults() {
        return new ShortagePolicy(0);
    }

    /** W26-D4. */
    public boolean countsAsAvailable(VehicleFacts vehicle) {
        return AVAILABLE.equals(vehicle.state());
    }

    /** W26-D3. */
    public boolean isShortage(long available) {
        return available <= threshold;
    }
}
