package pt.ua.workwheels.reporting.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Size;
import org.junit.jupiter.api.Test;
import pt.ua.workwheels.reporting.domain.BusinessKpis.Reason;

/**
 * WW-90 oracle: the hand-computed fixture of specs/WW-90-business-kpis/test-design (organization A,
 * 48 h from 2025-12-01). Expected values are copied from the test design, not computed here.
 */
class BusinessKpisTest {
    static final Instant FROM = Instant.parse("2025-12-01T00:00:00Z");
    static final Instant TO = FROM.plus(Duration.ofHours(48));
    static final Instant RECORDING = Instant.parse("2025-01-01T00:00:00Z");

    static Instant h(double hours) {
        return FROM.plusSeconds((long) (hours * 3600));
    }

    /** A vehicle's entries; version order follows the call order. */
    static final class History {
        final UUID id = UUID.randomUUID();
        long version;
        StateChange before;
        final List<StateChange> inside = new ArrayList<>();

        History before(String state, boolean active) {
            before =
                    new StateChange(
                            id,
                            version++,
                            FROM.minus(Duration.ofDays(3)),
                            null,
                            state,
                            active,
                            true);
            return this;
        }

        History at(double hours, String state, boolean active) {
            return at(hours, state, active, true);
        }

        History at(double hours, String state, boolean active, boolean mine) {
            String from =
                    inside.isEmpty()
                            ? (before == null ? null : before.toState())
                            : inside.getLast().toState();
            inside.add(new StateChange(id, version++, h(hours), from, state, active, mine));
            return this;
        }

        VehicleTime time(AvailabilityRule rule) {
            return VehicleTime.of(before, inside, FROM, TO, rule);
        }
    }

    static History v1() {
        return new History()
                .before("AVAILABLE", true)
                .at(10, "IN_USE", true)
                .at(12, "AVAILABLE", true)
                .at(30, "IN_USE", true)
                .at(31, "MAINTENANCE", true)
                .at(37, "AVAILABLE", true);
    }

    static History v2() {
        return new History()
                .before("AVAILABLE", false)
                .at(24, "AVAILABLE", true)
                .at(40, "RESERVED", true)
                .at(41, "IN_USE", true)
                .at(43, "AVAILABLE", true);
    }

    static History v3() {
        return new History().before("AVAILABLE", false);
    }

    /**
     * T1, T2 and T4 of the fixture: resolved inside the period (T3, T5, T6 are filtered by the
     * source).
     */
    static final List<RepairSpan> REPAIRS =
            List.of(
                    new RepairSpan(h(31), h(37)),
                    new RepairSpan(h(20), h(44)),
                    new RepairSpan(h(-10), h(3)));

    static BusinessKpis kpis(
            AvailabilityRule rule,
            List<History> vehicles,
            List<RepairSpan> repairs,
            Instant since) {
        return BusinessKpis.of(
                Optional.of(vehicles.stream().map(v -> v.time(rule)).toList()),
                Optional.of(repairs),
                FROM,
                since,
                rule,
                null);
    }

    static BusinessKpis fixture(AvailabilityRule rule) {
        return kpis(rule, List.of(v1(), v2(), v3()), REPAIRS, RECORDING);
    }

    @Test
    void theFixtureMatchesTheHandComputedValues() {
        BusinessKpis k = fixture(AvailabilityRule.LITERAL);
        assertThat(k.utilization().value()).isEqualByComparingTo("0.0694");
        assertThat(k.utilization().numerator()).isEqualByComparingTo("5");
        assertThat(k.utilization().denominator()).isEqualByComparingTo("72");
        assertThat(k.availability().kpi().value()).isEqualByComparingTo("0.8333");
        assertThat(k.availability().kpi().numerator()).isEqualByComparingTo("60");
        assertThat(k.usesPerVehicleDay().value()).isEqualByComparingTo("1.00");
        assertThat(k.usesPerVehicleDay().numerator()).isEqualByComparingTo("3");
        assertThat(k.usesPerVehicleDay().denominator()).isEqualByComparingTo("3");
        assertThat(k.meanTimeToRepair().value()).isEqualByComparingTo("14.3");
        assertThat(k.meanTimeToRepair().denominator()).isEqualByComparingTo("3");
    }

    @Test
    void theServiceableReadingOfAvailabilityGives91Point7Percent() {
        BusinessKpis k = fixture(AvailabilityRule.SERVICEABLE);
        assertThat(k.availability().kpi().value()).isEqualByComparingTo("0.9167");
        assertThat(k.availability().kpi().numerator()).isEqualByComparingTo("66");
        assertThat(k.utilization().value()).isEqualByComparingTo("0.0694");
    }

    @Test
    void perVehicleTimesMatchTheFixtureRows() {
        assertThat(v1().time(AvailabilityRule.LITERAL))
                .isEqualTo(new VehicleTime(48 * 3600, 3 * 3600, 39 * 3600, 2));
        assertThat(v2().time(AvailabilityRule.LITERAL))
                .isEqualTo(new VehicleTime(24 * 3600, 2 * 3600, 21 * 3600, 1));
        assertThat(v3().time(AvailabilityRule.LITERAL)).isEqualTo(new VehicleTime(0, 0, 0, 0));
    }

    @Test
    void aChangeExactlyAtTheStartCountsFromThereAndNothingBeforeIsInvented() {
        History registeredAtStart = new History().at(0, "AVAILABLE", true);
        assertThat(registeredAtStart.time(AvailabilityRule.LITERAL).activeSeconds())
                .isEqualTo(48 * 3600);
        History registeredAt12 = new History().at(12, "AVAILABLE", true);
        assertThat(registeredAt12.time(AvailabilityRule.LITERAL).activeSeconds())
                .isEqualTo(36 * 3600);
    }

    @Test
    void aVehicleLeavingTheOrganizationCountsOnlyUntilItLeft() {
        History leaves = new History().before("AVAILABLE", true).at(30, "AVAILABLE", true, false);
        assertThat(leaves.time(AvailabilityRule.LITERAL).activeSeconds()).isEqualTo(30 * 3600);
    }

    @Test
    void anInactiveVehicleChangesNoKpi() {
        BusinessKpis base = fixture(AvailabilityRule.LITERAL);
        BusinessKpis more =
                kpis(AvailabilityRule.LITERAL, List.of(v1(), v2(), v3(), v3()), REPAIRS, RECORDING);
        assertThat(more).isEqualTo(base);
    }

    @Test
    void theFixtureTwiceOverTwiceTheTimeKeepsTheRatios() {
        // Same three vehicles once more: double numerators and denominators, same ratios.
        BusinessKpis doubled =
                kpis(
                        AvailabilityRule.LITERAL,
                        List.of(v1(), v2(), v3(), v1(), v2(), v3()),
                        REPAIRS,
                        RECORDING);
        BusinessKpis base = fixture(AvailabilityRule.LITERAL);
        assertThat(doubled.utilization().value()).isEqualByComparingTo(base.utilization().value());
        assertThat(doubled.availability().kpi().value())
                .isEqualByComparingTo(base.availability().kpi().value());
        assertThat(doubled.usesPerVehicleDay().value())
                .isEqualByComparingTo(base.usesPerVehicleDay().value());
    }

    @Test
    void noActiveTimeIsUnavailableNeverZero() {
        BusinessKpis k = kpis(AvailabilityRule.LITERAL, List.of(v3()), REPAIRS, RECORDING);
        assertThat(List.of(k.utilization(), k.availability().kpi(), k.usesPerVehicleDay()))
                .allSatisfy(kpi -> {
                    assertThat(kpi.available()).isFalse();
                    assertThat(kpi.value()).isNull();
                    assertThat(kpi.reason()).isEqualTo(Reason.NO_ACTIVE_TIME);
                });
        assertThat(k.meanTimeToRepair().available()).isTrue();
    }

    @Test
    void noResolvedRepairIsUnavailable() {
        BusinessKpis k = kpis(AvailabilityRule.LITERAL, List.of(v1()), List.of(), RECORDING);
        assertThat(k.meanTimeToRepair().available()).isFalse();
        assertThat(k.meanTimeToRepair().reason()).isEqualTo(Reason.NO_RESOLVED_REPAIR);
    }

    @Test
    void aSourceThatCannotBeReadMakesOnlyItsKpisUnavailable() {
        BusinessKpis noHistory =
                BusinessKpis.of(
                        Optional.empty(),
                        Optional.of(REPAIRS),
                        FROM,
                        RECORDING,
                        AvailabilityRule.LITERAL,
                        null);
        assertThat(noHistory.utilization().reason()).isEqualTo(Reason.SOURCE_UNAVAILABLE);
        assertThat(noHistory.availability().kpi().reason()).isEqualTo(Reason.SOURCE_UNAVAILABLE);
        assertThat(noHistory.usesPerVehicleDay().reason()).isEqualTo(Reason.SOURCE_UNAVAILABLE);
        assertThat(noHistory.meanTimeToRepair().value()).isEqualByComparingTo("14.3");

        BusinessKpis noTickets =
                BusinessKpis.of(
                        Optional.of(List.of(v1().time(AvailabilityRule.LITERAL))),
                        Optional.empty(),
                        FROM,
                        RECORDING,
                        AvailabilityRule.LITERAL,
                        null);
        assertThat(noTickets.meanTimeToRepair().reason()).isEqualTo(Reason.SOURCE_UNAVAILABLE);
        assertThat(noTickets.utilization().available()).isTrue();
    }

    @Test
    void aPeriodStartingBeforeTripRecordingShowsTripKpisAsUnavailable() {
        Instant since = h(1);
        BusinessKpis k = kpis(AvailabilityRule.LITERAL, List.of(v1(), v2()), REPAIRS, since);
        assertThat(k.utilization().reason()).isEqualTo(Reason.TRIPS_NOT_RECORDED);
        assertThat(k.utilization().tripsRecordedSince()).isEqualTo(since);
        assertThat(k.usesPerVehicleDay().reason()).isEqualTo(Reason.TRIPS_NOT_RECORDED);
        assertThat(k.availability().kpi().available()).isTrue();
        assertThat(k.meanTimeToRepair().available()).isTrue();

        BusinessKpis notConfigured = kpis(AvailabilityRule.LITERAL, List.of(v1()), REPAIRS, null);
        assertThat(notConfigured.utilization().reason()).isEqualTo(Reason.TRIPS_NOT_RECORDED);
        assertThat(notConfigured.utilization().tripsRecordedSince()).isNull();
    }

    @Test
    void activeVehiclesWithoutTripsAfterRecordingStartedAreARealZero() {
        History idle = new History().before("AVAILABLE", true);
        BusinessKpis k = kpis(AvailabilityRule.LITERAL, List.of(idle), REPAIRS, RECORDING);
        assertThat(k.utilization().available()).isTrue();
        assertThat(k.utilization().value()).isEqualByComparingTo("0");
        assertThat(k.usesPerVehicleDay().value()).isEqualByComparingTo("0");
    }

    @Test
    void withoutATargetNeitherATargetNorAMissIsShown() {
        BusinessKpis k = fixture(AvailabilityRule.LITERAL);
        assertThat(k.availability().target()).isNull();
        assertThat(k.availability().targetMet()).isNull();

        BusinessKpis withTarget =
                BusinessKpis.of(
                        Optional.of(List.of(v1().time(AvailabilityRule.LITERAL))),
                        Optional.of(REPAIRS),
                        FROM,
                        RECORDING,
                        AvailabilityRule.LITERAL,
                        new BigDecimal("0.95"));
        assertThat(withTarget.availability().targetMet()).isFalse();
    }

    /**
     * Random timelines: every fraction stays within [0, 1] and availability never exceeds active
     * time.
     */
    @Property(tries = 300)
    void fractionsStayBetweenZeroAndOne(
            @ForAll @Size(max = 12) List<@IntRange(min = 0, max = 4) Integer> states,
            @ForAll @Size(max = 12) List<@IntRange(min = 1, max = 47) Integer> hours,
            @ForAll boolean active) {
        String[] names = {"AVAILABLE", "RESERVED", "IN_USE", "MAINTENANCE", "AVAILABLE"};
        History v = new History().before("AVAILABLE", active);
        List<Integer> times = hours.stream().distinct().sorted().toList();
        for (int i = 0; i < Math.min(times.size(), states.size()); i++) {
            v.at(times.get(i), names[states.get(i)], (i % 3 != 0) || active);
        }
        for (AvailabilityRule rule : AvailabilityRule.values()) {
            VehicleTime t = v.time(rule);
            assertThat(t.inUseSeconds()).isBetween(0L, t.activeSeconds());
            assertThat(t.availableSeconds()).isBetween(0L, t.activeSeconds());
            assertThat(t.activeSeconds()).isBetween(0L, 48L * 3600);
            BusinessKpis k = kpis(rule, List.of(v), REPAIRS, RECORDING);
            for (var kpi : List.of(k.utilization(), k.availability().kpi())) {
                if (kpi.available()) {
                    assertThat(kpi.value()).isBetween(BigDecimal.ZERO, BigDecimal.ONE);
                }
            }
        }
    }
}
