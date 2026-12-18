package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.java.After;
import io.cucumber.java.Before;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.AuthentikClient;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.HubFixtures;
import pt.ua.workwheels.support.TestTokens;

/**
 * Steps for WW-13 (features/organization/organization-allocation.feature). Every When goes through
 * the HTTP API. Allocation picks from the whole pool, which the scenarios share with the others, so
 * each scenario parks the pool it finds and restores it: the pool vehicles it adds are then the
 * only eligible ones.
 */
public class AllocationSteps {
    private final ApiClient api;
    private final HubFixtures fx;
    private final JdbcClient jdbc;
    private final AuthentikClient authentik;
    private final Map<String, UUID> organizations = new HashMap<>();
    private final Map<String, String> names = new HashMap<>();
    private List<UUID> parked = List.of();
    private String manager;

    @Autowired
    AllocationSteps(
            ApiClient api, JdbcClient jdbc, TransactionTemplate tx, AuthentikClient authentik) {
        this.authentik = authentik;
        this.api = api;
        this.jdbc = jdbc;
        this.fx = new HubFixtures(jdbc, tx);
    }

    @Before("@REQ_WW-13")
    public void parkThePool() {
        parked =
                fx.system(() ->
                        jdbc.sql(
                                        "UPDATE vehicle SET state = 'RESERVED' WHERE organization_id IS NULL AND state = 'AVAILABLE' RETURNING id")
                                .query(UUID.class)
                                .list());
    }

    @After("@REQ_WW-13")
    public void restoreThePool() {
        fx.system(() -> {
            jdbc.sql(
                            "UPDATE vehicle SET state = 'RESERVED' WHERE organization_id IS NULL AND state = 'AVAILABLE'")
                    .update();
            parked.forEach(id ->
                    jdbc.sql("UPDATE vehicle SET state = 'AVAILABLE' WHERE id = ?")
                            .param(id)
                            .update());
            return null;
        });
        if (manager != null) {
            FleetTestConfiguration.SCENARIO_MEMBERSHIPS.remove(manager);
        }
    }

    @Given("I am signed in as the operator")
    public void operator() {
        api.signInWithToken(TestTokens.fleetManager());
    }

    @Given("the operator creates a new client organization {string}")
    public void create(String alias) {
        String name = alias + "-" + UUID.randomUUID().toString().substring(0, 8);
        HttpResponse<String> response =
                api.send("POST", "/api/v1/organizations", "{\"name\":\"" + name + "\"}");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        organizations.put(alias, UUID.fromString(JsonPath.read(response.body(), "$.id")));
        names.put(alias, name);
    }

    @Given("I register a hub with {int} places for {string}")
    public void registerHub(int places, String alias) {
        HttpResponse<String> response =
                api.send(
                        "POST",
                        "/api/v1/hubs",
                        "{\"organizationId\":\""
                                + organizations.get(alias)
                                + "\",\"name\":\"Main\",\"location\":\"Gate 1\",\"latitude\":40.6,"
                                + "\"longitude\":-8.6,\"physicalCapacity\":"
                                + places
                                + "}");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
    }

    @Given("the client organization {string} has {int} hub places and {int} allocated vehicles")
    public void existingClient(String alias, int places, int allocated) {
        UUID organization = fx.clientOrganization(alias);
        fx.hub(organization, "North", places);
        fx.vehicles(allocated, organization, null);
        organizations.put(alias, organization);
    }

    @Given("there are {int} more pool vehicles")
    public void poolVehicles(int count) {
        fx.vehicles(count, null, null);
    }

    @Given("I am signed in as the client manager of {string}")
    public void clientManager(String alias) {
        manager = "allocation-cm-" + UUID.randomUUID().toString().substring(0, 8);
        FleetTestConfiguration.SCENARIO_MEMBERSHIPS.put(
                manager,
                List.of(
                        new Membership(
                                manager,
                                Role.CLIENT_MANAGER,
                                organizations.get(alias),
                                UUID.randomUUID(),
                                alias,
                                "Synthetic")));
        api.signInWithToken(TestTokens.token(manager, "work-wheels-client-manager"));
    }

    @When("I allocate {int} vehicles to {string}")
    public void allocate(int count, String alias) {
        api.send(
                "POST",
                "/api/v1/organizations/" + organizations.get(alias) + "/vehicle-allocations",
                "{\"vehicleCount\":" + count + "}");
    }

    @When("I invite a Client Manager of {string}")
    public void invite(String alias) {
        org.mockito.BDDMockito.given(
                        authentik.createInvitation(
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.any(),
                                org.mockito.ArgumentMatchers.any()))
                .willReturn(UUID.randomUUID());
        api.send(
                "POST",
                "/api/v1/invitations",
                "{\"email\":\""
                        + names.get(alias).toLowerCase()
                        + "@example.test\",\"name\":\"Rui Nova\",\"role\":\"CLIENT_MANAGER\","
                        + "\"organizationId\":\""
                        + organizations.get(alias)
                        + "\"}");
    }

    @Then("{int} vehicles are allocated without warnings")
    public void allocatedWithoutWarnings(int count) {
        assertThat(api.last().statusCode()).as(api.last().body()).isEqualTo(200);
        assertThat((Integer) JsonPath.read(api.last().body(), "$.allocatedCount")).isEqualTo(count);
        assertThat((List<?>) JsonPath.read(api.last().body(), "$.warnings")).isEmpty();
    }

    @Then("the allocation answers status {int}, code {string} and warning {string}")
    public void answers(int status, String code, String warning) {
        String body = api.last().body();
        assertThat(api.last().statusCode()).as(body).isEqualTo(status);
        if (!"(none)".equals(code)) {
            assertThat((String) JsonPath.read(body, "$.code")).isEqualTo(code);
        }
        if (status == 200) {
            List<String> codes = JsonPath.read(body, "$.warnings[*].code");
            assertThat(codes).isEqualTo("(none)".equals(warning) ? List.of() : List.of(warning));
        }
    }

    @Then("the response reports {int} available vehicles")
    public void reportsAvailable(int available) {
        assertThat((Integer) JsonPath.read(api.last().body(), "$.available")).isEqualTo(available);
    }

    @Then("{string} now counts {int} allocated vehicles")
    public void counts(String alias, int expected) {
        assertThat(
                        fx.system(() ->
                                jdbc.sql("SELECT count(*) FROM vehicle WHERE organization_id = ?")
                                        .param(organizations.get(alias))
                                        .query(Integer.class)
                                        .single()))
                .isEqualTo(expected);
    }

    @Then("the invitation is accepted by the system")
    public void invited() {
        assertThat(api.last().statusCode()).as(api.last().body()).isBetween(200, 204);
    }
}
