package pt.ua.workwheels.reporting.domain;

/**
 * One number with the evidence behind it. A value exists only when {@code AVAILABLE}; there is no
 * zero default anywhere. {@code sampleCount} and {@code coverage} are null when nothing answered.
 */
public record TechnicalMetric(
        Status status, Double value, String unit, Long sampleCount, Double coverage) {
    public enum Status {
        AVAILABLE,
        SOURCE_UNAVAILABLE,
        INSUFFICIENT_COVERAGE,
        INSUFFICIENT_SAMPLES,
        SCOPE_NOT_COLLECTED
    }

    public TechnicalMetric {
        boolean available = status == Status.AVAILABLE;
        if (available != (value != null)
                || (available && (sampleCount == null || coverage == null))) {
            throw new IllegalArgumentException(
                    "A value, with its evidence, exists exactly when the metric is available");
        }
    }
}
