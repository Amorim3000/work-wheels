package pt.ua.workwheels.fleet.api;

import java.time.Instant;
import java.util.List;

/**
 * C3: read-only history for WW-90. The caller's tenant scope applies (row-level security): an
 * organization sees the entries written while the vehicle was its own, including the one that
 * removes it. {@code actorSubject} and {@code ticketId} are for the operator only: a report shown
 * to a client organization must drop them.
 */
public interface VehicleLifecycleHistory {
    /** Entries with {@code from <= changedAt < to}, ordered by vehicle then version. */
    List<VehicleLifecycleChange> changesBetween(Instant from, Instant to);

    /** Per vehicle, the last visible entry before {@code at}: its state at the period start. */
    List<VehicleLifecycleChange> latestBefore(Instant at);
}
