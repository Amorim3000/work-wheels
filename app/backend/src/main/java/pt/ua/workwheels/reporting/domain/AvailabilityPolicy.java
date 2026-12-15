package pt.ua.workwheels.reporting.domain;

import pt.ua.workwheels.reporting.domain.TechnicalMetric.Status;

/**
 * Turns a reading into a state, in the order of data-model.md: unreachable, coverage (RQ11), sample
 * count (RQ2), invalid value, available. Missing data is never zero and never healthy.
 */
public final class AvailabilityPolicy {
    private final long minSamples;
    private final double minCoverage;

    public AvailabilityPolicy(long minSamples, double minCoverage) {
        if (minSamples < 1 || !(minCoverage > 0 && minCoverage <= 1)) {
            throw new IllegalArgumentException(
                    "min-samples must be at least 1 and min-coverage in (0, 1]");
        }
        this.minSamples = minSamples;
        this.minCoverage = minCoverage;
    }

    public TechnicalMetric evaluate(MetricKind kind, SourceReading reading) {
        return switch (reading) {
            case SourceReading.Unreachable ignored ->
                    without(kind, Status.SOURCE_UNAVAILABLE, null, null);
            case SourceReading.NotCollected ignored ->
                    without(kind, Status.SCOPE_NOT_COLLECTED, null, null);
            case SourceReading.Answered answered -> evaluate(kind, answered);
        };
    }

    private TechnicalMetric evaluate(MetricKind kind, SourceReading.Answered answered) {
        long samples = (long) Math.floor(answered.sampleCount());
        double coverage = answered.coverage();
        if (coverage < minCoverage) {
            return without(kind, Status.INSUFFICIENT_COVERAGE, samples, coverage);
        }
        if (samples < minSamples) {
            return without(kind, Status.INSUFFICIENT_SAMPLES, samples, coverage);
        }
        double value = answered.value().orElse(Double.NaN);
        if (!Double.isFinite(value) || value < 0 || (kind == MetricKind.ERROR_RATE && value > 1)) {
            return without(kind, Status.SOURCE_UNAVAILABLE, samples, coverage);
        }
        return new TechnicalMetric(Status.AVAILABLE, value, kind.unit(), samples, coverage);
    }

    private static TechnicalMetric without(
            MetricKind kind, Status status, Long samples, Double coverage) {
        return new TechnicalMetric(status, null, kind.unit(), samples, coverage);
    }
}
