package pt.ua.workwheels.billing.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import org.junit.jupiter.api.Test;

/**
 * WW-118 US1, US2.1, US4.1 and the edge cases, with the spec's values written out by hand. The
 * oracle values still need the independent review of T004 (D16) by someone other than the
 * implementer.
 */
class OvertimePolicyTest {
    private static final OvertimePolicy.Rules DEFAULTS =
            new OvertimePolicy.Rules(
                    Duration.ofMinutes(10), Duration.ofMinutes(15), Duration.ofMinutes(15), 200, 2);
    private static final OvertimePolicy POLICY = new OvertimePolicy(DEFAULTS);
    private static final Instant E = Instant.parse("2026-12-19T10:00:00Z");

    private static long cents(
            int bookedMinutes, Duration lateBy, Duration extensionAt, Duration stopAt) {
        return POLICY.amountCents(
                new OvertimePolicy.Facts(
                        E,
                        Duration.ofMinutes(bookedMinutes),
                        E.plus(lateBy),
                        extensionAt == null ? null : E.plus(extensionAt),
                        stopAt == null ? null : E.plus(stopAt)));
    }

    private static long cents(int bookedMinutes, int lateMinutes) {
        return cents(bookedMinutes, Duration.ofMinutes(lateMinutes), null, null);
    }

    @Test
    void us1_1_theNormalGraceIsFreeThenEachStartedBlockCostsTwoEuros() {
        assertThat(cents(60, 10)).isEqualTo(0);
        assertThat(cents(60, 11)).isEqualTo(200);
        assertThat(cents(60, 25)).isEqualTo(200);
        assertThat(cents(60, 26)).isEqualTo(400);
    }

    @Test
    void us1_2_aFullHubAddsFifteenMinutesOfGraceOncePerTrip() {
        Duration atEnd = Duration.ZERO;
        assertThat(cents(60, Duration.ofMinutes(25), atEnd, null)).isEqualTo(0);
        assertThat(cents(60, Duration.ofMinutes(26), atEnd, null)).isEqualTo(200);
    }

    @Test
    void us1_3_theExtensionCountsEvenWhenReachedAfterTheNormalGrace() {
        assertThat(cents(60, Duration.ofMinutes(25), Duration.ofMinutes(18), null)).isEqualTo(0);
    }

    @Test
    void us2_1_theChargeStopsAtTheOverdueThreshold() {
        // 30-minute booking: T = E + 30 min; 20 minutes after the grace are 2 blocks, not 6.
        assertThat(cents(30, 90)).isEqualTo(400);
        assertThat(POLICY.overdueThreshold(E, Duration.ofMinutes(30)))
                .isEqualTo(E.plusSeconds(1800));
    }

    @Test
    void r2_anExtensionGrantedAtOrAfterTheThresholdDoesNotChangeTheCharge() {
        // 30-minute booking, T = E + 30 min, trip ends at E + 40 min: charge at the cap = 2 blocks.
        assertThat(cents(30, Duration.ofMinutes(40), Duration.ofMinutes(30), null)).isEqualTo(400);
        assertThat(cents(30, Duration.ofMinutes(40), Duration.ofMinutes(35), null)).isEqualTo(400);
        // Granted just before T, it does count: grace 25 min, 5 minutes after it = 1 block.
        assertThat(cents(30, Duration.ofMinutes(40), Duration.ofMinutes(29), null)).isEqualTo(200);
    }

    @Test
    void us4_1_noOvertimeAccruesAfterTheFaultStopButEarlierOvertimeIsKept() {
        // S = E + 21 min: 11 minutes after the grace = 1 block, whatever the later end.
        assertThat(cents(60, Duration.ofMinutes(55), null, Duration.ofMinutes(21))).isEqualTo(200);
        // S inside the grace: nothing.
        assertThat(cents(60, Duration.ofMinutes(55), null, Duration.ofMinutes(5))).isEqualTo(0);
    }

    @Test
    void q02_exactlyAtTheEndOfTheGraceIsFreeAndOneMillisecondLaterIsOneBlock() {
        assertThat(cents(60, Duration.ofMinutes(10), null, null)).isEqualTo(0);
        assertThat(cents(60, Duration.ofMinutes(10).plusMillis(1), null, null)).isEqualTo(200);
        assertThat(cents(60, Duration.ofMinutes(25).plusNanos(1), null, null)).isEqualTo(400);
    }

    @Test
    void q11_aBookingNoLongerThanTheGraceCanBeOverdueWithNoOvertime() {
        // 10-minute booking: T = E + 10 min = the end of the grace.
        assertThat(cents(10, 500)).isEqualTo(0);
        assertThat(cents(5, 500)).isEqualTo(0);
    }

    @Test
    void anEarlyReturnCostsNothing() {
        assertThat(cents(60, Duration.ofMinutes(-20), null, null)).isEqualTo(0);
    }

    @Test
    void invalidRulesAreRefused() {
        assertThatThrownBy(() ->
                        new OvertimePolicy.Rules(
                                Duration.ofMinutes(10), Duration.ZERO, Duration.ZERO, 200, 2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        new OvertimePolicy.Rules(
                                Duration.ofMinutes(10),
                                Duration.ZERO,
                                Duration.ofMinutes(15),
                                0,
                                2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        new OvertimePolicy.Rules(
                                Duration.ofMinutes(10),
                                Duration.ZERO,
                                Duration.ofMinutes(15),
                                200,
                                1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        new OvertimePolicy.Rules(
                                Duration.ofMinutes(-1),
                                Duration.ZERO,
                                Duration.ofMinutes(15),
                                200,
                                2))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * SC-002, written independently of the class: amount = ceil(max(0, min(end, T, S) − (E + G)) /
     * 15 min) × 200, never negative, never above the cap, and monotonic in the end time.
     */
    @Property(tries = 2000)
    void sc002_theAmountFollowsTheFormulaIsCappedAndGrowsWithTheEnd(
            @ForAll @IntRange(min = 1, max = 480) int bookedMinutes,
            @ForAll @IntRange(min = -60 * 60, max = 20 * 60 * 60) int endSeconds,
            @ForAll @IntRange(min = -1, max = 20 * 60 * 60) int extensionSeconds,
            @ForAll @IntRange(min = -1, max = 20 * 60 * 60) int stopSeconds) {
        Duration extension = extensionSeconds < 0 ? null : Duration.ofSeconds(extensionSeconds);
        Duration stop = stopSeconds < 0 ? null : Duration.ofSeconds(stopSeconds);
        long amount = cents(bookedMinutes, Duration.ofSeconds(endSeconds), extension, stop);

        long t = bookedMinutes * 60L;
        long c = Math.min(endSeconds, t);
        if (stop != null) c = Math.min(c, stopSeconds);
        long g = 600 + (extension != null && extensionSeconds < t ? 900 : 0);
        long late = Math.max(0, c - g);
        long expected = (late + 899) / 900 * 200;
        assertThat(amount).isEqualTo(expected);

        long cap = cents(bookedMinutes, Duration.ofSeconds(t), extension, stop);
        assertThat(amount).isBetween(0L, cap);
        assertThat(cents(bookedMinutes, Duration.ofSeconds(endSeconds + 60), extension, stop))
                .isGreaterThanOrEqualTo(amount);
    }
}
