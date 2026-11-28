package pt.ua.workwheels.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * WW-77: with the endpoint exposed (the deployment overlay does so on the private management port)
 * Prometheus scrapes without a token.
 */
@SpringBootTest(
        properties = {
            "management.endpoints.web.exposure.include=health,prometheus",
            "WW_ENVIRONMENT=stage"
        })
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class PrometheusScrapeIT {
    @Autowired private MockMvc mvc;

    @Test
    void exposesTelemetryCountersWithEnvironmentAndReleaseTagsAndNoToken() throws Exception {
        String body =
                mvc.perform(get("/actuator/prometheus"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();

        assertThat(body)
                .contains(
                        "telemetry_messages_total{",
                        "result=\"applied\"",
                        "environment=\"stage\"",
                        "application=\"work-wheels-backend\"",
                        "release=\"");
    }

    @Test
    void metricsEndpointStaysProtectedEvenWhenPrometheusIsExposed() throws Exception {
        mvc.perform(get("/actuator/metrics")).andExpect(status().isUnauthorized());
    }
}
