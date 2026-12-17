package pt.ua.workwheels.reporting.adapter.prometheus;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import pt.ua.workwheels.reporting.domain.MeasurementPeriod;
import pt.ua.workwheels.reporting.domain.MetricsScope;

/**
 * The published PromQL (contracts/metrics-source-port.md), proved by
 * app/monitoring/technical-metrics.test.yml. Only a preset length and a {@link java.util.UUID} are
 * ever rendered into a query: no request text.
 */
public final class PromQueries {
    public enum Reading {
        API_P95,
        API_COUNT,
        ERROR_RATIO,
        LAG_P95,
        LAG_COUNT,
        API_COVERAGE,
        MQTT_COVERAGE
    }

    private PromQueries() {}

    /**
     * For one organization there are no telemetry lag queries: the lag series carry no organization
     * yet (the fleet contract of T003 is not agreed).
     */
    public static Map<Reading, String> render(
            MeasurementPeriod period, MetricsScope scope, Duration scrapeInterval) {
        String range = "[" + period.rangeSeconds() + "s]";
        String job = "job=\"backend\"";
        String api =
                scope instanceof MetricsScope.Organization organization
                        ? job + ",organization=\"" + organization.organizationId() + "\""
                        : job;
        String requests = "workwheels_api_requests_seconds";
        String total = "sum(increase(" + requests + "_count{" + api + "}" + range + "))";
        Map<Reading, String> queries = new LinkedHashMap<>();
        queries.put(Reading.API_P95, p95(requests, api, range));
        queries.put(Reading.API_COUNT, total + " or vector(0)");
        queries.put(
                Reading.ERROR_RATIO,
                "(sum(increase("
                        + requests
                        + "_count{"
                        + api
                        + ",server_error=\"true\"}"
                        + range
                        + ")) or vector(0)) / "
                        + total);
        if (scope instanceof MetricsScope.Platform) {
            queries.put(Reading.LAG_P95, p95("telemetry_lag_seconds", job, range));
            queries.put(
                    Reading.LAG_COUNT,
                    "sum(increase(telemetry_lag_seconds_count{"
                            + job
                            + "}"
                            + range
                            + ")) or vector(0)");
        }
        queries.put(
                Reading.API_COVERAGE,
                coverage(
                        "count_over_time",
                        "workwheels_technical_metrics_instrumentation",
                        period,
                        scrapeInterval));
        if (scope instanceof MetricsScope.Platform) {
            queries.put(
                    Reading.MQTT_COVERAGE,
                    coverage("sum_over_time", "telemetry_mqtt_subscribed", period, scrapeInterval));
        }
        return queries;
    }

    private static String p95(String meter, String selector, String range) {
        return "histogram_quantile(0.95, sum by (le) (increase("
                + meter
                + "_bucket{"
                + selector
                + "}"
                + range
                + ")))";
    }

    private static String coverage(
            String function, String series, MeasurementPeriod period, Duration scrapeInterval) {
        // Per instance first (a release changes the tags, not the instance), then the worst
        // instance: two instances are never added up into one full period.
        return "clamp_max(min(sum by (instance) ("
                + function
                + "("
                + series
                + "{job=\"backend\"}["
                + period.rangeSeconds()
                + "s]))) * "
                + scrapeInterval.toSeconds()
                + " / "
                + period.rangeSeconds()
                + ", 1) or vector(0)";
    }
}
