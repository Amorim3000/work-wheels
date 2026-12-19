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

    /** Q88-9: one reminder per started 15 minutes of overtime, never ahead of the clock. */
    @Property(tries = 1000)
    void overtimeReminderIsTheLatestFifteenMinuteMarkSinceReturnBy(
            @ForAll @LongRange(min = -1_000_000_000L, max = 1_000_000_000L) long epochSecond,
            @ForAll @LongRange(min = 1, max = 48L * 3_600_000_000_000L) long nanosLate) {
        Instant returnBy = Instant.ofEpochSecond(epochSecond);
        Instant now = returnBy.plusNanos(nanosLate);

        Instant reminder = ReturnTiming.currentOvertimeReminder(now, returnBy).orElseThrow();

        assertFalse(reminder.isBefore(returnBy));
        assertFalse(reminder.isAfter(now));
        assertTrue(Duration.between(reminder, now).compareTo(Duration.ofMinutes(15)) < 0);
        assertEquals(0, Duration.between(returnBy, reminder).toNanos() % 900_000_000_000L);
    }

    @Property(tries = 500)
    void overtimeRemindersNeverGoBackAndChangeOnlyAtFifteenMinuteMarks(
            @ForAll @LongRange(min = 1, max = 24L * 3_600_000_000_000L) long earlierNanos,
            @ForAll @LongRange(min = 0, max = 3_600_000_000_000L) long laterBy) {
        Instant returnBy = Instant.parse("2026-12-17T10:10:00Z");
        Instant earlier = returnBy.plusNanos(earlierNanos);
        Instant later = earlier.plusNanos(laterBy);

        Instant first = ReturnTiming.currentOvertimeReminder(earlier, returnBy).orElseThrow();
        Instant second = ReturnTiming.currentOvertimeReminder(later, returnBy).orElseThrow();

        assertFalse(second.isBefore(first));
        boolean crossedMark = !later.isBefore(first.plus(Duration.ofMinutes(15)));
        assertEquals(crossedMark, !second.equals(first));
    }
}
