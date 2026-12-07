package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import pt.ua.workwheels.acceptance.ApiClient.Persona;
import pt.ua.workwheels.maintenance.adapter.persistence.TicketEntity;
import pt.ua.workwheels.maintenance.adapter.persistence.TicketJpaRepository;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.FleetTestConfiguration.VehicleFixtures;

/**
 * Steps for WW-116. Every assertion reads the real HTTP response or the stored row through a fresh
 * repository query; no ticket service is stubbed. Vehicle set-up and the vehicle assertions reuse
 * the steps of {@link VehicleSteps}.
 */
public class TicketSteps {
    private static final String TICKETS = "/api/v1/tickets";
    private final ApiClient api;
    private final VehicleFixtures vehicles;
    private final TicketJpaRepository stored;
    private String firstTicketId;
    private String currentTicketId;

    @Autowired
    TicketSteps(ApiClient api, VehicleFixtures vehicles, TicketJpaRepository stored) {
        this.api = api;
        this.vehicles = vehicles;
        this.stored = stored;
    }

    @Given("I am signed in as an employee")
    public void signedInAsEmployee() {
        api.signInAs(Persona.EMPLOYEE);
    }

    @Given("I am signed in as a technician")
    public void signedInAsTechnician() {
        api.signInAs(Persona.TECHNICIAN);
    }

    @Given(
            "an open ticket with priority {string}, fault category {string} and blocking {string} for vehicle {string}")
    public void openTicket(String priority, String category, String blocking, String identifier) {
        open("REPAIR", priority, category, blocking, identifier);
        assertThat(api.last().statusCode())
                .as("precondition: opening a ticket for %s: %s", identifier, api.last().body())
                .isEqualTo(201);
        firstTicketId = currentTicketId = JsonPath.read(api.last().body(), "$.id");
    }

    @When(
            "I open a {string} ticket with priority {string}, fault category {string} and blocking {string} for vehicle {string}")
    public void open(
            String kind, String priority, String category, String blocking, String identifier) {
        String vehicleId = vehicles.stored(identifier).getId().toString();
        api.send(
                "POST",
                TICKETS,
                "{\"vehicleId\":\""
                        + vehicleId
                        + "\",\"kind\":\""
                        + kind
                        + "\",\"priority\":\""
                        + priority
                        + "\",\"blocking\":"
                        + blocking
                        + ",\"faultCategory\":\""
                        + category
                        + "\",\"description\":\"Reported by the operator\"}");
        if (api.last().statusCode() == 201 || api.last().statusCode() == 200) {
            currentTicketId = JsonPath.read(api.last().body(), "$.id");
        }
    }

    @When("I assign the ticket to technician {string}")
    public void assign(String technician) {
        api.send(
                "PUT",
                TICKETS + "/" + firstTicketId + "/assignee",
                "{\"technician\":\"" + technician + "\",\"version\":0}");
    }

    @When("I list the tickets")
    public void list() {
        api.send("GET", TICKETS, null);
    }

    @Then("the ticket status is {string}")
    public void ticketStatus(String status) {
        assertThat((String) JsonPath.read(api.last().body(), "$.status")).isEqualTo(status);
    }

    @Then("the ticket priority is {string}")
    public void ticketPriority(String priority) {
        assertThat((String) JsonPath.read(api.last().body(), "$.priority")).isEqualTo(priority);
    }

    @Then("the ticket deadline is {int} hours after its creation")
    public void deadline(int hours) {
        Instant created = Instant.parse(JsonPath.read(api.last().body(), "$.createdAt"));
        Instant deadline = Instant.parse(JsonPath.read(api.last().body(), "$.deadline"));
        assertThat(Duration.between(created, deadline)).isEqualTo(Duration.ofHours(hours));
    }

    @Then("the ticket deadline is within {int} hours from now")
    public void deadlineWithinFromNow(int hours) {
        Instant deadline = Instant.parse(JsonPath.read(api.last().body(), "$.deadline"));
        assertThat(deadline)
                .isAfter(Instant.now().plus(Duration.ofHours(hours)).minusSeconds(120))
                .isBefore(Instant.now().plus(Duration.ofHours(hours)).plusSeconds(5));
    }

    @Then("the ticket is assigned to {string}")
    public void assignedTo(String technician) {
        assertThat((String) JsonPath.read(api.last().body(), "$.assignee")).isEqualTo(technician);
    }

    @Then("the stored vehicle {string} has state {string}")
    public void storedVehicleState(String identifier, String state) {
        assertThat(vehicles.stored(identifier).getState()).isEqualTo(state);
    }

    @Then("the stored ticket status is {string}")
    public void storedStatus(String status) {
        TicketEntity row =
                TenantContext.system(
                        () -> stored.findById(UUID.fromString(firstTicketId)).orElseThrow());
        assertThat(row.getStatus()).isEqualTo(status);
    }

    @Then("the response is the ticket opened first")
    public void sameTicket() {
        assertThat(currentTicketId).isEqualTo(firstTicketId);
    }

    @Then("vehicle {string} has {int} tickets")
    public void ticketCount(String identifier, int expected) {
        UUID vehicleId = vehicles.stored(identifier).getId();
        long count =
                TenantContext.system(stored::findAll).stream()
                        .filter(t -> t.getVehicleId().equals(vehicleId))
                        .count();
        assertThat(count).isEqualTo(expected);
    }

    @Then(
            "the list shows my ticket with priority {string}, a deadline and a time left of at most {int} hours")
    public void listShowsMyTicket(String priority, int hours) {
        String body = api.last().body();
        List<String> priorities =
                JsonPath.read(body, "$[?(@.id=='" + firstTicketId + "')].priority");
        List<String> deadlines =
                JsonPath.read(body, "$[?(@.id=='" + firstTicketId + "')].deadline");
        List<Integer> left =
                JsonPath.read(body, "$[?(@.id=='" + firstTicketId + "')].timeLeftSeconds");
        assertThat(priorities).containsExactly(priority);
        assertThat(deadlines).singleElement().satisfies(d -> assertThat(d).isNotBlank());
        assertThat(left)
                .singleElement()
                .satisfies(
                        s -> assertThat(s).isBetween(0, (int) Duration.ofHours(hours).toSeconds()));
    }

    @Then("my ticket is not flagged as near its deadline")
    public void notNear() {
        List<Boolean> near =
                JsonPath.read(
                        api.last().body(), "$[?(@.id=='" + firstTicketId + "')].nearDeadline");
        assertThat(near).containsExactly(false);
    }
}
