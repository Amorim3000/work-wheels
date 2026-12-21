package pt.ua.workwheels.billing.application;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.billing.api.DepositOutcome;
import pt.ua.workwheels.billing.api.Deposits;
import pt.ua.workwheels.billing.api.ReleaseOutcome;
import pt.ua.workwheels.billing.api.ReleaseReason;
import pt.ua.workwheels.billing.api.Settlement;
import pt.ua.workwheels.billing.api.TripEndFacts;
import pt.ua.workwheels.billing.domain.OvertimePolicy;

@Service
public class SettlementService implements Settlement {
    /** BR13 and BR25 defaults (RuleDefaults; WW-23 does not make them editable). */
    static final OvertimePolicy POLICY =
            new OvertimePolicy(
                    new OvertimePolicy.Rules(
                            Duration.ofMinutes(10),
                            Duration.ofMinutes(15),
                            Duration.ofMinutes(15),
                            200,
                            2));

    private final Deposits deposits;
    private final MeterRegistry meters;
    private final OvertimeCharges overtime;
    private final DepositCaptures captures;

    public SettlementService(
            Deposits deposits,
            MeterRegistry meters,
            OvertimeCharges overtime,
            DepositCaptures captures) {
        this.deposits = deposits;
        this.meters = meters;
        this.overtime = overtime;
        this.captures = captures;
    }

    /**
     * WW-118 FR-001: the overtime of a trip that ended or was closed at {@code facts.actualEnd}.
     */
    public static long overtimeCents(TripEndFacts facts) {
        return POLICY.amountCents(
                new OvertimePolicy.Facts(
                        facts.plannedEnd(),
                        Duration.ofMinutes(facts.bookedDuration()),
                        facts.actualEnd(),
                        facts.fullHubExtensionAt(),
                        facts.overtimeStoppedAt()));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public ReleaseOutcome onTripEnded(TripEndFacts facts) {
        // WW-118 FR-002: the overtime intent first, in this end transaction, before any provider
        // call; the reconciler executes it after commit.
        overtime.record(
                facts.tripId(), facts.organizationId(), facts.departmentId(), overtimeCents(facts));
        ReleaseOutcome outcome = deposits.requestRelease(facts.tripId(), ReleaseReason.TRIP_ENDED);
        if (outcome == ReleaseOutcome.NOTHING_HELD) {
            meters.counter("workwheels.billing.release.nothing_held").increment();
        }
        return outcome;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public ReleaseOutcome onTripRecovered(TripEndFacts facts, DepositOutcome outcome) {
        overtime.record(
                facts.tripId(), facts.organizationId(), facts.departmentId(), overtimeCents(facts));
        return outcome == DepositOutcome.RELEASE
                ? deposits.requestRelease(facts.tripId(), ReleaseReason.TRIP_ENDED)
                : captures.request(facts.tripId());
    }
}
