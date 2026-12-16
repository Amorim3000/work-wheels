package pt.ua.workwheels.booking.availability;

import io.micrometer.core.instrument.MockClock;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.support.NoOpTaskScheduler;
import pt.ua.workwheels.support.MutableClock;

/** Business time and the alternatives stopwatch move only when a test moves them. */
@TestConfiguration(proxyBeanMethods = false)
public class AvailabilityTestConfiguration {
    @Bean
    @Primary
    MutableClock testClock() {
        MutableClock clock = new MutableClock();
        clock.set(AvailabilityScenario.NOW);
        return clock;
    }

    /** Replaces Micrometer's monotonic clock, which measures the alternatives budget. */
    @Bean
    MockClock micrometerClock() {
        return new MockClock();
    }

    /**
     * No background jobs. The reassignment sweep would read telemetry, hold a connection and move
     * stored bookings in the middle of a test that asserts exactly those things.
     */
    @Bean
    TaskScheduler taskScheduler() {
        return new NoOpTaskScheduler();
    }
}
