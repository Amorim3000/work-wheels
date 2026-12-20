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

    /** State of the overtime payment as the employee may see it (PO, W89-F-05, 20 Dec). */
    enum PaymentState {
        /** The provider confirmed the payment. */
        PAID,
        /** Recorded and not confirmed yet: retried until it settles. */
        PROCESSING,
        /** Terminal: the provider refused it. Never shown as paid or in progress. */
        FAILED
    }

    /** State of a deposit capture as the employee may see it. */
    enum CaptureState {
        /** The provider confirmed the capture: the deposit was kept. */
        KEPT,
        /** Requested and not confirmed yet. A failed capture is not reported at all. */
        IN_PROGRESS
    }

    /**
     * @param overtimeCents the recorded overtime charge (the amount due), or null when there is
     *     none
     * @param overtime null exactly when {@code overtimeCents} is null
     * @param depositCaptureCents the deposit capture, or null when there is none or it failed
     * @param capture null exactly when {@code depositCaptureCents} is null
     */
    record Summary(
            UUID tripId,
            String currency,
            Long overtimeCents,
            PaymentState overtime,
            Long depositCaptureCents,
            CaptureState capture) {}
}
