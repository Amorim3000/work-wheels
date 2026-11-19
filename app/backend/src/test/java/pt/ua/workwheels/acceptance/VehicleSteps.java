package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.java.PendingException;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;

/** Steps for WW-25 (US05). Every assertion reads the real HTTP response; no vehicle service is stubbed. */
public class VehicleSteps {
    private static final String VEHICLES = "/api/v1/vehicles";
    private final ApiClient api;

    @Autowired
    VehicleSteps(ApiClient api) {
        this.api = api;
    }

    @Given("I am signed in as a fleet manager")
    public void signedInAsFleetManager() {
        api.signInAs("FLEET_MANAGER");
    }

    @Given("I am signed in as a client manager of an unrelated organization")
    public void signedInAsOtherClientManager() {
        throw new PendingException("Blocked: roles and organization model are not on main (G-05)");
    }

    @Given("a vehicle {string} in state {string}")
    public void vehicleInState(String identifier, String state) {
        throw new PendingException("Blocked: no way to put a vehicle into " + state + " (needs US10 booking or fault flow)");
    }

    @Given("a registered vehicle with identifier {string}, type {string} and attributes {string}")
    public void registered(String identifier, String type, String attributes) {
        HttpResponse<String> response = api.send("POST", VEHICLES, body(identifier, type, attributes));
        assertThat(response.statusCode()).as("precondition: registering %s", identifier).isEqualTo(201);
    }

    @When("I register a vehicle with identifier {string}, type {string} and attributes {string}")
    public void register(String identifier, String type, String attributes) {
        api.send("POST", VEHICLES, body(identifier, type, attributes));
    }

    @When("I change vehicle {string} to type {string} and attributes {string}")
    public void change(String identifier, String type, String attributes) {
        String id = idOf(identifier);
        api.send("PUT", VEHICLES + "/" + id, body(identifier, type, attributes));
    }

    @When("I list the vehicles")
    public void list() {
        api.send("GET", VEHICLES, null);
    }

    @Then("the response status is {int}")
    public void status(int expected) {
        assertThat(api.last().statusCode()).as("body: %s", api.last().body()).isEqualTo(expected);
    }

    @Then("the error code is {string}")
    public void errorCode(String code) {
        assertThat((String) JsonPath.read(api.last().body(), "$.code")).isEqualTo(code);
    }

    @Then("the error lists field {string}")
    public void errorField(String field) {
        List<String> fields = JsonPath.read(api.last().body(), "$.fields[*].field");
        assertThat(fields).contains(field);
    }

    @Then("the vehicle {string} has state {string}")
    public void hasState(String identifier, String state) {
        assertThat((String) JsonPath.read(find(identifier), "$.state")).isEqualTo(state);
    }

    @Then("the vehicle {string} has type {string} and attributes {string}")
    public void hasTypeAndAttributes(String identifier, String type, String attributes) {
        assertTypeAndAttributes(identifier, type, attributes);
    }

    @Then("the vehicle {string} still has type {string} and attributes {string}")
    public void stillHasTypeAndAttributes(String identifier, String type, String attributes) {
        assertTypeAndAttributes(identifier, type, attributes);
    }

    @Then("the inventory contains {string} exactly {int} time with state {string}")
    public void containsExactly(String identifier, int times, String state) {
        List<Map<String, Object>> matches = JsonPath.read(api.last().body(), "$[?(@.identifier == '" + identifier + "')]");
        assertThat(matches).hasSize(times);
        assertThat(matches.get(0)).containsEntry("state", state);
    }

    @Then("the inventory does not contain {string}")
    public void doesNotContain(String identifier) {
        HttpResponse<String> response = api.send("GET", VEHICLES, null);
        assertThat(response.statusCode()).isEqualTo(200);
        List<Object> matches = JsonPath.read(response.body(), "$[?(@.identifier == '" + identifier + "')]");
        assertThat(matches).isEmpty();
    }

    @Then("the response does not mention {string}")
    public void doesNotMention(String text) {
        assertThat(api.last().body()).doesNotContain(text);
    }

    private void assertTypeAndAttributes(String identifier, String type, String attributes) {
        String vehicle = find(identifier);
        assertThat((String) JsonPath.read(vehicle, "$.type")).isEqualTo(type);
        Map<String, Object> actual = JsonPath.read(vehicle, "$.attributes");
        assertThat(actual).isEqualTo(parse(attributes));
    }

    /** Reads the vehicle back through the public list endpoint, as the story's Then clauses describe. */
    private String find(String identifier) {
        HttpResponse<String> response = api.send("GET", VEHICLES, null);
        assertThat(response.statusCode()).as("list body: %s", response.body()).isEqualTo(200);
        List<Object> matches = JsonPath.read(response.body(), "$[?(@.identifier == '" + identifier + "')]");
        assertThat(matches).as("vehicle %s in inventory", identifier).hasSize(1);
        return JsonPath.parse(matches.get(0)).jsonString();
    }

    private String idOf(String identifier) {
        return JsonPath.read(find(identifier), "$.id").toString();
    }

    private static String body(String identifier, String type, String attributes) {
        String attrs = parse(attributes).entrySet().stream()
                .map(e -> "\"" + e.getKey() + "\":\"" + e.getValue() + "\"")
                .collect(Collectors.joining(","));
        return "{\"identifier\":\"" + identifier + "\",\"type\":\"" + type + "\",\"attributes\":{" + attrs + "}}";
    }

    private static Map<String, Object> parse(String attributes) {
        return java.util.Arrays.stream(attributes.split(","))
                .map(pair -> pair.split("=", 2))
                .collect(Collectors.toMap(p -> p[0], p -> (Object) p[1]));
    }
}
