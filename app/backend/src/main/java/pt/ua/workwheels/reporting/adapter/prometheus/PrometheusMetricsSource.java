package pt.ua.workwheels.reporting.adapter.prometheus;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import pt.ua.workwheels.reporting.adapter.prometheus.PromQueries.Reading;
import pt.ua.workwheels.reporting.domain.MeasurementPeriod;
import pt.ua.workwheels.reporting.domain.MetricKind;
import pt.ua.workwheels.reporting.domain.MetricsScope;
import pt.ua.workwheels.reporting.domain.SourceReading;
import pt.ua.workwheels.reporting.domain.TechnicalMetricsSource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Prometheus instant queries over HTTP, all of one answer in parallel under one deadline (RQ9). A
 * late, failed or unreadable query makes the metrics that need it unreachable; it never becomes a
 * number.
 */
public class PrometheusMetricsSource implements TechnicalMetricsSource {
    private static final Logger log = LoggerFactory.getLogger(PrometheusMetricsSource.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpClient http;
    private final URI endpoint;
    private final Duration timeout;
    private final Duration scrapeInterval;

    /** A blank base URL means no source: every reading is unreachable. */
    public PrometheusMetricsSource(String baseUrl, Duration timeout, Duration scrapeInterval) {
        this.endpoint = endpoint(baseUrl);
        this.timeout = timeout;
        this.scrapeInterval = scrapeInterval;
        this.http =
                HttpClient.newBuilder()
                        .version(HttpClient.Version.HTTP_1_1)
                        .connectTimeout(timeout)
                        .build();
    }

    private static URI endpoint(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            return null;
        }
        int end = baseUrl.length();
        while (end > 0 && baseUrl.charAt(end - 1) == '/') {
            end--;
        }
        URI uri = URI.create(baseUrl.substring(0, end) + "/api/v1/query");
        if (uri.getHost() == null
                || !("http".equalsIgnoreCase(uri.getScheme())
                        || "https".equalsIgnoreCase(uri.getScheme()))) {
            throw new IllegalArgumentException(
                    "The Prometheus URL must be an http(s) URL with a host");
        }
        return uri;
    }

    @Override
    public Map<MetricKind, SourceReading> read(MeasurementPeriod period, MetricsScope scope) {
        Map<Reading, Double> answers =
                endpoint == null
                        ? Map.of()
                        : query(
                                PromQueries.render(period, scope, scrapeInterval),
                                period.to().getEpochSecond());
        Map<MetricKind, SourceReading> readings = new EnumMap<>(MetricKind.class);
        readings.put(
                MetricKind.API_LATENCY_P95,
                reading(answers, Reading.API_P95, 1000, Reading.API_COUNT, Reading.API_COVERAGE));
        readings.put(
                MetricKind.ERROR_RATE,
                reading(answers, Reading.ERROR_RATIO, 1, Reading.API_COUNT, Reading.API_COVERAGE));
        readings.put(
                MetricKind.TELEMETRY_LAG_P95,
                scope instanceof MetricsScope.Platform
                        ? reading(
                                answers,
                                Reading.LAG_P95,
                                1000,
                                Reading.LAG_COUNT,
                                Reading.API_COVERAGE,
                                Reading.MQTT_COVERAGE)
                        : new SourceReading.NotCollected());
        return readings;
    }

    /**
     * An absent key is a query that did not answer; {@code NaN} stands for an empty result, which
     * means "no value" for a value query and zero for a count or coverage.
     */
    private static SourceReading reading(
            Map<Reading, Double> answers,
            Reading valueQuery,
            double toReportedUnit,
            Reading countQuery,
            Reading... coverageQueries) {
        Double value = answers.get(valueQuery);
        Double count = evidence(answers.get(countQuery));
        double coverage = 1;
        for (Reading query : coverageQueries) {
            Double part = evidence(answers.get(query));
            if (part == null) {
                return new SourceReading.Unreachable();
            }
            coverage = Math.min(coverage, part);
        }
        if (value == null || count == null) {
            return new SourceReading.Unreachable();
        }
        return new SourceReading.Answered(
                Double.isNaN(value)
                        ? OptionalDouble.empty()
                        : OptionalDouble.of(value * toReportedUnit),
                count,
                coverage);
    }

    /** A count or coverage that is not a number is an unreadable answer, never zero. */
    private static Double evidence(Double answer) {
        if (answer == null) {
            return null;
        }
        if (Double.isNaN(answer)) {
            return 0d;
        }
        return Double.isFinite(answer) && answer >= 0 ? answer : null;
    }

    private Map<Reading, Double> query(Map<Reading, String> queries, long time) {
        Map<Reading, CompletableFuture<HttpResponse<String>>> pending =
                new EnumMap<>(Reading.class);
        queries.forEach((reading, promql) ->
                pending.put(
                        reading,
                        http.sendAsync(
                                request(promql, time), HttpResponse.BodyHandlers.ofString())));
        awaitAll(List.copyOf(pending.values()));
        Map<Reading, Double> answers = new EnumMap<>(Reading.class);
        pending.forEach((reading, future) -> {
            if (future.isDone() && !future.isCompletedExceptionally()) {
                Double sample = sample(future.join(), reading);
                if (sample != null) {
                    answers.put(reading, sample);
                }
            } else {
                future.cancel(true);
                log.warn("Metrics source did not answer {}", reading);
            }
        });
        return answers;
    }

    private HttpRequest request(String promql, long time) {
        return HttpRequest.newBuilder(
                        URI.create(
                                endpoint
                                        + "?query="
                                        + URLEncoder.encode(promql, StandardCharsets.UTF_8)
                                        + "&time="
                                        + time))
                .timeout(timeout)
                .header("Accept", "application/json")
                .build();
    }

    private void awaitAll(List<CompletableFuture<HttpResponse<String>>> futures) {
        try {
            CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new))
                    .get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (ExecutionException | TimeoutException e) {
            log.debug("At least one metrics query failed or missed the deadline", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Null when the answer cannot be read; NaN when the result is empty. */
    private static Double sample(HttpResponse<String> response, Reading reading) {
        if (response.statusCode() / 100 != 2) {
            log.warn("Metrics source answered {} to {}", response.statusCode(), reading);
            return null;
        }
        try {
            JsonNode body = JSON.readTree(response.body());
            JsonNode result = body.path("data").path("result");
            // Every query aggregates to one instant sample; anything else is not the answer asked.
            if (!"success".equals(body.path("status").asString(""))
                    || !"vector".equals(body.path("data").path("resultType").asString(""))
                    || !result.isArray()
                    || result.size() > 1) {
                return null;
            }
            if (result.isEmpty()) {
                return Double.NaN;
            }
            String text = result.get(0).path("value").path(1).asString("");
            return switch (text) {
                // A value that is literally not a number is invalid, not "empty".
                case "NaN", "+Inf", "Inf" -> Double.POSITIVE_INFINITY;
                case "-Inf" -> Double.NEGATIVE_INFINITY;
                default -> Double.valueOf(text);
            };
        } catch (JacksonException | NumberFormatException e) {
            log.warn("Metrics source sent an unreadable answer to {}", reading);
            return null;
        }
    }
}
