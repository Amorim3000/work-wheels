package pt.ua.workwheels.reporting.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * WW-117 under {@code work-wheels.reporting}. {@code organizationMetrics} stays false until XD-18
 * (the ADR 0008 amendment and AC5/AC6) is approved: no organization label, and no organization
 * figures. The thresholds are configuration, not code (RQ2, RQ11).
 *
 * @param scrapeInterval must equal the one in app/monitoring/prometheus.yml (coverage formula)
 */
@ConfigurationProperties("work-wheels.reporting")
public record TechnicalMetricsProperties(
        @DefaultValue Prometheus prometheus,
        @DefaultValue("100") long minSamples,
        @DefaultValue("0.90") double minCoverage,
        @DefaultValue("PT15S") Duration scrapeInterval,
        @DefaultValue("false") boolean organizationMetrics) {

    /** No default base URL: without a source every value is unavailable. */
    public record Prometheus(
            @DefaultValue("") String baseUrl, @DefaultValue("500ms") Duration timeout) {}
}
