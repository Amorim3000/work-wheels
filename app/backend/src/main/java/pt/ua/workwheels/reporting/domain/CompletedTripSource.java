package pt.ua.workwheels.reporting.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Where historical usage comes from (WW-87/WW-88, not built). Only Completed trips: in progress,
 * Overdue not closed, Recovered (XD-19, pending PO) and cancelled ones are left out.
 */
public interface CompletedTripSource {
    /**
     * The organization's completed trips with {@code actualStart < to} and {@code actualEnd >=
     * from}. The bound on the end is inclusive: a trip ending exactly at {@code from} is counted in
     * that period (FR-008).
     */
    List<CompletedTrip> completedBetween(UUID organizationId, Instant from, Instant to);
}
