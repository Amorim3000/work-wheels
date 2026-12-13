package pt.ua.workwheels.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static pt.ua.workwheels.reporting.TechnicalMetricsClient.METRICS;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
 * The organization scope prepared for XD-18, switched on only here. It is off by default and stays
 * off until the ADR 0008 amendment and AC5/AC6 are approved.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "work-wheels.reporting.organization-metrics=true",
            "management.endpoints.web.exposure.include=health,info,metrics,prometheus",
            "management.prometheus.metrics.export.enabled=true",
            "spring.test.metrics.export=true"
        })
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class, FleetTestConfiguration.class})
class TechnicalMetricsOrganizationScopeIT {
    /** Hospital da Ria, the organization of rui.tavares in the local memberships. */
    private String ownOrganization;

    @LocalServerPort private int port;

    @DynamicPropertySource
    static void prometheus(DynamicPropertyRegistry registry) {
        registry.add("work-wheels.reporting.prometheus.base-url", PrometheusStub::baseUrl);
    }

    @BeforeEach
    void healthy() throws Exception {
        PrometheusStub.healthy();
        ownOrganization =
                JsonPath.read(
                        get(METRICS, TestTokens.clientManager()).body(), "$.scope.organizationId");
        PrometheusStub.healthy();
    }

    private HttpResponse<String> get(String path, String token) throws Exception {
        return TechnicalMetricsClient.get(port, path, token);
    }

    @Test
    void aClientManagerQueriesOnlyTheirOwnOrganization() throws Exception {
        HttpResponse<String> response = get(METRICS, TestTokens.clientManager());

        assertThat((String) JsonPath.read(response.body(), "$.apiLatencyP95.status"))
                .isEqualTo("AVAILABLE");
        // Lag series carry no organization yet (fleet contract T003 not agreed).
        assertThat((String) JsonPath.read(response.body(), "$.telemetryLagP95.status"))
                .isEqualTo("SCOPE_NOT_COLLECTED");
        assertThat(response.body()).doesNotContain("platformHealth");
        assertThat(PrometheusStub.queries())
                .isNotEmpty()
                .filteredOn(query -> query.contains("workwheels_api_requests_seconds"))
                .allSatisfy(query ->
                        assertThat(query)
                                .contains("organization=\"" + ownOrganization + "\"")
                                .doesNotContain(
                                        FleetTestConfiguration.OTHER_ORGANIZATION.toString()));
        assertThat(PrometheusStub.queries()).noneMatch(q -> q.contains("telemetry_lag"));
    }

    @Test
    void theRequestMeterCarriesAnOrganizationIdOrNoneAndNoOtherMeterDoes() throws Exception {
        get(METRICS, FleetTestConfiguration.otherClientManagerToken());
        get("/api/v1/me", TestTokens.employee());
        get(METRICS, TestTokens.fleetManager());

        String scrape = get("/actuator/prometheus", null).body();

        List<String> tagged = scrape.lines().filter(l -> l.contains("organization=\"")).toList();
        assertThat(tagged)
                .isNotEmpty()
                .allMatch(line -> line.startsWith("workwheels_api_requests_seconds"))
                .allMatch(Pattern.compile("organization=\"(none|[0-9a-f-]{36})\"").asPredicate());
        assertThat(tagged)
                .anyMatch(line ->
                        line.contains(
                                "organization=\""
                                        + FleetTestConfiguration.OTHER_ORGANIZATION
                                        + "\""))
                .anyMatch(line -> line.contains("organization=\"" + ownOrganization + "\""))
                .anyMatch(line -> line.contains("organization=\"none\""));
    }
}
