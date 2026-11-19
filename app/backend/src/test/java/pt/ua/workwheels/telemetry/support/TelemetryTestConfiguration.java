package pt.ua.workwheels.telemetry.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

@TestConfiguration(proxyBeanMethods = false)
public class TelemetryTestConfiguration {
    @Bean
    FakeFleet fakeFleet() {
        return new FakeFleet();
    }
}
