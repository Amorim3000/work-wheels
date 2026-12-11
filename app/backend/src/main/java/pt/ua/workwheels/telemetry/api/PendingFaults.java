package pt.ua.workwheels.telemetry.api;

import java.util.List;

/**
 * The faults waiting for a maintenance ticket (WW-28, decision E2). Maintenance reads them, opens
 * the tickets and confirms each one; telemetry never calls maintenance, so the modules stay
 * acyclic.
 */
public interface PendingFaults {
    /** Up to {@code limit} waiting faults; those that failed fewer times come first. */
    List<PendingFault> oldest(int limit);

    /** Removes the fault, unless a newer reading replaced it in the meantime. */
    void done(PendingFault fault);

    /** Keeps the fault for a later attempt and records why this one failed. */
    void failed(PendingFault fault, String reason);
}
