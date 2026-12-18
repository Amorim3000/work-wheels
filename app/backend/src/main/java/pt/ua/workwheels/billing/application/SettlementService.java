package pt.ua.workwheels.billing.application;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.billing.api.Deposits;
import pt.ua.workwheels.billing.api.ReleaseOutcome;
import pt.ua.workwheels.billing.api.ReleaseReason;
import pt.ua.workwheels.billing.api.Settlement;
import pt.ua.workwheels.billing.api.TripEndFacts;

@Service
public class SettlementService implements Settlement {
    private final Deposits deposits;
    private final MeterRegistry meters;

    public SettlementService(Deposits deposits, MeterRegistry meters) {
        this.deposits = deposits;
        this.meters = meters;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public ReleaseOutcome onTripEnded(TripEndFacts facts) {
        ReleaseOutcome outcome = deposits.requestRelease(facts.tripId(), ReleaseReason.TRIP_ENDED);
        if (outcome == ReleaseOutcome.NOTHING_HELD) {
            meters.counter("workwheels.billing.release.nothing_held").increment();
        }
        return outcome;
    }
}
