package pt.ua.workwheels.acceptance;

import io.cucumber.spring.CucumberContextConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import pt.ua.workwheels.organization.IdentityProviderDoubles;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.PrometheusStub;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * Boots the real application on a random port; scenarios talk to it over HTTP. Only the external
 * identity provider and the mail sender are doubles ({@link IdentityProviderDoubles}).
 */
@CucumberContextConfiguration
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class, FleetTestConfiguration.class})
public class CucumberSpringConfiguration implements IdentityProviderDoubles {
    /** WW-117: the stand-in for the Prometheus API. */
    @DynamicPropertySource
    static void prometheus(DynamicPropertyRegistry registry) {
        registry.add("work-wheels.reporting.prometheus.base-url", PrometheusStub::baseUrl);
    }
}
