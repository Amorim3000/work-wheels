package pt.ua.workwheels.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;

class TripStartPolicyPropertiesTest {
    private static final Instant START = Instant.parse("2026-12-14T14:00:00Z");
    private static final Instant DEADLINE = START.plus(Duration.ofMinutes(15));

    @Property(tries = 1000)
    void requestAdmissionMatchesHalfOpenOffset(
            @ForAll @IntRange(min = -900, max = 900) int seconds) {
        Instant requestedAt = START.plusSeconds(seconds);
        assertThat(TripStartPolicy.mayRequest(START, DEADLINE, requestedAt))
                .isEqualTo(seconds >= 0 && seconds < 900);
    }

    @Property(tries = 1000)
    void activationGraceHasAnInclusiveFortyFiveSecondUpperBound(
            @ForAll @IntRange(min = 0, max = 60) int secondsAfterDeadline) {
        Instant requestedAt = DEADLINE.minusNanos(1);
        Instant completionAt = DEADLINE.plusSeconds(secondsAfterDeadline);
        assertThat(TripStartPolicy.mayActivate(requestedAt, DEADLINE, completionAt))
                .isEqualTo(secondsAfterDeadline <= 45);
    }
}
