package pt.ua.workwheels.booking.availability;

import io.micrometer.core.instrument.MockClock;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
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
}
