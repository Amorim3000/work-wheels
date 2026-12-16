package pt.ua.workwheels.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static pt.ua.workwheels.reporting.TechnicalMetricsClient.METRICS;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.PrometheusStub;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/**
 * WW-117 through the real security chain, over HTTP, with the organization scope in its default,
 * unapproved state (XD-18): no organization label and no organization figures.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "management.endpoints.web.exposure.include=health,info,metrics,prometheus",
            "management.prometheus.metrics.export.enabled=true",
            "spring.test.metrics.export=true"
        })
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class, FleetTestConfiguration.class})
class TechnicalMetricsApiIT {
    @LocalServerPort private int port;

    @DynamicPropertySource
    static void prometheus(DynamicPropertyRegistry registry) {
        registry.add("work-wheels.reporting.prometheus.base-url", PrometheusStub::baseUrl);
    }

    @Autowired
    private org.springframework.boot.health.actuate.endpoint.HealthEndpoint healthEndpoint;

    @BeforeEach
    void healthy() {
        PrometheusStub.healthy();
        // The first aggregated health of a cold JVM can take longer than the endpoint allows it,
        // and
        // it then honestly answers UNKNOWN. These tests are about who sees the verdict.
        healthEndpoint.health();
    }

    private HttpResponse<String> get(String path, String token) throws Exception {
        return TechnicalMetricsClient.get(port, path, token);
    }

    private static <T> T read(HttpResponse<String> response, String path) {
        return JsonPath.read(response.body(), path);
    }

    static Stream<String> platformCallers() {
        return Stream.of(
                TestTokens.fleetManager(),
                TestTokens.admin(),
                TestTokens.token("ines.duarte", "work-wheels-fleet-manager", "work-wheels-admin"));
    }

    @ParameterizedTest
    @MethodSource("platformCallers")
    void operatorsAndAdminsSeeThePlatformWithItsHealth(String token) throws Exception {
        HttpResponse<String> response = get(METRICS + "?period=PT24H", token);

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat((String) read(response, "$.period")).isEqualTo("PT24H");
        assertThat((String) read(response, "$.scope.type")).isEqualTo("PLATFORM");
        assertThat((String) read(response, "$.apiLatencyP95.status")).isEqualTo("AVAILABLE");
        assertThat((Double) read(response, "$.apiLatencyP95.value")).isEqualTo(250d);
        assertThat((Integer) read(response, "$.errorRate.sampleCount")).isEqualTo(1000);
        assertThat((Boolean) read(response, "$.errorRate.sampleCountEstimated")).isTrue();
        assertThat((Double) read(response, "$.telemetryLagP95.value")).isEqualTo(250d);
        // The same verdict as the backend's own aggregated indicator.
        String health = read(get("/actuator/health", null), "$.status");
        assertThat((String) read(response, "$.platformHealth"))
                .isEqualTo(health.equals("UP") ? "UP" : "DOWN");
    }

    @Test
    void theHealthDoesNotDependOnPrometheus() throws Exception {
        String before = read(get(METRICS, TestTokens.fleetManager()), "$.platformHealth");
        PrometheusStub.down();

        HttpResponse<String> response = get(METRICS, TestTokens.fleetManager());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat((String) read(response, "$.platformHealth")).isEqualTo(before);
        for (String metric : List.of("apiLatencyP95", "errorRate", "telemetryLagP95")) {
            assertThat((String) read(response, "$." + metric + ".status"))
                    .isEqualTo("SOURCE_UNAVAILABLE");
            assertThat((Object) read(response, "$." + metric + ".value")).isNull();
            assertThat((Object) read(response, "$." + metric + ".sampleCount")).isNull();
        }
    }

    @Test
    void aClientManagerGetsNoPlatformNumbersAndNoHealth() throws Exception {
        for (String token :
                List.of(
                        TestTokens.clientManager(),
                        FleetTestConfiguration.otherClientManagerToken())) {
            HttpResponse<String> response = get(METRICS, token);

            assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
            assertThat((String) read(response, "$.scope.type")).isEqualTo("ORGANIZATION");
            assertThat(response.body()).doesNotContain("platformHealth").doesNotContain("PLATFORM");
            for (String metric : List.of("apiLatencyP95", "errorRate", "telemetryLagP95")) {
                assertThat((String) read(response, "$." + metric + ".status"))
                        .isEqualTo("SCOPE_NOT_COLLECTED");
                assertThat((Object) read(response, "$." + metric + ".value")).isNull();
            }
        }
        assertThat(PrometheusStub.queries()).isEmpty();
    }

    @Test
    void anotherOrganizationAndAnUnknownOneAreTheSameNotFound() throws Exception {
        String token = TestTokens.clientManager();
        HttpResponse<String> other =
                get(METRICS + "?clientId=" + FleetTestConfiguration.OTHER_ORGANIZATION, token);
        HttpResponse<String> unknown = get(METRICS + "?clientId=" + UUID.randomUUID(), token);

        assertThat(other.statusCode()).isEqualTo(404);
        assertThat((String) read(other, "$.code")).isEqualTo("ORGANIZATION_NOT_FOUND");
        assertThat(unknown.body()).isEqualTo(other.body());
        assertThat(PrometheusStub.queries()).isEmpty();
    }

    static Stream<Object[]> invalidRequests() {
        return Stream.of(
                new Object[] {"?period=PT2H", TestTokens.fleetManager(), "period"},
                new Object[] {"?clientId=org-a", TestTokens.fleetManager(), "clientId"},
                new Object[] {
                    "?clientId=" + FleetTestConfiguration.OTHER_ORGANIZATION,
                    TestTokens.fleetManager(),
                    "clientId"
                },
                new Object[] {
                    "?clientId=" + FleetTestConfiguration.OTHER_ORGANIZATION,
                    TestTokens.admin(),
                    "clientId"
                });
    }

    @ParameterizedTest
    @MethodSource("invalidRequests")
    void invalidRequestsAreRefusedWithTheField(String query, String token, String field)
            throws Exception {
        HttpResponse<String> response = get(METRICS + query, token);

        assertThat(response.statusCode()).as(response.body()).isEqualTo(422);
        assertThat((String) read(response, "$.code")).isEqualTo("VALIDATION_FAILED");
        assertThat((String) read(response, "$.fields[0].field")).isEqualTo(field);
        assertThat(PrometheusStub.queries()).isEmpty();
    }

    static Stream<String> refusedCallers() {
        return Stream.of(
                TestTokens.employee(),
                TestTokens.technician(),
                FleetTestConfiguration.clientManagerWithoutMembershipToken(),
                FleetTestConfiguration.orglessClientManagerToken());
    }

    @ParameterizedTest
    @MethodSource("refusedCallers")
    void everyoneElseIsRefusedAndNothingIsQueried(String token) throws Exception {
        HttpResponse<String> response = get(METRICS, token);

        assertThat(response.statusCode()).as(response.body()).isEqualTo(403);
        assertThat((String) read(response, "$.code")).isEqualTo("ACCESS_DENIED");
        assertThat(PrometheusStub.queries()).isEmpty();
    }

    @Test
    void withoutCredentialsTheRequestIsUnauthenticated() throws Exception {
        assertThat(get(METRICS, null).statusCode()).isEqualTo(401);
    }

    /** What is really exported: buckets, the marker, and labels without tenant or personal data. */
    @Test
    void theExportedMetricsHaveTheAgreedShapeAndNoTenantOrPersonalData() throws Exception {
        get(METRICS, TestTokens.fleetManager());
        get(METRICS, TestTokens.clientManager());
        get(METRICS, FleetTestConfiguration.otherClientManagerToken());
        get("/api/v1/me", TestTokens.employee());
        get(METRICS, TestTokens.employee());
        get("/api/v1/status", null);

        String scrape = get("/actuator/prometheus", null).body();

        for (String le :
                List.of("0.05", "0.1", "0.2", "0.3", "0.5", "0.8", "1.0", "2.0", "5.0", "10.0")) {
            assertThat(scrape)
                    .containsPattern(
                            "http_server_requests_seconds_bucket\\{[^}]*le=\""
                                    + Pattern.quote(le)
                                    + "\"")
                    .containsPattern(
                            "workwheels_api_requests_seconds_bucket\\{[^}]*le=\""
                                    + Pattern.quote(le)
                                    + "\"");
        }
        assertThat(scrape)
                .containsPattern("telemetry_lag_seconds_bucket\\{[^}]*le=\"0.25\"")
                .containsPattern("telemetry_lag_seconds_bucket\\{[^}]*le=\"60.0\"")
                .containsPattern("workwheels_technical_metrics_instrumentation\\{[^}]*\\} 1.0")
                .doesNotContain("organization=")
                .doesNotContain("uri=\"/api/v1/reporting/technical-metrics?");
        String labelled =
                scrape.lines()
                        .filter(line -> !line.startsWith("#"))
                        .reduce("", (all, line) -> all + line + "\n");
        assertThat(labelled)
                .doesNotContain("rui.tavares", "joana.reis", "marta.oliveira", "ines.duarte")
                .doesNotContain("Hospital", "Clinica", "Bearer ")
                .doesNotContain(FleetTestConfiguration.OTHER_ORGANIZATION.toString());
    }

    @Test
    void refusalsAreCountedAsRequestsButNotAsServerErrorsAndStatusIsLeftOut() throws Exception {
        double before = count("server_error=\"false\"");
        get(METRICS, null);
        get(METRICS, TestTokens.employee());
        get("/api/v1/status", null);
        get("/actuator/health", null);

        assertThat(count("server_error=\"false\"") - before).isEqualTo(2);
    }

    private double count(String label) throws Exception {
        return get("/actuator/prometheus", null)
                .body()
                .lines()
                .filter(line -> line.startsWith("workwheels_api_requests_seconds_count"))
                .filter(line -> line.contains(label))
                .mapToDouble(line -> Double.parseDouble(line.substring(line.lastIndexOf(' ') + 1)))
                .sum();
    }
}
