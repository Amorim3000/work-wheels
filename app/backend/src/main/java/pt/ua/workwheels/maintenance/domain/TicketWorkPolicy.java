package pt.ua.workwheels.maintenance.domain;

/**
 * The product decisions of WW-35 that are still open for the Product Owner, as settings: {@code
 * work-wheels.maintenance.resolve-from-assigned} (W35-D3) and {@code release-fault-reading}
 * (W35-D6). The defaults are the documented choices; every alternative is pinned by {@code
 * TicketWorkServiceTest}.
 */
public record TicketWorkPolicy(boolean resolveFromAssigned, FaultReading releaseFaultReading) {

    /** W35-D6: which telemetry reading can keep a vehicle in maintenance after its last ticket. */
    public enum FaultReading {
        /** The latest reading, whatever its age: an old fault still blocks (fail-safe). */
        ANY_AGE,
        /** Only a reading no older than the staleness limit; an old reading is ignored. */
        FRESH_ONLY
    }

    public TicketWorkPolicy {
        if (releaseFaultReading == null) {
            throw new IllegalArgumentException("A ticket work policy needs every setting");
        }
    }

    public static TicketWorkPolicy defaults() {
        return new TicketWorkPolicy(false, FaultReading.ANY_AGE);
    }
}
