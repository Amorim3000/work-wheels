package pt.ua.workwheels.billing.api;

public enum HoldExecutionOutcome {
    SUCCEEDED,
    REFUSED,
    PENDING,
    /**
     * The provider answered 5xx and confirms no funds are held. It replays that answer for the same
     * key for 24 hours, so this attempt can never succeed: the caller ends it and requests the
     * release; the next start uses a new trip id. The lease is kept, so no concurrent start can
     * resume the attempt before it ends.
     */
    UNRESOLVED,
    RELEASE_REQUESTED,
    NOT_CONFIGURED
}
