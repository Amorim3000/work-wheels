package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import pt.ua.workwheels.maintenance.adapter.persistence.TicketEntity;
import pt.ua.workwheels.maintenance.adapter.persistence.TicketJpaRepository;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.FleetTestConfiguration.VehicleFixtures;

/**
 * Steps for WW-32. Reports go through the real route as the employee persona (Marta, Hospital da
 * Ria); assertions read the HTTP response or the stored rows. Vehicle set-up reuses {@link
 * VehicleSteps}.
 */
public class FaultReportSteps {
    private static final String REPORTS = "/api/v1/fault-reports";
    private static final UUID HOSPITAL_DA_RIA =
            UUID.fromString("c5a995de-49f9-4541-9e48-57186f68e851");

    private final ApiClient api;
    private final VehicleFixtures vehicles;
    private final TicketJpaRepository stored;
    private String firstReference;

    @Autowired
    FaultReportSteps(ApiClient api, VehicleFixtures vehicles, TicketJpaRepository stored) {
        this.api = api;
        this.vehicles = vehicles;
        this.stored = stored;
    }

    @Given("the vehicle {string} is allocated to my organization")
    public void allocatedToMyOrganization(String identifier) {
        vehicles.allocate(identifier, HOSPITAL_DA_RIA);
    }

    @Given("I have reported a {string} fault on vehicle {string}")
    public void haveReported(String category, String identifier) {
        report(category, identifier);
        assertThat(api.last().statusCode())
                .as("precondition: first report: %s", api.last().body())
                .isEqualTo(201);
        firstReference = JsonPath.read(api.last().body(), "$.ticketId");
    }

    @When("I report a {string} fault on vehicle {string} with the note {string}")
    public void reportWithNote(String category, String identifier, String note) {
        api.send(
                "POST",
                REPORTS,
                "{\"vehicleIdentifier\":\""
                        + identifier
                        + "\",\"faultCategory\":\""
                        + category
                        + "\",\"note\":\""
                        + note
                        + "\"}");
    }

    @When("I report a {string} fault on vehicle {string}")
    public void report(String category, String identifier) {
        api.send(
                "POST",
                REPORTS,
                "{\"vehicleIdentifier\":\""
                        + identifier
                        + "\",\"faultCategory\":\""
                        + category
                        + "\"}");
    }

    @Then("I see a ticket reference and the vehicle identifier {string}")
    public void referenceAndVehicle(String identifier) {
        String reference = JsonPath.read(api.last().body(), "$.ticketId");
        assertThat(UUID.fromString(reference)).isNotNull();
        assertThat((String) JsonPath.read(api.last().body(), "$.vehicleIdentifier"))
                .isEqualTo(identifier);
    }

    @Then("I see the same ticket reference as my first report")
    public void sameReference() {
        assertThat((String) JsonPath.read(api.last().body(), "$.ticketId"))
                .isEqualTo(firstReference);
        assertThat((String) JsonPath.read(api.last().body(), "$.outcome")).isEqualTo("EXISTING");
    }

    @Then("the reported ticket is blocking {string}")
    public void reportedTicketBlocking(String blocking) {
        UUID id = UUID.fromString(JsonPath.read(api.last().body(), "$.ticketId"));
        TicketEntity ticket = TenantContext.system(() -> stored.findById(id).orElseThrow());
        assertThat(ticket.isBlocking()).isEqualTo(Boolean.parseBoolean(blocking));
    }

    @Then(
            "vehicle {string} has exactly one unresolved ticket, reported by me with category {string}")
    public void exactlyOneReportedByMe(String identifier, String category) {
        UUID vehicleId = vehicles.stored(identifier).getId();
        List<TicketEntity> tickets =
                TenantContext.system(stored::findAll).stream()
                        .filter(t -> t.getVehicleId().equals(vehicleId))
                        .toList();
        assertThat(tickets)
                .singleElement()
                .satisfies(t -> {
                    assertThat(t.getCreatedBy()).isEqualTo("marta.oliveira");
                    assertThat(t.getFaultCategory()).isEqualTo(category);
                    assertThat(t.getStatus()).isNotEqualTo("RESOLVED");
                });
    }
}
