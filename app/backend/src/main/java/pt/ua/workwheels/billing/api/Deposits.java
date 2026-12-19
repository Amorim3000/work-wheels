package pt.ua.workwheels.billing.api;

import java.util.UUID;

public interface Deposits {
    HoldPreparation prepareHold(DepositRequest request);

    HoldExecutionOutcome executeHold(HoldClaim claim);

    /** Recorded status of the trip's hold, read in the caller's transaction. */
    HoldStatus holdStatus(UUID tripId);

    ReleaseOutcome requestRelease(UUID tripId, ReleaseReason reason);
}
