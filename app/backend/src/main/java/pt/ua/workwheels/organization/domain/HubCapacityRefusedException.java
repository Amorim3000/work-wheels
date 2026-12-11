package pt.ua.workwheels.organization.domain;

import pt.ua.workwheels.organization.api.CapacityDecision;

/** A registration or capacity change refused by BR11/BR23; nothing was written. */
public class HubCapacityRefusedException extends RuntimeException {
    private final transient CapacityDecision decision;

    public HubCapacityRefusedException(CapacityDecision decision) {
        super("Refused: " + decision.outcome());
        this.decision = decision;
    }

    public CapacityDecision decision() {
        return decision;
    }
}
