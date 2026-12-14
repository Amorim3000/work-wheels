package pt.ua.workwheels.reporting.domain;

import java.util.Map;

/**
 * Aggregate measurements for one period and scope. One call, so that every query shares one
 * deadline. Never throws for an unreachable source; answers every {@link MetricKind}.
 */
public interface TechnicalMetricsSource {
    Map<MetricKind, SourceReading> read(MeasurementPeriod period, MetricsScope scope);
}
