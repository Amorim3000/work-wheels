package pt.ua.workwheels.reporting.adapter.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.UUID;
import pt.ua.workwheels.reporting.domain.MetricsScope;
import pt.ua.workwheels.reporting.domain.PlatformHealth;
import pt.ua.workwheels.reporting.domain.TechnicalMetric;
import pt.ua.workwheels.reporting.domain.TechnicalMetricsReport;

/** contracts/technical-metrics-api.md. Never an organization name. */
record TechnicalMetricsResponse(
        Instant from,
        Instant to,
        String period,
        Scope scope,
        @JsonInclude(JsonInclude.Include.NON_NULL) PlatformHealth platformHealth,
        Metric apiLatencyP95,
        Metric errorRate,
        Metric telemetryLagP95) {

    record Scope(String type, @JsonInclude(JsonInclude.Include.NON_NULL) UUID organizationId) {}

    record Metric(
            TechnicalMetric.Status status,
            Double value,
            String unit,
            Long sampleCount,
            boolean sampleCountEstimated,
            Double coverage) {
        static Metric of(TechnicalMetric metric) {
            // Counts come from increase(), which extrapolates: they are estimates.
            return new Metric(
                    metric.status(),
                    metric.value(),
                    metric.unit(),
                    metric.sampleCount(),
                    true,
                    metric.coverage());
        }
    }

    static TechnicalMetricsResponse of(TechnicalMetricsReport report) {
        Scope scope =
                report.scope() instanceof MetricsScope.Organization organization
                        ? new Scope("ORGANIZATION", organization.organizationId())
                        : new Scope("PLATFORM", null);
        return new TechnicalMetricsResponse(
                report.period().from(),
                report.period().to(),
                report.period().preset().name(),
                scope,
                report.platformHealth(),
                Metric.of(report.apiLatencyP95()),
                Metric.of(report.errorRate()),
                Metric.of(report.telemetryLagP95()));
    }
}
