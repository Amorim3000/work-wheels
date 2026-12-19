package pt.ua.workwheels.billing.api;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * WW-89: what each trip cost its department, for the employee dashboard. Only the {@code OVERTIME}
 * and {@code DEPOSIT_CAPTURE} operations are read; deposit holds and releases never leave billing
 * here (ADR 0012, PO Q-02). Runs in the caller's tenant scope; one query for the whole collection.
 */
public interface TripCharges {
    /** Trips without either operation are absent from the map. */
    Map<UUID, Summary> summaryOf(Collection<UUID> tripIds);

    /** State of a deposit capture as the employee may see it. */
    enum CaptureState {
        /** The provider confirmed the capture: the deposit was kept. */
        KEPT,
        /** Requested but not confirmed yet, or failed and waiting for a retry. */
        IN_PROGRESS
    }

    /**
     * @param overtimeCents the recorded overtime charge, or null when there is none
     * @param depositCaptureCents the captured deposit, or null when there is none
     * @param capture null exactly when {@code depositCaptureCents} is null
     */
    record Summary(
            UUID tripId,
            String currency,
            Long overtimeCents,
            Long depositCaptureCents,
            CaptureState capture) {}
}
