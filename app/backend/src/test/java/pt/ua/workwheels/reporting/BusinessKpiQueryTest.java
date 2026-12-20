package pt.ua.workwheels.reporting;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionOperations;
import pt.ua.workwheels.fleet.api.VehicleLifecycleChange;
import pt.ua.workwheels.fleet.api.VehicleLifecycleHistory;
import pt.ua.workwheels.maintenance.api.RepairTimes;
import pt.ua.workwheels.reporting.application.BusinessKpiQuery;
import pt.ua.workwheels.reporting.domain.AvailabilityRule;
import pt.ua.workwheels.reporting.domain.BusinessKpis.Reason;

/** WW-90 AC5: a source that throws makes only its own KPIs unavailable. */
class BusinessKpiQueryTest {
    static final UUID ORG = UUID.randomUUID();
    static final Clock CLOCK = Clock.fixed(Instant.parse("2025-12-20T10:00:00Z"), ZoneOffset.UTC);

    static final VehicleLifecycleHistory BROKEN_HISTORY =
            new VehicleLifecycleHistory() {
                @Override
                public List<VehicleLifecycleChange> changesBetween(Instant from, Instant to) {
                    throw new IllegalStateException("database down");
                }

                @Override
                public List<VehicleLifecycleChange> latestBefore(Instant at) {
                    throw new IllegalStateException("database down");
                }
            };

    static final VehicleLifecycleHistory ONE_ACTIVE_VEHICLE =
            new VehicleLifecycleHistory() {
                final UUID vehicle = UUID.randomUUID();

                @Override
                public List<VehicleLifecycleChange> changesBetween(Instant from, Instant to) {
                    return List.of();
                }

                @Override
                public List<VehicleLifecycleChange> latestBefore(Instant at) {
                    return List.of(
                            new VehicleLifecycleChange(
                                    vehicle,
                                    ORG,
                                    1,
                                    Instant.parse("2025-01-01T00:00:00Z"),
                                    VehicleLifecycleChange.ActorKind.SYSTEM,
                                    null,
                                    null,
                                    "BASELINE",
                                    null,
                                    "AVAILABLE",
                                    null,
                                    true));
                }
            };

    static BusinessKpiQuery query(VehicleLifecycleHistory history, RepairTimes repairs) {
        return new BusinessKpiQuery(
                history,
                repairs,
                organization -> java.util.Optional.empty(),
                CLOCK,
                TransactionOperations.withoutTransaction(),
                AvailabilityRule.SERVICEABLE,
                Instant.parse("2025-01-01T00:00:00Z"));
    }

    @Test
    void aBrokenHistoryLeavesTheRepairTimeShown() {
        RepairTimes oneRepair =
                (from, to) ->
                        List.of(
                                new RepairTimes.Repair(
                                        UUID.randomUUID(),
                                        from.plusSeconds(3600),
                                        from.plusSeconds(3 * 3600)));
        var kpis = query(BROKEN_HISTORY, oneRepair).report(ORG, "2025-12-01", "2025-12-03").kpis();

        assertThat(kpis.utilization().reason()).isEqualTo(Reason.SOURCE_UNAVAILABLE);
        assertThat(kpis.availability().kpi().reason()).isEqualTo(Reason.SOURCE_UNAVAILABLE);
        assertThat(kpis.usesPerVehicleDay().reason()).isEqualTo(Reason.SOURCE_UNAVAILABLE);
        assertThat(kpis.meanTimeToRepair().value()).isEqualByComparingTo("2.0");
    }

    @Test
    void brokenTicketsLeaveTheTimeKpisShown() {
        RepairTimes broken =
                (from, to) -> {
                    throw new IllegalStateException("database down");
                };
        var kpis = query(ONE_ACTIVE_VEHICLE, broken).report(ORG, "2025-12-01", "2025-12-03").kpis();

        assertThat(kpis.meanTimeToRepair().reason()).isEqualTo(Reason.SOURCE_UNAVAILABLE);
        assertThat(kpis.availability().kpi().value()).isEqualByComparingTo("1");
        assertThat(kpis.utilization().value()).isEqualByComparingTo("0");
    }

    @Test
    void entriesOfAnotherOrganizationAreIgnoredEvenIfASourceReturnsThem() {
        UUID other = UUID.randomUUID();
        VehicleLifecycleHistory leaking =
                new VehicleLifecycleHistory() {
                    @Override
                    public List<VehicleLifecycleChange> changesBetween(Instant from, Instant to) {
                        return List.of();
                    }

                    @Override
                    public List<VehicleLifecycleChange> latestBefore(Instant at) {
                        return List.of(
                                new VehicleLifecycleChange(
                                        UUID.randomUUID(),
                                        other,
                                        1,
                                        Instant.parse("2025-01-01T00:00:00Z"),
                                        VehicleLifecycleChange.ActorKind.SYSTEM,
                                        null,
                                        null,
                                        "BASELINE",
                                        null,
                                        "IN_USE",
                                        null,
                                        true));
                    }
                };
        var kpis =
                query(leaking, (from, to) -> List.of())
                        .report(ORG, "2025-12-01", "2025-12-03")
                        .kpis();

        assertThat(kpis.utilization().reason()).isEqualTo(Reason.NO_ACTIVE_TIME);
    }

    @Test
    void theTargetIsReadAsAPercentageAndAFailingReadLeavesNoTarget() {
        BusinessKpiQuery ninety =
                new BusinessKpiQuery(
                        ONE_ACTIVE_VEHICLE,
                        (from, to) -> List.of(),
                        organization -> java.util.Optional.of(new java.math.BigDecimal("90")),
                        CLOCK,
                        TransactionOperations.withoutTransaction(),
                        AvailabilityRule.SERVICEABLE,
                        Instant.parse("2025-01-01T00:00:00Z"));
        var met = ninety.report(ORG, "2025-12-01", "2025-12-03").kpis().availability();
        assertThat(met.target()).isEqualByComparingTo("0.90");
        assertThat(met.targetMet()).isTrue();

        BusinessKpiQuery broken =
                new BusinessKpiQuery(
                        ONE_ACTIVE_VEHICLE,
                        (from, to) -> List.of(),
                        organization -> {
                            throw new IllegalStateException("database down");
                        },
                        CLOCK,
                        TransactionOperations.withoutTransaction(),
                        AvailabilityRule.SERVICEABLE,
                        Instant.parse("2025-01-01T00:00:00Z"));
        var none = broken.report(ORG, "2025-12-01", "2025-12-03").kpis().availability();
        assertThat(none.target()).isNull();
        assertThat(none.targetMet()).isNull();
        assertThat(none.kpi().available()).isTrue();
    }

    /**
     * Review of 20 Dec (#179): a period that ends after now is measured up to now. The vehicle is
     * active from 00:00 and in use from 04:00; at 10:00 utilization is 6 h / 10 h, not 20 h / 24 h.
     */
    @Test
    void aPeriodEndingInTheFutureCountsOnlyUpToNow() {
        UUID vehicle = UUID.randomUUID();
        VehicleLifecycleHistory inUseFromFour =
                new VehicleLifecycleHistory() {
                    final VehicleLifecycleChange inUse =
                            new VehicleLifecycleChange(
                                    vehicle,
                                    ORG,
                                    2,
                                    Instant.parse("2025-12-20T04:00:00Z"),
                                    VehicleLifecycleChange.ActorKind.SYSTEM,
                                    null,
                                    null,
                                    "TRIP_START",
                                    "AVAILABLE",
                                    "IN_USE",
                                    null,
                                    true);

                    @Override
                    public List<VehicleLifecycleChange> changesBetween(Instant from, Instant to) {
                        return inUse.changedAt().isBefore(to) && !inUse.changedAt().isBefore(from)
                                ? List.of(inUse)
                                : List.of();
                    }

                    @Override
                    public List<VehicleLifecycleChange> latestBefore(Instant at) {
                        return List.of(
                                new VehicleLifecycleChange(
                                        vehicle,
                                        ORG,
                                        1,
                                        Instant.parse("2025-01-01T00:00:00Z"),
                                        VehicleLifecycleChange.ActorKind.SYSTEM,
                                        null,
                                        null,
                                        "BASELINE",
                                        null,
                                        "AVAILABLE",
                                        null,
                                        true));
                    }
                };
        var kpis =
                query(inUseFromFour, (from, to) -> List.of())
                        .report(ORG, "2025-12-20", "2025-12-21")
                        .kpis();

        assertThat(kpis.utilization().value().doubleValue())
                .as("6 h in use over the 10 h active until now")
                .isCloseTo(0.6, org.assertj.core.data.Offset.offset(0.001));
    }

    @Test
    void theLongestPeriodIs366Days() {
        BusinessKpiQuery q = query(ONE_ACTIVE_VEHICLE, (from, to) -> List.of());
        assertThat(q.report(ORG, "2024-12-01", "2025-12-02").period().to())
                .hasToString("2025-12-02");
        org.junit.jupiter.api.Assertions.assertThrows(
                pt.ua.workwheels.reporting.domain.DashboardValidationException.class,
                () -> q.report(ORG, "2024-12-01", "2025-12-03"));
    }
}
