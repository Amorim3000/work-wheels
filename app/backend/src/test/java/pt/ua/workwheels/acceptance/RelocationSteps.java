package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.support.HubFixtures;
import pt.ua.workwheels.support.TestTokens;

/**
 * Steps for WW-33 (features/maintenance/relocation.feature). Every When goes through the real HTTP
 * API; Given steps without a product operation write rows; Then steps read responses or rows.
 */
public class RelocationSteps {
    private final ApiClient api;
    private final JdbcClient jdbc;
    private final HubFixtures fx;
    private final Map<String, UUID> hubs = new HashMap<>();
    private UUID organization;
    private UUID vehicle;
    private String ticket;

    @Autowired
    RelocationSteps(ApiClient api, JdbcClient jdbc, TransactionTemplate tx) {
        this.api = api;
        this.jdbc = jdbc;
        this.fx = new HubFixtures(jdbc, tx);
    }

    @Given("an organization with hub {string} of {int} places and hub {string} of {int} places")
    public void hubs(String first, int firstPlaces, String second, int secondPlaces) {
        organization = fx.clientOrganization("Relocating");
        hubs.put(first, fx.hub(organization, first, firstPlaces));
        hubs.put(second, fx.hub(organization, second, secondPlaces));
    }

    @Given("an available vehicle parked at {string}")
    public void parked(String hub) {
        vehicle = fx.vehicle(organization, "AVAILABLE", true, hubs.get(hub));
    }

    @Given("the vehicle's state is {string}")
    public void state(String state) {
        fx.system(() ->
                jdbc.sql("UPDATE vehicle SET state = ? WHERE id = ?")
                        .params(state, vehicle)
                        .update());
    }

    @Given("hub {string} has {int} other vehicles")
    public void others(String hub, int n) {
        fx.vehicles(n, organization, hubs.get(hub));
    }

    @When("the fleet manager creates a relocation from {string} to {string}")
    public void create(String origin, String destination) {
        api.signInWithToken(TestTokens.fleetManager());
        api.send(
                "POST",
                "/api/v1/relocations",
                "{\"vehicleId\":\""
                        + vehicle
                        + "\",\"originHubId\":\""
                        + hubs.get(origin)
                        + "\",\"destinationHubId\":\""
                        + hubs.get(destination)
                        + "\",\"priority\":\"P2\",\"description\":\"Rebalance\"}");
        if (api.last().statusCode() == 201) {
            ticket = JsonPath.read(api.last().body(), "$.ticketId");
        }
    }

    @When("the fleet manager assigns the relocation to the technician")
    public void assign() {
        api.signInWithToken(TestTokens.fleetManager());
        api.send(
                "PUT",
                "/api/v1/tickets/" + ticket + "/assignee",
                "{\"technician\":\"carlos.mendes\",\"version\":0}");
        assertThat(api.last().statusCode()).as(api.last().body()).isEqualTo(200);
    }

    @Given("the relocation from {string} to {string} is assigned")
    public void assigned(String origin, String destination) {
        create(origin, destination);
        assertThat(api.last().statusCode()).as(api.last().body()).isEqualTo(201);
        assign();
    }

    @Given("the relocation from {string} to {string} is in progress")
    public void inProgress(String origin, String destination) {
        assigned(origin, destination);
        start();
        assertThat(api.last().statusCode()).as(api.last().body()).isEqualTo(200);
    }

    @When("the technician starts the relocation")
    public void start() {
        status("IN_PROGRESS", 1);
    }

    @When("the technician completes the relocation")
    public void complete() {
        status("RESOLVED", 2);
    }

    private void status(String status, int version) {
        api.signInWithToken(TestTokens.technician());
        api.send(
                "PUT",
                "/api/v1/technician/tickets/" + ticket + "/status",
                "{\"status\":\"" + status + "\",\"version\":" + version + "}");
    }

    @When("a vehicle leaves hub {string}")
    public void leaves(String hub) {
        fx.system(() ->
                jdbc.sql(
                                "UPDATE vehicle SET current_hub_id = NULL WHERE id ="
                                        + " (SELECT id FROM vehicle WHERE current_hub_id = ? LIMIT 1)")
                        .param(hubs.get(hub))
                        .update());
    }

    @Then("the relocation response status is {int}")
    public void responseStatus(int status) {
        assertThat(api.last().statusCode()).as(api.last().body()).isEqualTo(status);
    }

    @Then("the relocation is refused with status {int} and code {string}")
    public void refused(int status, String code) {
        responseStatus(status);
        assertThat((String) JsonPath.read(api.last().body(), "$.code")).isEqualTo(code);
    }

    @Then("the relocation ticket is {string}")
    public void ticketIs(String status) {
        assertThat(
                        fx.system(() ->
                                jdbc.sql("SELECT status FROM maintenance_ticket WHERE id = ?")
                                        .param(UUID.fromString(ticket))
                                        .query(String.class)
                                        .single()))
                .isEqualTo(status);
    }

    @Then("the vehicle is at {string}")
    public void at(String hub) {
        assertThat(location()).containsExactly(hubs.get(hub), null);
    }

    @Then("the vehicle is in transit to {string}")
    public void inTransit(String hub) {
        assertThat(location()).containsExactly(null, hubs.get(hub));
    }

    @Then("hub {string} holds {int} vehicles")
    public void holds(String hub, int n) {
        assertThat(fx.occupancy(hubs.get(hub))).isEqualTo(n);
    }

    /** Current hub and transit destination, either possibly null. */
    private List<UUID> location() {
        return fx.system(() ->
                jdbc.sql("SELECT current_hub_id, relocating_to_hub_id FROM vehicle WHERE id = ?")
                        .param(vehicle)
                        .query((rs, n) ->
                                java.util.Arrays.asList(
                                        rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)))
                        .single());
    }
}
