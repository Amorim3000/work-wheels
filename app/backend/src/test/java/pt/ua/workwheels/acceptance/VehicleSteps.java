package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import pt.ua.workwheels.acceptance.ApiClient.Persona;
import pt.ua.workwheels.fleet.api.VehicleLifecycleChange;
import pt.ua.workwheels.fleet.api.VehicleLifecycleHistory;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.FleetTestConfiguration.VehicleFixtures;

/**
 * Steps for WW-25 (US05). Every assertion reads the real HTTP response; no vehicle service is
 * stubbed.
 */
public class VehicleSteps {
    private static final String VEHICLES = "/api/v1/vehicles";
    private final ApiClient api;
    private final VehicleFixtures fixtures;

    private final VehicleLifecycleHistory lifecycle;

    @Autowired
    VehicleSteps(ApiClient api, VehicleFixtures fixtures, VehicleLifecycleHistory lifecycle) {
        this.lifecycle = lifecycle;
        this.api = api;
        this.fixtures = fixtures;
    }

    @Given("I am signed in as a fleet manager")
    public void signedInAsFleetManager() {
        api.signInAs(Persona.FLEET_MANAGER);
    }

    @Given("I am signed in as a client manager of an unrelated organization")
    public void signedInAsOtherClientManager() {
        api.signInAs(Persona.CLIENT_MANAGER_OF_UNRELATED_ORGANIZATION);
    }

    @Given("the vehicle {string} is allocated to another client organization")
    public void allocatedToOtherOrganization(String identifier) {
        fixtures.allocate(identifier, FleetTestConfiguration.OTHER_ORGANIZATION);
    }

    @Given("a vehicle {string} in state {string}")
    public void vehicleInState(String identifier, String state) {
        registered(identifier, "ELECTRIC_BIKE", "model=Initial");
        fixtures.setState(identifier, state);
    }

    @Given("a registered vehicle with identifier {string}, type {string} and attributes {string}")
    public void registered(String identifier, String type, String attributes) {
        HttpResponse<String> response =
                api.send("POST", VEHICLES, body(identifier, type, attributes));
        assertThat(response.statusCode())
                .as("precondition: registering %s", identifier)
                .isEqualTo(201);
    }

    @When("I register a vehicle with identifier {string}, type {string} and attributes {string}")
    public void register(String identifier, String type, String attributes) {
        api.send("POST", VEHICLES, body(identifier, type, attributes));
    }

    @When("I change vehicle {string} to type {string} and attributes {string}")
    public void change(String identifier, String type, String attributes) {
        String vehicle = find(identifier);
        String id = JsonPath.read(vehicle, "$.id").toString();
        long version = ((Number) JsonPath.read(vehicle, "$.version")).longValue();
        api.send(
                "PUT",
                VEHICLES + "/" + id,
                body(identifier, type, attributes, "\"version\":" + version));
    }

    @When("I change vehicle {string} to type {string} and attributes {string} without a version")
    public void changeWithoutVersion(String identifier, String type, String attributes) {
        api.send(
                "PUT",
                VEHICLES + "/" + JsonPath.read(find(identifier), "$.id"),
                body(identifier, type, attributes));
    }

    @When("I change vehicle {string} to type {string} and attributes {string} with version {int}")
    public void changeWithVersion(String identifier, String type, String attributes, int version) {
        api.send(
                "PUT",
                VEHICLES + "/" + JsonPath.read(find(identifier), "$.id"),
                body(identifier, type, attributes, "\"version\":" + version));
    }

    // ---- WW-91 lifecycle ----

    @When("I activate vehicle {string}")
    public void activate(String identifier) {
        operate(identifier, "activate");
    }

    @When("I deactivate vehicle {string}")
    public void deactivate(String identifier) {
        operate(identifier, "deactivate");
    }

    @When("I retire vehicle {string}")
    public void retire(String identifier) {
        operate(identifier, "retire");
    }

    /**
     * A caller who may not read the vehicle still sends the operation: id and version are read as
     * the fleet manager.
     */
    private void operate(String identifier, String operation) {
        String vehicle =
                api.copyWithToken(Persona.FLEET_MANAGER.token()).send("GET", VEHICLES, null).body();
        List<Map<String, Object>> matches =
                JsonPath.read(vehicle, "$[?(@.identifier == '" + identifier + "')]");
        assertThat(matches).hasSize(1);
        api.send(
                "POST",
                VEHICLES + "/" + matches.get(0).get("id") + "/" + operation,
                "{\"version\":" + matches.get(0).get("version") + "}");
    }

    @Then("the vehicle {string} is active")
    public void isActive(String identifier) {
        assertThat((Boolean) JsonPath.read(find(identifier), "$.active")).isTrue();
    }

    @Then("the error says the current state is {string}")
    public void currentState(String state) {
        assertThat((String) JsonPath.read(api.last().body(), "$.currentState")).isEqualTo(state);
    }

    @Then("the lifecycle history of vehicle {string} is {string}")
    public void historyIs(String identifier, String causes) {
        assertThat(history(identifier))
                .extracting(VehicleLifecycleChange::cause)
                .containsExactly(causes.split(","));
    }

    @Then("every entry of vehicle {string} names the signed-in user")
    public void historyNamesTheUser(String identifier) {
        assertThat(history(identifier))
                .allSatisfy(entry -> assertThat(entry.actorSubject()).isNotBlank());
    }

    /** C3, the read contract of WW-90, in the system scope. */
    private List<VehicleLifecycleChange> history(String identifier) {
        UUID id = UUID.fromString(JsonPath.read(find(identifier), "$.id"));
        return TenantContext.system(() ->
                        lifecycle.changesBetween(Instant.EPOCH, Instant.now().plusSeconds(60)))
                .stream()
                .filter(entry -> entry.vehicleId().equals(id))
                .toList();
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
        if (code.equals("(none)")) {
            // WW-105 examples: "(none)" means a success response without an error code.
            assertThat(api.last().statusCode()).as("body: %s", api.last().body()).isLessThan(400);
            return;
        }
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

    @Then("the vehicle {string} is inactive")
    public void isInactive(String identifier) {
        assertThat((Boolean) JsonPath.read(find(identifier), "$.active")).isFalse();
    }

    @Then("the vehicle {string} is unallocated")
    public void isUnallocated(String identifier) {
        assertThat((Object) JsonPath.read(find(identifier), "$.organizationId")).isNull();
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
        containsExactly(identifier, times, state, api.last());
    }

    private void containsExactly(
            String identifier, int times, String state, HttpResponse<String> response) {
        assertThat(response.statusCode()).as("list body: %s", response.body()).isEqualTo(200);
        List<Map<String, Object>> matches =
                JsonPath.read(response.body(), "$[?(@.identifier == '" + identifier + "')]");
        assertThat(matches).hasSize(times);
        assertThat(matches.get(0)).containsEntry("state", state);
    }

    @Then("the inventory does not contain {string}")
    public void doesNotContain(String identifier) {
        HttpResponse<String> response = api.send("GET", VEHICLES, null);
        assertThat(response.statusCode()).isEqualTo(200);
        List<Object> matches =
                JsonPath.read(response.body(), "$[?(@.identifier == '" + identifier + "')]");
        assertThat(matches).isEmpty();
    }

    @Then("the fleet manager sees {string} in the inventory")
    public void fleetManagerSees(String identifier) {
        sees(Persona.FLEET_MANAGER, identifier);
    }

    @Then("the client manager of that organization sees {string} in the inventory")
    public void ownerSees(String identifier) {
        sees(Persona.CLIENT_MANAGER_OF_OTHER_ORGANIZATION, identifier);
    }

    @Then("the response does not mention {string}")
    public void doesNotMention(String text) {
        assertThat(api.last().body()).doesNotContain(text);
    }

    private void sees(Persona persona, String identifier) {
        api.signInAs(persona);
        containsExactly(identifier, 1, "AVAILABLE", api.send("GET", VEHICLES, null));
    }

    private void assertTypeAndAttributes(String identifier, String type, String attributes) {
        String vehicle = find(identifier);
        assertThat((String) JsonPath.read(vehicle, "$.type")).isEqualTo(type);
        Map<String, Object> actual = JsonPath.read(vehicle, "$.attributes");
        assertThat(actual).isEqualTo(parse(attributes));
    }

    /**
     * Reads the vehicle back through the public list endpoint, as the story's Then clauses
     * describe.
     */
    private String find(String identifier) {
        HttpResponse<String> response = api.send("GET", VEHICLES, null);
        assertThat(response.statusCode()).as("list body: %s", response.body()).isEqualTo(200);
        List<Object> matches =
                JsonPath.read(response.body(), "$[?(@.identifier == '" + identifier + "')]");
        assertThat(matches).as("vehicle %s in inventory", identifier).hasSize(1);
        return JsonPath.parse(matches.get(0)).jsonString();
    }

    private static String body(String identifier, String type, String attributes) {
        return body(identifier, type, attributes, null);
    }

    private static String body(String identifier, String type, String attributes, String extra) {
        String attrs =
                parse(attributes).entrySet().stream()
                        .map(e -> "\"" + e.getKey() + "\":\"" + e.getValue() + "\"")
                        .collect(Collectors.joining(","));
        return "{\"identifier\":\""
                + identifier
                + "\",\"type\":\""
                + type
                + "\",\"attributes\":{"
                + attrs
                + "}"
                + (extra == null ? "" : "," + extra)
                + "}";
    }

    private static Map<String, Object> parse(String attributes) {
        return java.util.Arrays.stream(attributes.split(","))
                .map(pair -> pair.split("=", 2))
                .collect(Collectors.toMap(p -> p[0], p -> (Object) p[1]));
    }
}
