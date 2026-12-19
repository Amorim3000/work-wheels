package pt.ua.workwheels.booking.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class ReturnTimingTest {
    private static final Instant END = Instant.parse("2026-12-16T10:00:00Z");

    @Test
    void warnsAtFiveMinutesOnlyForTripsLongerThanFifteenMinutes() {
        assertTrue(ReturnTiming.endApproaching(END.minus(Duration.ofMinutes(5)), END, 16));
        assertFalse(ReturnTiming.endApproaching(END.minus(Duration.ofMinutes(5)), END, 15));
        assertFalse(ReturnTiming.endApproaching(END, END, 60));
    }

    @Test
    void returnByIncludesGraceAndOneFullHubExtension() {
        assertEquals(END.plus(Duration.ofMinutes(10)), ReturnTiming.returnBy(END, 10, false));
        assertEquals(END.plus(Duration.ofMinutes(25)), ReturnTiming.returnBy(END, 10, true));
    }

    @Test
    void overtimeStartsStrictlyAfterReturnBy() {
        Instant returnBy = END.plus(Duration.ofMinutes(10));
        assertFalse(ReturnTiming.overtimeRunning(returnBy, returnBy));
        assertTrue(ReturnTiming.overtimeRunning(returnBy.plusMillis(1), returnBy));
    }

    @Test
    void overtimeRemindersStartWithOvertimeAndRepeatEveryFifteenMinutes() {
        Instant returnBy = END.plus(Duration.ofMinutes(10));

        assertTrue(ReturnTiming.currentOvertimeReminder(returnBy, returnBy).isEmpty());
        assertTrue(
                ReturnTiming.currentOvertimeReminder(returnBy.minusSeconds(1), returnBy).isEmpty());
        assertTrue(ReturnTiming.currentOvertimeReminder(returnBy, null).isEmpty());
        assertEquals(
                returnBy,
                ReturnTiming.currentOvertimeReminder(returnBy.plusNanos(1), returnBy)
                        .orElseThrow());
        assertEquals(
                returnBy,
                ReturnTiming.currentOvertimeReminder(
                                returnBy.plus(Duration.ofMinutes(15)).minusNanos(1), returnBy)
                        .orElseThrow());
        assertEquals(
                returnBy.plus(Duration.ofMinutes(15)),
                ReturnTiming.currentOvertimeReminder(
                                returnBy.plus(Duration.ofMinutes(15)), returnBy)
                        .orElseThrow());
        assertEquals(
                returnBy.plus(Duration.ofMinutes(30)),
                ReturnTiming.currentOvertimeReminder(
                                returnBy.plus(Duration.ofMinutes(44)).plusSeconds(59), returnBy)
                        .orElseThrow());
    }
}
