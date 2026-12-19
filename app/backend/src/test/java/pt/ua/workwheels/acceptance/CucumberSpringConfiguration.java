package pt.ua.workwheels.acceptance;

import io.cucumber.spring.CucumberContextConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import pt.ua.workwheels.organization.IdentityProviderDoubles;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.MutableClock;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.PrometheusStub;
import pt.ua.workwheels.support.StripeStub;
import pt.ua.workwheels.support.StubIdentityProvider;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.telemetry.support.MosquittoBroker;

/**
 * Boots the real application on a random port; scenarios talk to it over HTTP. Only the external
 * identity provider and the mail sender are doubles ({@link IdentityProviderDoubles}).
 */
@CucumberContextConfiguration
// WW-90: trips are recorded in this test database from the start of 2025 (FR-006).
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties =
                "work-wheels.reporting.business-kpis.trips-recorded-since=2025-01-01T00:00:00Z")
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class, FleetTestConfiguration.class})
public class CucumberSpringConfiguration implements IdentityProviderDoubles {
    /** WW-87/WW-88: the payment provider; the booking and billing jobs run when a step asks. */
    static final StripeStub STRIPE = new StripeStub();

    @DynamicPropertySource
    static void stripe(DynamicPropertyRegistry registry) {
        registry.add("work-wheels.billing.stripe.secret-key", () -> "sk_test_acceptance");
        registry.add("work-wheels.billing.stripe.base-url", STRIPE::baseUrl);
        registry.add("work-wheels.billing.stub", () -> "true");
        registry.add("workwheels.booking.clock.interval-ms", () -> "3600000");
    }

    /** WW-85: the provider side of a browser sign-in, so that scenarios use the real callback. */
    static final StubIdentityProvider SIGN_IN = new StubIdentityProvider();

    @DynamicPropertySource
    static void signIn(DynamicPropertyRegistry registry) {
        SIGN_IN.register(registry);
    }

    /** WW-117: the stand-in for the Prometheus API. */
    @DynamicPropertySource
    static void prometheus(DynamicPropertyRegistry registry) {
        registry.add("work-wheels.reporting.prometheus.base-url", PrometheusStub::baseUrl);
    }

    /**
     * WW-28: the telemetry ingestion port exists only while a source is enabled, so the suite runs
     * the same test broker as the MQTT integration tests; scenarios call the port directly. Ryuk
     * removes the container when the JVM ends.
     */
    private static final MosquittoBroker BROKER = new MosquittoBroker().start();

    @DynamicPropertySource
    static void mqtt(DynamicPropertyRegistry registry) {
        registry.add("work-wheels.telemetry.mqtt.enabled", () -> "true");
        registry.add("work-wheels.telemetry.mqtt.broker-uri", BROKER::uri);
    }

    /** Follows the system clock unless a scenario sets it (WW-29 boundaries are exact minutes). */
    @TestConfiguration(proxyBeanMethods = false)
    static class ScenarioClock {
        @Bean
        @Primary
        MutableClock scenarioClock() {
            return new MutableClock();
        }
    }
}
