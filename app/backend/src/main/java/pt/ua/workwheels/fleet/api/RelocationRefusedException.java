package pt.ua.workwheels.fleet.api;

/** A relocation operation that changed nothing, and why (WW-33). */
public class RelocationRefusedException extends RuntimeException {
    private final transient RelocationOutcome outcome;

    public RelocationRefusedException(RelocationOutcome outcome) {
        super(outcome.name());
        this.outcome = outcome;
    }

    public RelocationOutcome outcome() {
        return outcome;
    }
}
