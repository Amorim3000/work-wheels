package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.util.List;
import pt.ua.workwheels.support.PrometheusStub;

/** WW-117 scenarios; sign-in and status steps are the shared ones. */
public class TechnicalMetricsSteps {
    private static final List<String> METRICS =
            List.of("apiLatencyP95", "errorRate", "telemetryLagP95");

    private final ApiClient api;

    public TechnicalMetricsSteps(ApiClient api) {
        this.api = api;
    }

    @Given("the metrics source answers every reading with {int} samples and full coverage")
    public void healthy(int samples) {
        PrometheusStub.healthy();
        assertThat(samples).isEqualTo(1000);
    }

    @Given("the metrics source is down")
    public void down() {
        PrometheusStub.down();
    }

    @Given("the metrics source counts only {int} telemetry messages")
    public void fewMessages(int count) {
        PrometheusStub.answer("telemetry_lag_seconds_count", Integer.toString(count));
    }

    @When("I ask for the technical metrics of {string}")
    public void ask(String period) {
        api.send("GET", "/api/v1/reporting/technical-metrics?period=" + period, null);
    }

    @Then("the metrics cover the whole platform")
    public void platform() {
        assertThat((String) read("$.scope.type")).isEqualTo("PLATFORM");
    }

    @Then("every technical metric is {string} with {int} samples")
    public void everyMetricWithSamples(String status, int samples) {
        for (String metric : METRICS) {
            assertThat((String) read("$." + metric + ".status")).isEqualTo(status);
            assertThat((Integer) read("$." + metric + ".sampleCount")).isEqualTo(samples);
        }
    }

    @Then("every technical metric is {string} without a value")
    public void everyMetricWithoutValue(String status) {
        METRICS.forEach(metric -> withoutValue(metric, status));
    }

    @Then("the technical metric {string} is {string} without a value")
    public void withoutValue(String metric, String status) {
        is(metric, status);
        assertThat((Object) read("$." + metric + ".value")).isNull();
    }

    @Then("the technical metric {string} is {string}")
    public void is(String metric, String status) {
        assertThat((String) read("$." + metric + ".status")).isEqualTo(status);
    }

    @Then("the metrics source was not asked")
    public void notAsked() {
        assertThat(PrometheusStub.queries()).isEmpty();
    }

    private <T> T read(String path) {
        return JsonPath.read(api.last().body(), path);
    }
}
