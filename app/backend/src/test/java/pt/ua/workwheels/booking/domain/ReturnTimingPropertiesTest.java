package pt.ua.workwheels.booking.domain;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.time.Instant;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.LongRange;

class ReturnTimingPropertiesTest {
    @Property(tries = 500)
    void fullHubExtensionAddsExactlyFifteenMinutes(
            @ForAll @LongRange(min = -1_000_000_000L, max = 1_000_000_000L) long epochSecond,
            @ForAll @LongRange(min = 0, max = 180) long graceMinutes) {
        Instant end = Instant.ofEpochSecond(epochSecond);
        Instant ordinary = ReturnTiming.returnBy(end, graceMinutes, false);
        Instant extended = ReturnTiming.returnBy(end, graceMinutes, true);

        assertEquals(Duration.ofMinutes(15), Duration.between(ordinary, extended));
        assertEquals(end.plus(Duration.ofMinutes(graceMinutes)), ordinary);
    }

    @Property(tries = 300)
    void overtimeStartsOnlyAfterTheFrozenReturnBy(
            @ForAll @LongRange(min = -1_000_000_000L, max = 1_000_000_000L) long epochSecond,
            @ForAll @LongRange(min = 0, max = 120) long minutesAfter) {
        Instant returnBy = Instant.ofEpochSecond(epochSecond);

        assertFalse(ReturnTiming.overtimeRunning(returnBy, returnBy));
        assertEquals(
                minutesAfter > 0,
                ReturnTiming.overtimeRunning(
                        returnBy.plus(Duration.ofMinutes(minutesAfter)), returnBy));
    }
}
