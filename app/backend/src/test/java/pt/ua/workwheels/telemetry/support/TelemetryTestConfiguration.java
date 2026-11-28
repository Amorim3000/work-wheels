package pt.ua.workwheels.telemetry.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

@TestConfiguration(proxyBeanMethods = false)
public class TelemetryTestConfiguration {
    /**
     * @Primary: the real fleet module is also on the classpath; these tests keep a deterministic
     * stand-in.
     */
    @Bean
    @Primary
    FakeFleet fakeFleet() {
        return new FakeFleet();
    }
}
