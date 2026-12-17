package pt.ua.workwheels.maintenance.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * BR16 and decision D1 (WW-116). Expected values come from the approved defaults (P1 4 h, P2 24 h,
 * P3 72 h) and from the 25% rule, never from the implementation.
 */
class SlaPolicyTest {
    private static final Instant CREATED = Instant.parse("2026-12-07T09:00:00Z");

    @ParameterizedTest
    @CsvSource({"P1,4", "P2,24", "P3,72"})
    void br16DeadlineIsCreationTimePlusTheSlaOfThePriority(String priority, long hours) {
        Instant deadline = SlaPolicy.defaults().deadline(Priority.valueOf(priority), CREATED);

        assertThat(deadline).isEqualTo(CREATED.plus(Duration.ofHours(hours)));
    }

    @Test
    void br16P1BoundaryIsFourHoursNotFive() {
        Instant deadline = SlaPolicy.defaults().deadline(Priority.P1, CREATED);

        assertThat(deadline).isEqualTo(Instant.parse("2026-12-07T13:00:00Z"));
        assertThat(deadline).isNotEqualTo(Instant.parse("2026-12-07T14:00:00Z"));
    }

    @Test
    void br16HoursAreAClientContractTermSoTheyCanBeConfigured() {
        SlaPolicy contract =
                new SlaPolicy(Duration.ofHours(2), Duration.ofHours(10), Duration.ofHours(20));

        assertThat(contract.deadline(Priority.P1, CREATED)).isEqualTo(CREATED.plusSeconds(7_200));
        assertThat(contract.deadline(Priority.P2, CREATED)).isEqualTo(CREATED.plusSeconds(36_000));
        assertThat(contract.deadline(Priority.P3, CREATED)).isEqualTo(CREATED.plusSeconds(72_000));
    }

    @Test
    void aZeroOrNegativeSlaIsRejected() {
        assertThatThrownBy(() ->
                        new SlaPolicy(Duration.ZERO, Duration.ofHours(24), Duration.ofHours(72)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        new SlaPolicy(
                                Duration.ofHours(4), Duration.ofHours(-1), Duration.ofHours(72)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // D1: near deadline = remaining time at or below `fraction` of the SLA window. P1 window is 4
    // h,
    // so at 25% the threshold is exactly 1 h before the deadline.

    @Test
    void d1ExactlyOneHourBeforeAP1DeadlineIsNear() {
        Instant deadline = CREATED.plus(Duration.ofHours(4));
        Instant now = deadline.minus(Duration.ofHours(1));

        assertThat(SlaPolicy.isNearDeadline(CREATED, deadline, now, 0.25)).isTrue();
    }

    @Test
    void d1OneSecondBeforeTheThresholdIsNotYetNear() {
        Instant deadline = CREATED.plus(Duration.ofHours(4));
        Instant now = deadline.minus(Duration.ofHours(1)).minusSeconds(1);

        assertThat(SlaPolicy.isNearDeadline(CREATED, deadline, now, 0.25)).isFalse();
    }

    @Test
    void d1ATicketPastItsDeadlineIsStillFlagged() {
        Instant deadline = CREATED.plus(Duration.ofHours(4));

        assertThat(SlaPolicy.isNearDeadline(CREATED, deadline, deadline.plusSeconds(60), 0.25))
                .isTrue();
    }

    @Test
    void d1TheThresholdScalesWithTheWindowSoAP3TicketIsNearEighteenHoursBeforeItsDeadline() {
        Instant deadline = CREATED.plus(Duration.ofHours(72));

        assertThat(
                        SlaPolicy.isNearDeadline(
                                CREATED, deadline, deadline.minus(Duration.ofHours(18)), 0.25))
                .isTrue();
        assertThat(
                        SlaPolicy.isNearDeadline(
                                CREATED, deadline, deadline.minus(Duration.ofHours(19)), 0.25))
                .isFalse();
    }

    @Test
    void d1ChangingTheFractionChangesTheRuleWithoutTouchingTheCode() {
        Instant deadline = CREATED.plus(Duration.ofHours(4));
        Instant now = deadline.minus(Duration.ofMinutes(90));

        assertThat(SlaPolicy.isNearDeadline(CREATED, deadline, now, 0.25)).isFalse();
        assertThat(SlaPolicy.isNearDeadline(CREATED, deadline, now, 0.5)).isTrue();
    }

    @Test
    void d1AZeroFractionFlagsOnlyOverdueTickets() {
        Instant deadline = CREATED.plus(Duration.ofHours(4));

        assertThat(SlaPolicy.isNearDeadline(CREATED, deadline, deadline.minusSeconds(1), 0.0))
                .isFalse();
        assertThat(SlaPolicy.isNearDeadline(CREATED, deadline, deadline, 0.0)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(doubles = {-0.01, 1.01, Double.NaN})
    void aFractionOutsideZeroToOneIsRejected(double fraction) {
        Instant deadline = CREATED.plus(Duration.ofHours(4));

        assertThatThrownBy(() -> SlaPolicy.isNearDeadline(CREATED, deadline, CREATED, fraction))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
