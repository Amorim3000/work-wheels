package pt.ua.workwheels.billing.api;

import java.util.UUID;

public interface Deposits {
    HoldPreparation prepareHold(DepositRequest request);

    HoldExecutionOutcome executeHold(HoldClaim claim);

    ReleaseOutcome requestRelease(UUID tripId, ReleaseReason reason);
}
