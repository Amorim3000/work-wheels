package pt.ua.workwheels.billing.api;

public interface Settlement {
    ReleaseOutcome onTripEnded(TripEndFacts facts);

    /**
     * WW-118 FR-006: an overdue trip closed by the operator at {@code facts.actualEnd}. In the
     * closure transaction it records the OVERTIME intent (charge end = min(closure, T, S)) and
     * exactly one deposit outcome; the reconciler executes both after commit. A repeat changes
     * nothing; a deposit already released is never captured, and the reverse.
     */
    ReleaseOutcome onTripRecovered(TripEndFacts facts, DepositOutcome outcome);
}
