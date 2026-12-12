package pt.ua.workwheels.reporting.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static pt.ua.workwheels.reporting.domain.MetricKind.API_LATENCY_P95;
import static pt.ua.workwheels.reporting.domain.MetricKind.ERROR_RATE;
import static pt.ua.workwheels.reporting.domain.MetricKind.TELEMETRY_LAG_P95;

import java.util.OptionalDouble;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import pt.ua.workwheels.reporting.domain.TechnicalMetric.Status;

/** Oracles from the spec (FR-005 to FR-007) and data-model.md, not from the implementation. */
class AvailabilityPolicyTest {
    private final AvailabilityPolicy policy = new AvailabilityPolicy(100, 0.90);

    private static SourceReading answered(double value, double count, double coverage) {
        return new SourceReading.Answered(OptionalDouble.of(value), count, coverage);
    }

    @Test
    void anUnreachableSourceCarriesNothingButTheUnit() {
        TechnicalMetric metric = policy.evaluate(API_LATENCY_P95, new SourceReading.Unreachable());

        assertThat(metric.status()).isEqualTo(Status.SOURCE_UNAVAILABLE);
        assertThat(metric.value()).isNull();
        assertThat(metric.sampleCount()).isNull();
        assertThat(metric.coverage()).isNull();
        assertThat(metric.unit()).isEqualTo("ms");
    }

    @Test
    void dataThatWasNeverCollectedForTheScopeIsSaidToBeSoAndNotZero() {
        TechnicalMetric metric = policy.evaluate(ERROR_RATE, new SourceReading.NotCollected());

        assertThat(metric.status()).isEqualTo(Status.SCOPE_NOT_COLLECTED);
        assertThat(metric.value()).isNull();
        assertThat(metric.sampleCount()).isNull();
        assertThat(metric.coverage()).isNull();
    }

    @ParameterizedTest
    @CsvSource({
        "99,    0.89, INSUFFICIENT_COVERAGE, 99",
        "99,    0.90, INSUFFICIENT_SAMPLES,  99",
        "99.9,  1,    INSUFFICIENT_SAMPLES,  99",
        "100,   0.90, AVAILABLE,             100",
        "100.7, 1,    AVAILABLE,             100",
        "0,     1,    INSUFFICIENT_SAMPLES,  0",
    })
    void coverageThenSamplesThenValue(double count, double coverage, Status status, long shown) {
        TechnicalMetric metric =
                policy.evaluate(TELEMETRY_LAG_P95, answered(1500, count, coverage));

        assertThat(metric.status()).isEqualTo(status);
        assertThat(metric.sampleCount()).isEqualTo(shown);
        assertThat(metric.coverage()).isEqualTo(coverage);
        assertThat(metric.value()).isEqualTo(status == Status.AVAILABLE ? 1500d : null);
    }

    @ParameterizedTest
    @ValueSource(doubles = {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -0.001})
    void anInvalidValueIsNeverShownButTheCountAndCoverageAre(double value) {
        TechnicalMetric metric = policy.evaluate(API_LATENCY_P95, answered(value, 500, 1));

        assertThat(metric.status()).isEqualTo(Status.SOURCE_UNAVAILABLE);
        assertThat(metric.value()).isNull();
        assertThat(metric.sampleCount()).isEqualTo(500);
        assertThat(metric.coverage()).isEqualTo(1);
    }

    @Test
    void anEmptyValueWithEnoughSamplesIsNotZero() {
        TechnicalMetric metric =
                policy.evaluate(
                        API_LATENCY_P95,
                        new SourceReading.Answered(OptionalDouble.empty(), 500, 1));

        assertThat(metric.status()).isEqualTo(Status.SOURCE_UNAVAILABLE);
        assertThat(metric.value()).isNull();
    }

    @Test
    void anEmptyValueWithNoRequestsReportsTheSampleProblem() {
        TechnicalMetric metric =
                policy.evaluate(
                        ERROR_RATE, new SourceReading.Answered(OptionalDouble.empty(), 0, 1));

        assertThat(metric.status()).isEqualTo(Status.INSUFFICIENT_SAMPLES);
    }

    @Test
    void aRatioAboveOneIsInvalidAndARealZeroOrOneIsNot() {
        assertThat(policy.evaluate(ERROR_RATE, answered(1.2, 500, 1)).status())
                .isEqualTo(Status.SOURCE_UNAVAILABLE);
        assertThat(policy.evaluate(ERROR_RATE, answered(0, 500, 1)).value()).isZero();
        assertThat(policy.evaluate(ERROR_RATE, answered(1, 500, 1)).value()).isEqualTo(1d);
        assertThat(policy.evaluate(API_LATENCY_P95, answered(1.2, 500, 1)).status())
                .isEqualTo(Status.AVAILABLE);
    }

    @Test
    void anAvailableMetricCannotBeBuiltWithoutItsEvidence() {
        assertThatThrownBy(() -> new TechnicalMetric(Status.AVAILABLE, null, "ms", 100L, 1d))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TechnicalMetric(Status.INSUFFICIENT_SAMPLES, 0d, "ms", 1L, 1d))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theThresholdsAreValidated() {
        assertThatThrownBy(() -> new AvailabilityPolicy(0, 0.9))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AvailabilityPolicy(100, 1.1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
