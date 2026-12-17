package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.util.List;
import java.util.Map;

/** WW-24 steps; sign-in and status steps are shared. */
public class DepartmentUsageSteps {
    private final ApiClient api;

    public DepartmentUsageSteps(ApiClient api) {
        this.api = api;
    }

    @When("I ask for the department usage")
    public void ask() {
        api.send("GET", "/api/v1/department-usage", null);
    }

    @Then("the current usage is unavailable without numbers")
    public void currentUnavailable() {
        Map<String, Object> current = JsonPath.read(api.last().body(), "$.current");
        assertThat(current).containsExactly(Map.entry("available", false));
    }

    @Then("the historical usage is available and lists no department")
    public void historicalEmpty() {
        assertThat((Boolean) JsonPath.read(api.last().body(), "$.historical.available")).isTrue();
        assertThat((List<?>) JsonPath.read(api.last().body(), "$.historical.departments"))
                .isEmpty();
    }
}
