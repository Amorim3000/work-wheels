package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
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

    @Then("both usage sections are unavailable without numbers")
    public void unavailable() {
        for (String section : new String[] {"$.current", "$.historical"}) {
            Map<String, Object> body = JsonPath.read(api.last().body(), section);
            assertThat(body).containsExactly(Map.entry("available", false));
        }
    }
}
