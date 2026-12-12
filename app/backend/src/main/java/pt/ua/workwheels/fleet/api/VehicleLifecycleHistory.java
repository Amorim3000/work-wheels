package pt.ua.workwheels.fleet.api;

import java.time.Instant;
import java.util.List;

/**
 * C3: read-only history for WW-90. The caller's tenant scope applies (row-level security): an
 * organization sees the entries written while the vehicle was its own, including the one that
 * removes it. {@code actorSubject} and {@code ticketId} are for the operator only and come back
 * null in an organization's scope.
 *
 * <p>Time before a vehicle's first visible entry is unknown, never zero: the history starts at
 * REGISTER or, for vehicles older than the history, at BASELINE (no earlier state is invented).
 */
public interface VehicleLifecycleHistory {
    /** Entries with {@code from <= changedAt < to}, ordered by vehicle then version. */
    List<VehicleLifecycleChange> changesBetween(Instant from, Instant to);

    /**
     * Per vehicle, the last visible entry strictly before {@code at}: its state at the period
     * start. An entry that {@link VehicleLifecycleChange#endsAllocation} means the vehicle was no
     * longer the organization's.
     */
    List<VehicleLifecycleChange> latestBefore(Instant at);
}
