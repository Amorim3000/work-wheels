package pt.ua.workwheels.billing.api;

public record HoldPreparation(Outcome outcome, HoldClaim claim) {
    public enum Outcome {
        NEW,
        RESUMED,
        BUSY,
        RELEASE_REQUESTED,
        ALREADY_SUCCEEDED,
        ALREADY_FAILED,
        ALREADY_CLOSED
    }
}
