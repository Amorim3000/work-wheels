package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import pt.ua.workwheels.acceptance.ApiClient.Persona;
import pt.ua.workwheels.support.FleetTestConfiguration.VehicleFixtures;

/**
 * Steps for WW-35. Tickets are opened and assigned through the real API as the fleet manager; the
 * technician changes them through the real API; every assertion reads an HTTP answer (the history
 * is read through the operator's route) or the stored vehicle row.
 */
public class TicketResolutionSteps {
    private static final String TICKETS = "/api/v1/tickets";
    private static final String MINE = "/api/v1/technician/tickets";
    private final ApiClient api;
    private final VehicleFixtures vehicles;
    private final Map<String, String> ids = new HashMap<>();
    private final Map<String, Long> versions = new HashMap<>();
    private String lastRequestKey;
    private String lastRequestStatus;
    private long lastRequestVersion;

    @Autowired
    TicketResolutionSteps(ApiClient api, VehicleFixtures vehicles) {
        this.api = api;
        this.vehicles = vehicles;
    }

    private static String key(String category, String identifier) {
        return identifier + "/" + category;
    }

    private static Persona technician(String subject) {
        return switch (subject) {
            case "carlos.mendes" -> Persona.TECHNICIAN;
            case "bruno.sousa" -> Persona.OTHER_TECHNICIAN;
            default -> throw new IllegalArgumentException("Unknown technician " + subject);
        };
    }

    // --- set-up ---

    @Given("a blocking {string} ticket on vehicle {string} assigned to technician {string}")
    public void blockingTicket(String category, String identifier, String subject) {
        api.signInAs(Persona.FLEET_MANAGER);
        String vehicleId = vehicles.stored(identifier).getId().toString();
        api.send(
                "POST",
                TICKETS,
                "{\"vehicleId\":\""
                        + vehicleId
                        + "\",\"kind\":\"REPAIR\",\"priority\":\"P2\",\"blocking\":true,"
                        + "\"faultCategory\":\""
                        + category
                        + "\",\"description\":\"Reported by the operator\"}");
        assertThat(api.last().statusCode())
                .as("precondition: %s", api.last().body())
                .isEqualTo(201);
        String id = JsonPath.read(api.last().body(), "$.id");
        api.send(
                "PUT",
                TICKETS + "/" + id + "/assignee",
                "{\"technician\":\"" + subject + "\",\"version\":0}");
        assertThat(api.last().statusCode())
                .as("precondition: %s", api.last().body())
                .isEqualTo(200);
        ids.put(key(category, identifier), id);
        versions.put(key(category, identifier), 1L);
    }

    @Given("vehicle {string} is inactive")
    public void inactive(String identifier) {
        vehicles.setActive(identifier, false);
    }

    @Given("vehicle {string} has been retired")
    public void retired(String identifier) {
        vehicles.setState(identifier, "RETIRED");
    }

    @Given("technician {string} has started the {string} ticket of vehicle {string}")
    public void hasStarted(String subject, String category, String identifier) {
        change(subject, "IN_PROGRESS", category, identifier);
        assertThat(api.last().statusCode())
                .as("precondition: %s", api.last().body())
                .isEqualTo(200);
    }

    // --- actions ---

    @When("technician {string} starts work on the {string} ticket of vehicle {string}")
    public void starts(String subject, String category, String identifier) {
        change(subject, "IN_PROGRESS", category, identifier);
    }

    @When("technician {string} resolves the {string} ticket of vehicle {string}")
    public void resolves(String subject, String category, String identifier) {
        change(subject, "RESOLVED", category, identifier);
    }

    @When("the same request is sent again")
    public void again() {
        api.send(
                "PUT",
                MINE + "/" + ids.get(lastRequestKey) + "/status",
                body(lastRequestStatus, lastRequestVersion));
    }

    private void change(String subject, String status, String category, String identifier) {
        String key = key(category, identifier);
        api.signInAs(technician(subject));
        lastRequestKey = key;
        lastRequestStatus = status;
        lastRequestVersion = versions.get(key);
        api.send("PUT", MINE + "/" + ids.get(key) + "/status", body(status, lastRequestVersion));
        if (api.last().statusCode() == 200) {
            versions.put(
                    key,
                    ((Number) JsonPath.read(api.last().body(), "$.ticket.version")).longValue());
        }
    }

    private static String body(String status, long version) {
        return "{\"status\":\"" + status + "\",\"version\":" + version + "}";
    }

    // --- assertions on the last answer ---

    @Then("the ticket is now {string}")
    public void ticketIs(String status) {
        assertThat((String) JsonPath.read(api.last().body(), "$.ticket.status")).isEqualTo(status);
    }

    @Then("the change is recorded with technician {string} and a time")
    public void recordedChange(String subject) {
        assertThat((String) JsonPath.read(api.last().body(), "$.change.actor")).isEqualTo(subject);
        Instant at = Instant.parse(JsonPath.read(api.last().body(), "$.change.occurredAt"));
        assertThat(at).isBetween(Instant.now().minusSeconds(60), Instant.now().plusSeconds(1));
    }

    @Then("no new change is recorded by this answer")
    public void noChange() {
        assertThat((Object) JsonPath.read(api.last().body(), "$.change")).isNull();
    }

    @Then("the vehicle release is {string}")
    public void release(String release) {
        assertThat((String) JsonPath.read(api.last().body(), "$.vehicleRelease"))
                .isEqualTo(release);
    }

    @Then("the stored vehicle {string} is still inactive")
    public void stillInactive(String identifier) {
        assertThat(vehicles.stored(identifier).isActive()).isFalse();
    }

    // --- history (read through the operator's route, so it is independent of the technician) ---

    private List<Map<String, Object>> history(String category, String identifier) {
        api.signInAs(Persona.FLEET_MANAGER);
        api.send("GET", TICKETS + "/" + ids.get(key(category, identifier)) + "/history", null);
        assertThat(api.last().statusCode()).as(api.last().body()).isEqualTo(200);
        return JsonPath.read(api.last().body(), "$");
    }

    @Then("the history of the {string} ticket of vehicle {string} is {string}")
    public void historyIs(String category, String identifier, String types) {
        List<Map<String, Object>> rows = history(category, identifier);
        assertThat(rows.stream().map(r -> (String) r.get("type")).toList())
                .isEqualTo(Arrays.stream(types.split(",")).map(String::trim).toList());
    }

    @Then(
            "every change of the {string} ticket of vehicle {string} shows a time and a user, the last by {string}")
    public void everyChangeHasTimeAndUser(String category, String identifier, String subject) {
        List<Map<String, Object>> rows = history(category, identifier);
        assertThat(rows).isNotEmpty();
        for (Map<String, Object> row : rows) {
            assertThat(Instant.parse((String) row.get("occurredAt"))).isNotNull();
            assertThat((String) row.get("actor")).isNotBlank();
        }
        assertThat(rows.getLast().get("actor")).isEqualTo(subject);
    }
}
