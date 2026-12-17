package pt.ua.workwheels.acceptance;

import io.cucumber.spring.CucumberContextConfiguration;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * Boots the real application on a random port; scenarios talk to it over HTTP, nothing is stubbed.
 */
@CucumberContextConfiguration
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({
    PostgresTestConfiguration.class,
    TestJwtConfiguration.class,
    FleetTestConfiguration.class,
    CucumberSpringConfiguration.AcceptanceClockConfiguration.class
})
public class CucumberSpringConfiguration {
    @TestConfiguration
    static class AcceptanceClockConfiguration {
        @Bean
        @Primary
        Clock acceptanceClock() {
            return Clock.fixed(
                    Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS),
                    ZoneOffset.UTC);
        }
    }
}
