package pt.ua.workwheels.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class TripStartPolicyTest {
    private static final Instant START = Instant.parse("2026-12-14T14:00:00Z");
    private static final Instant DEADLINE = Instant.parse("2026-12-14T14:15:00Z");
    private static final Duration GRACE = Duration.ofSeconds(45);

    @Test
    void requestWindowIsHalfOpenAndUsesStoredDeadline() {
        assertThat(TripStartPolicy.mayRequest(START, DEADLINE, START.minusNanos(1))).isFalse();
        assertThat(TripStartPolicy.mayRequest(START, DEADLINE, START)).isTrue();
        assertThat(TripStartPolicy.mayRequest(START, DEADLINE, DEADLINE.minusNanos(1))).isTrue();
        assertThat(TripStartPolicy.mayRequest(START, DEADLINE, DEADLINE)).isFalse();
    }

    @Test
    void admittedRequestMayFinishAtDeadlineOrWithinFortyFiveSeconds() {
        assertThat(TripStartPolicy.mayActivate(START, DEADLINE, DEADLINE)).isTrue();
        assertThat(TripStartPolicy.mayActivate(START, DEADLINE, DEADLINE.plus(GRACE))).isTrue();
        assertThat(TripStartPolicy.mayActivate(START, DEADLINE, DEADLINE.plus(GRACE).plusNanos(1)))
                .isFalse();
    }

    @Test
    void requestAdmittedAtDeadlineDoesNotGetGrace() {
        assertThat(TripStartPolicy.mayActivate(DEADLINE, DEADLINE, DEADLINE)).isFalse();
        assertThat(TripStartPolicy.mayActivate(DEADLINE, DEADLINE, DEADLINE.plusSeconds(1)))
                .isFalse();
    }

    @Test
    void noShowWaitsOnlyForAnAdmittedOperationStillWithinGrace() {
        assertThat(TripStartPolicy.shouldReleaseNoShow(DEADLINE, null, DEADLINE.minusSeconds(1)))
                .isFalse();
        assertThat(TripStartPolicy.shouldReleaseNoShow(DEADLINE, null, DEADLINE)).isTrue();
        assertThat(TripStartPolicy.shouldReleaseNoShow(DEADLINE, START, DEADLINE)).isFalse();
        assertThat(TripStartPolicy.shouldReleaseNoShow(DEADLINE, START, DEADLINE.plus(GRACE)))
                .isFalse();
        assertThat(
                        TripStartPolicy.shouldReleaseNoShow(
                                DEADLINE, START, DEADLINE.plus(GRACE).plusNanos(1)))
                .isTrue();
        assertThat(TripStartPolicy.shouldReleaseNoShow(DEADLINE, DEADLINE, DEADLINE)).isTrue();
    }

    @Test
    void storedShortBookingDeadlineWinsOverNominalNoShow() {
        Instant shortBookingEnd = START.plus(Duration.ofMinutes(10));
        assertThat(TripStartPolicy.mayRequest(START, shortBookingEnd, shortBookingEnd)).isFalse();
        assertThat(
                        TripStartPolicy.mayActivate(
                                START, shortBookingEnd, shortBookingEnd.plusSeconds(45)))
                .isTrue();
    }
}
