package pt.ua.workwheels.acceptance;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Application clock of the Cucumber context. It follows system time, so scenarios that seed data
 * with {@code Instant.now()} or the database {@code now()} keep their meaning. A scenario that
 * needs exact time boundaries pins it with {@link #pin()}; {@link #release()} runs after every
 * scenario, so a pinned instant never leaks into the next scenario.
 */
public final class AcceptanceClock extends Clock {
    private final AtomicReference<Instant> pinned;
    private final ZoneId zone;

    AcceptanceClock() {
        this(new AtomicReference<>(), ZoneOffset.UTC);
    }

    private AcceptanceClock(AtomicReference<Instant> pinned, ZoneId zone) {
        this.pinned = pinned;
        this.zone = zone;
    }

    /** Fixes the clock at the current system instant and returns it. */
    public Instant pin() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        pinned.set(now);
        return now;
    }

    /** Returns the clock to system time. */
    public void release() {
        pinned.set(null);
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public Clock withZone(ZoneId newZone) {
        if (zone.equals(newZone)) {
            return this;
        }
        return new AcceptanceClock(pinned, newZone);
    }

    @Override
    public Instant instant() {
        Instant fixed = pinned.get();
        return fixed != null ? fixed : Instant.now();
    }
}
