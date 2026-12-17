package pt.ua.workwheels.acceptance;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Replaces the application clock in the Cucumber context with {@link AcceptanceClock}: system time
 * unless a scenario pins it.
 */
@TestConfiguration
public class AcceptanceClockConfiguration {
    @Bean
    @Primary
    AcceptanceClock acceptanceClock() {
        return new AcceptanceClock();
    }
}
