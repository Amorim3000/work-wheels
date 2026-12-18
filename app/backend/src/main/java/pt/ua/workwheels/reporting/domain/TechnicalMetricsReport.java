package pt.ua.workwheels.reporting.domain;

/** {@code platformHealth} is null for a client manager, who does not receive it. */
public record TechnicalMetricsReport(
        MeasurementPeriod period,
        MetricsScope scope,
        TechnicalMetric apiLatencyP95,
        TechnicalMetric errorRate,
        TechnicalMetric telemetryLagP95,
        PlatformHealth platformHealth) {}
