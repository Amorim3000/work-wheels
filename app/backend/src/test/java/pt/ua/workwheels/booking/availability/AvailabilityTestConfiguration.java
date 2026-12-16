package pt.ua.workwheels.booking.availability;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.support.NoOpTaskScheduler;
import pt.ua.workwheels.support.MutableClock;

/** Business time moves only when a test moves it. */
@TestConfiguration(proxyBeanMethods = false)
public class AvailabilityTestConfiguration {
    @Bean
    @Primary
    MutableClock testClock() {
        MutableClock clock = new MutableClock();
        clock.set(AvailabilityScenario.NOW);
        return clock;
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
