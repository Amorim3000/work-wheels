package pt.ua.workwheels.support;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** The application clock, stopped and moved by the test. It starts at the real time. */
public final class TestClock extends Clock {
    /** Shared by every context of the JVM, so a restarted application keeps the same time. */
    public static final TestClock INSTANCE = new TestClock();

    private volatile Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);

    private TestClock() {}

    public void reset() {
        now = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    public void set(Instant instant) {
        now = instant;
    }

    public void advance(Duration duration) {
        now = now.plus(duration);
    }

    @Override
    public Instant instant() {
        return now;
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return Clock.fixed(now, zone);
    }

    @TestConfiguration(proxyBeanMethods = false)
    public static class Configuration {
        @Bean
        @Primary
        Clock movableTestClock() {
            return INSTANCE;
        }
    }
}
