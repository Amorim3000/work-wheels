package pt.ua.workwheels.reporting.config;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import pt.ua.workwheels.reporting.adapter.health.ActuatorPlatformHealth;
import pt.ua.workwheels.reporting.adapter.prometheus.PrometheusMetricsSource;
import pt.ua.workwheels.reporting.adapter.web.ApiRequestMetricsFilter;
import pt.ua.workwheels.reporting.application.TechnicalMetricsService;
import pt.ua.workwheels.reporting.domain.AvailabilityPolicy;
import pt.ua.workwheels.reporting.domain.PlatformHealthSource;
import pt.ua.workwheels.reporting.domain.TechnicalMetricsSource;

@Configuration
@EnableConfigurationProperties(TechnicalMetricsProperties.class)
class TechnicalMetricsConfiguration {
    @Bean
    TechnicalMetricsSource technicalMetricsSource(TechnicalMetricsProperties properties) {
        return new PrometheusMetricsSource(
                properties.prometheus().baseUrl(),
                properties.prometheus().timeout(),
                properties.scrapeInterval());
    }

    @Bean
    PlatformHealthSource platformHealthSource(
            HealthEndpoint health, TechnicalMetricsProperties properties) {
        return new ActuatorPlatformHealth(
                () -> health.health().getStatus().getCode(), properties.prometheus().timeout());
    }

    @Bean
    TechnicalMetricsService technicalMetricsService(
            TechnicalMetricsSource source,
            PlatformHealthSource health,
            Clock clock,
            TechnicalMetricsProperties properties) {
        return new TechnicalMetricsService(
                source,
                health,
                new AvailabilityPolicy(properties.minSamples(), properties.minCoverage()),
                clock,
                properties.organizationMetrics());
    }

    /** Ahead of the security chain, so that its refusals are measured too. */
    @Bean
    FilterRegistrationBean<ApiRequestMetricsFilter> apiRequestMetricsFilter(
            MeterRegistry registry, TechnicalMetricsProperties properties) {
        FilterRegistrationBean<ApiRequestMetricsFilter> registration =
                new FilterRegistrationBean<>(
                        new ApiRequestMetricsFilter(registry, properties.organizationMetrics()));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 2);
        return registration;
    }

    /**
     * Coverage marker (research R12): its stored samples prove that Prometheus scraped a release
     * that has the WW-117 meters.
     */
    @Bean
    MeterBinder technicalMetricsInstrumentation() {
        return registry ->
                Gauge.builder("workwheels.technical.metrics.instrumentation", () -> 1)
                        .register(registry);
    }
}
