package pt.ua.workwheels.reporting;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.client.MappingBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import pt.ua.workwheels.reporting.adapter.prometheus.PrometheusMetricsSource;
import pt.ua.workwheels.reporting.domain.AvailabilityPolicy;
import pt.ua.workwheels.reporting.domain.MeasurementPeriod;
import pt.ua.workwheels.reporting.domain.MetricKind;
import pt.ua.workwheels.reporting.domain.MetricsScope;
import pt.ua.workwheels.reporting.domain.SourceReading;
import pt.ua.workwheels.reporting.domain.TechnicalMetric;
import pt.ua.workwheels.reporting.domain.TechnicalMetric.Status;

/**
 * HTTP behaviour and the mapping to states, against a stub of the Prometheus API. What the
 * expressions compute is proved by promtool, not here. States come from the real policy.
 */
class PrometheusMetricsSourceTest {
    @RegisterExtension
    static final WireMockExtension PROMETHEUS =
            WireMockExtension.newInstance().options(options().dynamicPort()).build();

    private static final MeasurementPeriod HOUR =
            MeasurementPeriod.of("PT1H", Instant.parse("2026-12-07T10:00:00Z"));
    private static final MetricKind API = MetricKind.API_LATENCY_P95;
    private static final MetricKind ERRORS = MetricKind.ERROR_RATE;
    private static final MetricKind LAG = MetricKind.TELEMETRY_LAG_P95;

    /** The first request of a JVM pays for class loading; do not charge it to a test's budget. */
    @BeforeAll
    static void warmUp() {
        PROMETHEUS.stubFor(get(urlPathEqualTo("/api/v1/query")).willReturn(vector("1")));
        source().read(HOUR, new MetricsScope.Platform());
    }

    private static PrometheusMetricsSource source() {
        return new PrometheusMetricsSource(
                PROMETHEUS.baseUrl(), Duration.ofMillis(500), Duration.ofSeconds(15));
    }

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder vector(
            String value) {
        String result =
                value == null ? "[]" : "[{\"metric\":{},\"value\":[1796637600,\"" + value + "\"]}]";
        return aResponse()
                .withHeader("Content-Type", "application/json")
                .withBody(
                        "{\"status\":\"success\",\"data\":{\"resultType\":\"vector\",\"result\":"
                                + result
                                + "}}");
    }

    private static MappingBuilder query(String fragment) {
        return get(urlPathEqualTo("/api/v1/query"))
                .withQueryParam("query", WireMock.containing(fragment));
    }

    private static void healthy() {
        stub("", "1000");
        stub("histogram_quantile", "0.25");
        stub("server_error", "0.01");
        stub("clamp_max", "1");
    }

    /** Later stubs win, as WireMock orders them. */
    private static void stub(String fragment, String value) {
        PROMETHEUS.stubFor(query(fragment).willReturn(vector(value)));
    }

    private static TechnicalMetric metric(
            Map<MetricKind, SourceReading> readings, MetricKind kind) {
        return new AvailabilityPolicy(100, 0.9).evaluate(kind, readings.get(kind));
    }

    private static Map<MetricKind, SourceReading> read() {
        return source().read(HOUR, new MetricsScope.Platform());
    }

    /**
     * Every query is an aggregation: two series, or a range vector, is not the answer asked for.
     */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"status\":\"success\",\"data\":{\"resultType\":\"vector\",\"result\":["
                        + "{\"value\":[1,\"0.25\"]},{\"value\":[1,\"0.5\"]}]}}",
                "{\"status\":\"success\",\"data\":{\"resultType\":\"matrix\",\"result\":["
                        + "{\"value\":[1,\"0.25\"]}]}}"
            })
    void anAnswerOfTheWrongShapeIsNotAValue(String body) {
        healthy();
        PROMETHEUS.stubFor(
                query("histogram_quantile")
                        .willReturn(
                                aResponse()
                                        .withHeader("Content-Type", "application/json")
                                        .withBody(body)));

        assertThat(read().get(MetricKind.API_LATENCY_P95))
                .isInstanceOf(SourceReading.Unreachable.class);
    }

    @Test
    void secondsBecomeMillisecondsAndTheRatioStaysARatio() {
        healthy();

        Map<MetricKind, SourceReading> readings = read();

        assertThat(metric(readings, API).value()).isEqualTo(250);
        assertThat(metric(readings, ERRORS).value()).isEqualTo(0.01);
        assertThat(metric(readings, LAG).value()).isEqualTo(250);
        assertThat(metric(readings, API).sampleCount()).isEqualTo(1000);
        PROMETHEUS.verify(
                com.github.tomakehurst.wiremock.client.WireMock.moreThanOrExactly(7),
                com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor(
                                urlPathEqualTo("/api/v1/query"))
                        .withQueryParam("time", WireMock.equalTo("1796637600")));
    }

    @ParameterizedTest
    @CsvSource(
            nullValues = "empty",
            value = {
                "NaN,   SOURCE_UNAVAILABLE",
                "+Inf,  SOURCE_UNAVAILABLE",
                "-Inf,  SOURCE_UNAVAILABLE",
                "-0.5,  SOURCE_UNAVAILABLE",
                "oops,  SOURCE_UNAVAILABLE",
                "empty, SOURCE_UNAVAILABLE",
            })
    void anInvalidOrMissingValueIsNeverAZero(String value, Status status) {
        healthy();
        stub("histogram_quantile", value);

        TechnicalMetric latency = metric(read(), API);

        assertThat(latency.status()).isEqualTo(status);
        assertThat(latency.value()).isNull();
    }

    @Test
    void anEmptyCountIsZeroSamplesAndAnEmptyCoverageIsNoCoverage() {
        healthy();
        stub("telemetry_lag_seconds_count", null);
        assertThat(metric(read(), LAG).status()).isEqualTo(Status.INSUFFICIENT_SAMPLES);
        assertThat(metric(read(), LAG).sampleCount()).isZero();

        stub("telemetry_mqtt_subscribed", null);
        assertThat(metric(read(), LAG).status()).isEqualTo(Status.INSUFFICIENT_COVERAGE);
        assertThat(metric(read(), API).status()).isEqualTo(Status.AVAILABLE);
    }

    @Test
    void anInvalidCountIsNotAZero() {
        healthy();
        stub("workwheels_api_requests_seconds_count{job=\"backend\"}[3600s])) or", "NaN");

        assertThat(metric(read(), API).status()).isEqualTo(Status.SOURCE_UNAVAILABLE);
        assertThat(metric(read(), API).sampleCount()).isNull();
    }

    @Test
    void oneFailedQueryOnlyHidesTheMetricsThatNeedIt() {
        healthy();
        PROMETHEUS.stubFor(
                query("telemetry_lag_seconds_bucket").willReturn(aResponse().withStatus(500)));

        Map<MetricKind, SourceReading> readings = read();

        assertThat(metric(readings, LAG).status()).isEqualTo(Status.SOURCE_UNAVAILABLE);
        assertThat(metric(readings, API).status()).isEqualTo(Status.AVAILABLE);
        assertThat(metric(readings, ERRORS).status()).isEqualTo(Status.AVAILABLE);
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {"200|not json", "200|{\"status\":\"error\"}", "503|{}"})
    void errorsAndUnreadableAnswersAreUnavailable(int code, String body) {
        PROMETHEUS.stubFor(
                get(urlPathEqualTo("/api/v1/query"))
                        .willReturn(aResponse().withStatus(code).withBody(body)));

        assertThat(read().values()).allMatch(SourceReading.Unreachable.class::isInstance);
    }

    @Test
    void aBrokenConnectionIsUnavailable() {
        PROMETHEUS.stubFor(
                get(urlPathEqualTo("/api/v1/query"))
                        .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        assertThat(read().values()).allMatch(SourceReading.Unreachable.class::isInstance);
    }

    @Test
    void oneDeadlineCoversEveryQueryTogether() {
        healthy();
        PROMETHEUS.stubFor(
                query("telemetry_lag_seconds_count")
                        .willReturn(vector("1000").withFixedDelay(3000)));
        long start = System.nanoTime();

        Map<MetricKind, SourceReading> readings = read();

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(1500));
        assertThat(metric(readings, LAG).status()).isEqualTo(Status.SOURCE_UNAVAILABLE);
        assertThat(metric(readings, API).status()).isEqualTo(Status.AVAILABLE);
    }

    @Test
    void whenEveryQueryHangsTheWholeReadStillEndsAtOneDeadline() {
        PROMETHEUS.stubFor(
                com.github.tomakehurst.wiremock.client.WireMock.any(
                                com.github.tomakehurst.wiremock.client.WireMock.anyUrl())
                        .willReturn(vector("1000").withFixedDelay(3000)));
        long start = System.nanoTime();

        Map<MetricKind, SourceReading> readings = read();

        // Seven queries with a 500 ms allowance each, one after the other, would take 3.5 s.
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(1500));
        assertThat(readings.values()).allMatch(SourceReading.Unreachable.class::isInstance);
    }

    @Test
    void withoutABaseUrlNothingIsReachable() {
        Map<MetricKind, SourceReading> readings =
                new PrometheusMetricsSource("", Duration.ofMillis(500), Duration.ofSeconds(15))
                        .read(HOUR, new MetricsScope.Platform());

        assertThat(readings.values()).allMatch(SourceReading.Unreachable.class::isInstance);
    }

    @Test
    void anOrganizationIsAskedForByIdAndHasNoLagYet() {
        healthy();
        UUID organization = UUID.randomUUID();

        Map<MetricKind, SourceReading> readings =
                source().read(HOUR, new MetricsScope.Organization(organization));

        assertThat(readings.get(LAG)).isInstanceOf(SourceReading.NotCollected.class);
        PROMETHEUS.verify(
                com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor(
                                urlPathEqualTo("/api/v1/query"))
                        .withQueryParam(
                                "query",
                                WireMock.containing("organization=\"" + organization + "\"")));
    }

    /** Without a scheme every request would throw, and the whole panel answer 500. */
    @ParameterizedTest
    @ValueSource(strings = {"prometheus:9090", "ftp://prometheus:9090", "http:///no-host"})
    void aBaseUrlThatIsNotHttpStopsTheStart(String baseUrl) {
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                        new PrometheusMetricsSource(
                                baseUrl, Duration.ofMillis(500), Duration.ofSeconds(15)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
