package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import pt.ua.workwheels.acceptance.ApiClient.Persona;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.FleetTestConfiguration.VehicleFixtures;
import pt.ua.workwheels.telemetry.domain.LatestTelemetryStore;
import pt.ua.workwheels.telemetry.domain.VehicleObservation;

/**
 * Steps for WW-34. Tickets are opened and assigned through the real API as the fleet manager;
 * telemetry is written through the real store; every assertion reads the real HTTP response.
 */
public class TechnicianTicketSteps {
    private static final String TICKETS = "/api/v1/tickets";
    private static final String MINE = "/api/v1/technician/tickets";
    private final ApiClient api;
    private final VehicleFixtures vehicles;
    private final LatestTelemetryStore telemetry;
    private final Map<String, String> ticketByVehicle = new HashMap<>();

    @Autowired
    TechnicianTicketSteps(ApiClient api, VehicleFixtures vehicles, LatestTelemetryStore telemetry) {
        this.api = api;
        this.vehicles = vehicles;
        this.telemetry = telemetry;
    }

    private static Persona technician(String subject) {
        return switch (subject) {
            case "carlos.mendes" -> Persona.TECHNICIAN;
            case "bruno.sousa" -> Persona.OTHER_TECHNICIAN;
            default -> throw new IllegalArgumentException("Unknown technician " + subject);
        };
    }

    // --- set-up (as the fleet manager of the Background) ---

    @Given(
            "a ticket with priority {string} and fault category {string} for vehicle {string} assigned to technician {string}")
    public void ticketAssigned(
            String priority, String category, String identifier, String subject) {
        String id = openTicket(priority, category, identifier);
        api.send(
                "PUT",
                TICKETS + "/" + id + "/assignee",
                "{\"technician\":\"" + subject + "\",\"version\":0}");
        assertThat(api.last().statusCode())
                .as("precondition: assigning %s: %s", identifier, api.last().body())
                .isEqualTo(200);
    }

    @Given(
            "a ticket with priority {string} and fault category {string} for vehicle {string} that is not assigned")
    public void ticketUnassigned(String priority, String category, String identifier) {
        openTicket(priority, category, identifier);
    }

    private String openTicket(String priority, String category, String identifier) {
        String vehicleId = vehicles.stored(identifier).getId().toString();
        api.send(
                "POST",
                TICKETS,
                "{\"vehicleId\":\""
                        + vehicleId
                        + "\",\"kind\":\"REPAIR\",\"priority\":\""
                        + priority
                        + "\",\"blocking\":true,\"faultCategory\":\""
                        + category
                        + "\",\"description\":\"Reported by the operator\"}");
        assertThat(api.last().statusCode())
                .as("precondition: opening a ticket for %s: %s", identifier, api.last().body())
                .isEqualTo(201);
        String id = JsonPath.read(api.last().body(), "$.id");
        ticketByVehicle.put(identifier, id);
        return id;
    }

    @Given("vehicle {string} reported battery {int} percent at hub {string} {int} seconds ago")
    public void reported(String identifier, int battery, String hub, int secondsAgo) {
        report(identifier, battery, hub, secondsAgo, List.of());
    }

    @Given(
            "vehicle {string} reported battery {int} percent at hub {string} {int} seconds ago with fault codes {string}")
    public void reportedWithFaults(
            String identifier, int battery, String hub, int secondsAgo, String codes) {
        report(identifier, battery, hub, secondsAgo, List.of(codes.split(",")));
    }

    private void report(
            String identifier, int battery, String hub, int secondsAgo, List<String> faults) {
        TenantContext.system(() ->
                telemetry.upsertIfNewer(
                        vehicles.stored(identifier).getId(),
                        new VehicleObservation(
                                identifier,
                                Instant.now().minusSeconds(secondsAgo),
                                battery,
                                hub,
                                false,
                                faults),
                        Instant.now()));
    }

    // --- actions ---

    @When("I am signed in as technician {string} and list my tickets")
    public void listMine(String subject) {
        api.signInAs(technician(subject));
        api.send("GET", MINE, null);
    }

    @When("I am signed in as technician {string} and open the ticket of vehicle {string}")
    public void openDetail(String subject, String identifier) {
        api.signInAs(technician(subject));
        api.send("GET", MINE + "/" + ticketByVehicle.get(identifier), null);
    }

    @When("I am signed in as a {string} and list the technician tickets")
    public void otherRoleLists(String role) {
        api.signInAs(
                switch (role) {
                    case "employee" -> Persona.EMPLOYEE;
                    case "fleet manager" -> Persona.FLEET_MANAGER;
                    default -> throw new IllegalArgumentException("Unknown role " + role);
                });
        api.send("GET", MINE, null);
    }

    // --- list assertions ---

    private List<String> listedVehicles() {
        return JsonPath.read(api.last().body(), "$[*].vehicleIdentifier");
    }

    @Then("my list contains the ticket of vehicle {string}")
    public void contains(String identifier) {
        assertThat(listedVehicles()).contains(identifier);
    }

    @Then("my list does not contain the ticket of vehicle {string}")
    public void doesNotContain(String identifier) {
        assertThat(listedVehicles()).doesNotContain(identifier);
    }

    @Then("^my tickets appear in this order of vehicles: (.+)$")
    public void order(String quoted) {
        List<String> expected = quotedValues(quoted);
        List<String> listed = new ArrayList<>(listedVehicles());
        listed.retainAll(expected);
        assertThat(listed).isEqualTo(expected);
    }

    @Then("the same order is returned by a second request")
    public void sameOrder() {
        List<String> first = listedVehicles();
        api.send("GET", MINE, null);
        assertThat(listedVehicles()).isEqualTo(first);
    }

    @Then("the ticket of vehicle {string} is at hub {string}")
    public void atHub(String identifier, String hub) {
        List<String> hubs =
                JsonPath.read(
                        api.last().body(), "$[?(@.vehicleIdentifier=='" + identifier + "')].hub");
        assertThat(hubs).containsExactly(hub);
    }

    @Then(
            "the ticket of vehicle {string} is flagged as last seen at hub {string} at least {int} seconds ago")
    public void staleHub(String identifier, String hub, int seconds) {
        String filter = "$[?(@.vehicleIdentifier=='" + identifier + "')]";
        assertThat((List<String>) JsonPath.read(api.last().body(), filter + ".hub"))
                .containsExactly(hub);
        assertThat((List<Boolean>) JsonPath.read(api.last().body(), filter + ".locationStale"))
                .containsExactly(true);
        List<Number> ages = JsonPath.read(api.last().body(), filter + ".locationAgeSeconds");
        assertThat(ages)
                .singleElement()
                .satisfies(a -> assertThat(a.longValue()).isGreaterThanOrEqualTo(seconds));
    }

    @Then("the ticket of vehicle {string} has an unknown hub")
    public void unknownHub(String identifier) {
        List<Object> hubs =
                JsonPath.read(
                        api.last().body(), "$[?(@.vehicleIdentifier=='" + identifier + "')].hub");
        assertThat(hubs).hasSize(1);
        assertThat(hubs.get(0)).isNull();
    }

    // --- detail assertions ---

    @Then(
            "the detail shows vehicle {string} at hub {string} with fault category {string} and priority {string}")
    public void detail(String identifier, String hub, String category, String priority) {
        String body = api.last().body();
        assertThat((String) JsonPath.read(body, "$.vehicleIdentifier")).isEqualTo(identifier);
        assertThat((String) JsonPath.read(body, "$.hub")).isEqualTo(hub);
        assertThat((String) JsonPath.read(body, "$.faultCategory")).isEqualTo(category);
        assertThat((String) JsonPath.read(body, "$.priority")).isEqualTo(priority);
    }

    @Then("the detail lists fault code {string} in category {string} as blocking")
    public void faultCode(String code, String category) {
        String body = api.last().body();
        assertThat(
                        (List<String>)
                                JsonPath.read(body, "$.faults[?(@.code=='" + code + "')].category"))
                .containsExactly(category);
        assertThat(
                        (List<Boolean>)
                                JsonPath.read(body, "$.faults[?(@.code=='" + code + "')].blocking"))
                .containsExactly(true);
    }

    @Then("the detail shows battery {int} percent that is not stale with the time of the reading")
    public void freshBattery(int percent) {
        String body = api.last().body();
        assertThat(((Number) JsonPath.read(body, "$.battery.percent")).intValue())
                .isEqualTo(percent);
        assertThat((Boolean) JsonPath.read(body, "$.battery.stale")).isFalse();
        assertThat((String) JsonPath.read(body, "$.battery.observedAt")).isNotBlank();
    }

    @Then(
            "the detail shows battery {int} percent that is stale with an age of at least {int} seconds")
    public void staleBattery(int percent, int seconds) {
        String body = api.last().body();
        assertThat(((Number) JsonPath.read(body, "$.battery.percent")).intValue())
                .isEqualTo(percent);
        assertThat((Boolean) JsonPath.read(body, "$.battery.stale")).isTrue();
        assertThat(((Number) JsonPath.read(body, "$.battery.ageSeconds")).longValue())
                .isGreaterThanOrEqualTo(seconds);
    }

    @Then("the detail shows an unknown battery and an unknown hub")
    public void unknownBatteryAndHub() {
        String body = api.last().body();
        assertThat((Object) JsonPath.read(body, "$.battery")).isNull();
        assertThat((Object) JsonPath.read(body, "$.hub")).isNull();
    }

    @Then("the detail shows a deadline and a positive time left")
    public void deadline() {
        String body = api.last().body();
        assertThat((String) JsonPath.read(body, "$.deadline")).isNotBlank();
        assertThat(((Number) JsonPath.read(body, "$.timeLeftSeconds")).longValue()).isPositive();
    }

    @Then("the response does not mention the other technician")
    public void noLeak() {
        assertThat(api.last().body()).doesNotContain("bruno.sousa");
    }

    private static List<String> quotedValues(String text) {
        List<String> values = new ArrayList<>();
        Matcher m = Pattern.compile("\"([^\"]+)\"").matcher(text);
        while (m.find()) {
            values.add(m.group(1));
        }
        return values;
    }
}
